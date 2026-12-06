package com.ak.akonvert.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.ak.akonvert.domain.model.ToolCategory
import com.ak.akonvert.filemanager.LocalFileManager
import com.ak.akonvert.filemanager.StorageCheckResult
import com.ak.akonvert.utils.MimeTypeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure-Kotlin bitmap sampling calculator ensuring bounds-first decoding within safe pixel limits.
 */
object ImageSamplingCalculator {
    const val DEFAULT_SAFE_MAX_DIMENSION_PX = 4096
    const val MAX_DECODE_PIXELS: Long = 16_000_000L

    fun resolveTargetMaxDimension(requestedMaxDim: Int?, toolId: String): Int = when {
        requestedMaxDim != null && requestedMaxDim > 0 -> requestedMaxDim
        toolId == "image_resize" -> 1600
        else -> DEFAULT_SAFE_MAX_DIMENSION_PX
    }

    fun calculateInSampleSize(
        srcWidth: Int,
        srcHeight: Int,
        targetMaxDimension: Int,
        maxPixels: Long = MAX_DECODE_PIXELS
    ): Int {
        if (srcWidth <= 0 || srcHeight <= 0 || targetMaxDimension <= 0) return 1

        var sample = 1
        val srcMax = max(srcWidth, srcHeight)
        if (srcMax > targetMaxDimension) {
            while ((srcMax / (sample * 2)) >= targetMaxDimension) {
                sample *= 2
            }
        }

        // Guard heap budget even when caller requests full resolution on ultra-high-megapixel images
        while (((srcWidth / sample).toLong() * (srcHeight / sample).toLong()) > maxPixels) {
            sample *= 2
        }
        return sample
    }
}

class ImageConversionEngine(
    private val context: Context,
    private val fileManager: LocalFileManager
) : ConversionEngine {

    override val category: ToolCategory = ToolCategory.IMAGE
    override val engineName: String = "Local Image Engine"
    override val isAvailableLocally: Boolean = true
    override val supportedInputFormats: Set<String> = setOf("PNG", "JPG", "JPEG", "WEBP", "HEIC", "BMP")
    override val supportedOutputFormats: Set<String> = setOf("PNG", "JPG", "JPEG", "WEBP")

    override fun inspectCapability(inputFormat: String, targetFormat: String): EngineCapabilityReport {
        val outSupported = targetFormat.uppercase(Locale.US) in supportedOutputFormats
        return EngineCapabilityReport(
            category = category,
            isEngineImplemented = true,
            summary = if (outSupported) {
                "Ready to process locally via bounded BitmapFactory/ImageDecoder ($inputFormat -> $targetFormat). Original file is preserved."
            } else {
                "Target format $targetFormat is not supported; choose PNG, JPG, or WEBP."
            }
        )
    }

    override suspend fun execute(
        request: ConversionRequest,
        onProgress: (ConversionProgress) -> Unit
    ): ConversionResult = withContext(Dispatchers.IO) {
        onProgress(ConversionProgress.Preparing("Checking image metadata for ${request.sourceFileName}..."))
        val sourceUri = Uri.parse(request.sourceUriString)
        val knownSize = fileManager.queryUriSizeBytes(sourceUri) ?: -1L
        val storageCheck = fileManager.checkStorageForOperation(
            knownInputBytes = knownSize,
            operationLabel = "converting ${request.sourceFileName}",
            multiplier = 1.6
        )
        if (storageCheck is StorageCheckResult.Insufficient) {
            return@withContext ConversionResult.Failure(storageCheck.message)
        }

        val targetExt = request.targetFormat.uppercase(Locale.US)
        val compressFormat = when (targetExt) {
            "PNG" -> Bitmap.CompressFormat.PNG
            "JPG", "JPEG" -> Bitmap.CompressFormat.JPEG
            "WEBP" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
            else -> return@withContext ConversionResult.Failure("Unsupported target image format: $targetExt")
        }

        val effectiveMaxDim = when {
            request.maxDimensionPx != null && request.maxDimensionPx > 0 -> request.maxDimensionPx
            request.toolId == "image_resize" -> 1600
            else -> null
        }
        val decodeTargetDim = ImageSamplingCalculator.resolveTargetMaxDimension(
            requestedMaxDim = effectiveMaxDim,
            toolId = request.toolId
        )

        var bitmap: Bitmap? = null
        var scaledBitmap: Bitmap? = null
        var tempFile: File? = null

        try {
            coroutineContext.ensureActive()
            bitmap = decodeOrientedBitmap(sourceUri, decodeTargetDim)
                ?: return@withContext ConversionResult.Failure(
                    "Could not decode image: unsupported or corrupted image file."
                )

            coroutineContext.ensureActive()
            onProgress(ConversionProgress.Running(0.45f, "Processing image pixels locally..."))

            val outputBitmap = if (effectiveMaxDim != null &&
                (bitmap.width > effectiveMaxDim || bitmap.height > effectiveMaxDim)
            ) {
                val scale = effectiveMaxDim.toFloat() / max(bitmap.width, bitmap.height).toFloat()
                val newW = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
                val newH = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(bitmap, newW, newH, true).also { scaledBitmap = it }
            } else {
                bitmap
            }

            val outExtLower = if (targetExt == "JPEG") "jpg" else targetExt.lowercase(Locale.US)
            val suffixName = when (request.toolId) {
                "image_exif" -> addSuffix(request.sourceFileName, "_clean")
                "image_resize" -> addSuffix(request.sourceFileName, "_resized")
                else -> request.sourceFileName
            }
            val outputFile = fileManager.resolveUniqueOutputFile(suffixName, outExtLower)
            tempFile = fileManager.createTempOutputFile("img_", ".$outExtLower")

            onProgress(ConversionProgress.Running(0.8f, "Encoding $targetExt file..."))
            coroutineContext.ensureActive()
            val quality = request.quality.coerceIn(10, 100)
            FileOutputStream(tempFile).use { stream ->
                val ok = outputBitmap.compress(compressFormat, quality, stream)
                if (!ok) {
                    return@withContext ConversionResult.Failure("Bitmap encoder returned false for $targetExt.")
                }
            }

            fileManager.finalizeTempOutput(tempFile, outputFile)
            tempFile = null
            fileManager.refreshWorkspaceFiles()

            val providerUri = fileManager.buildFileProviderUri(outputFile)
            val note = buildString {
                append("${outputBitmap.width}x${outputBitmap.height}px")
                if (request.toolId == "image_exif") append(" • EXIF metadata stripped")
            }
            ConversionResult.Success(
                outputUriString = providerUri.toString(),
                outputFileName = outputFile.name,
                outputSizeBytes = outputFile.length(),
                mimeType = MimeTypeUtils.mimeTypeForExtension(outExtLower),
                detailNote = note
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: OutOfMemoryError) {
            ConversionResult.Failure("Image resolution exceeded available memory. Try resizing to a smaller dimension.")
        } catch (t: Throwable) {
            ConversionResult.Failure(t.message ?: "Image conversion failed.")
        } finally {
            fileManager.cleanupTempFile(tempFile)
            if (scaledBitmap != null && scaledBitmap !== bitmap) {
                scaledBitmap?.recycle()
            }
            bitmap?.recycle()
        }
    }

    private fun decodeOrientedBitmap(uri: Uri, targetMaxDimension: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, boundsOpts)
        }

        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) {
            // Secondary API 28+ ImageDecoder path for formats whose bounds aren't exposed by BitmapFactory
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                return runCatching {
                    val source = ImageDecoder.createSource(context.contentResolver, uri)
                    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        decoder.isMutableRequired = false
                        val sample = ImageSamplingCalculator.calculateInSampleSize(
                            info.size.width,
                            info.size.height,
                            targetMaxDimension
                        )
                        if (sample > 1) {
                            decoder.setTargetSize(
                                (info.size.width / sample).coerceAtLeast(1),
                                (info.size.height / sample).coerceAtLeast(1)
                            )
                        }
                    }
                }.getOrNull()
            }
            return null
        }

        val sampleSize = ImageSamplingCalculator.calculateInSampleSize(
            srcWidth = boundsOpts.outWidth,
            srcHeight = boundsOpts.outHeight,
            targetMaxDimension = targetMaxDimension
        )

        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val rawBitmap = context.contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, decodeOpts)
        } ?: return null

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.preScale(-1f, 1f)
            }
            else -> return rawBitmap
        }

        val rotated = Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
        if (rotated !== rawBitmap) {
            rawBitmap.recycle()
        }
        return rotated
    }

    private fun addSuffix(fileName: String, suffix: String): String {
        val dot = fileName.lastIndexOf('.')
        return if (dot > 0) {
            fileName.substring(0, dot) + suffix + fileName.substring(dot)
        } else {
            fileName + suffix
        }
    }
}
