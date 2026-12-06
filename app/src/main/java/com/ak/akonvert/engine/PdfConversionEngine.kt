package com.ak.akonvert.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import com.ak.akonvert.domain.model.ToolCategory
import com.ak.akonvert.filemanager.LocalFileManager
import com.ak.akonvert.filemanager.StorageCheckResult
import com.ak.akonvert.utils.FormatUtils
import com.ak.akonvert.utils.MimeTypeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.roundToInt

data class PdfPageThumbnail(
    val pageIndex: Int,
    val pageNumber: Int,
    val width: Int,
    val height: Int
)

/**
 * Pure-Kotlin PDF page range specification parser (1-based inputs -> sorted distinct 0-based indices).
 * Supports specs like "1-3, 5, 7-9" or blank / "ALL".
 */
object PdfPageRangeParser {
    fun parseZeroBasedIndices(spec: String, pageCount: Int): List<Int> {
        if (pageCount <= 0) return emptyList()
        val trimmed = spec.trim()
        if (trimmed.isEmpty() || trimmed.equals("ALL", ignoreCase = true)) {
            return (0 until pageCount).toList()
        }

        val indices = linkedSetOf<Int>()
        val parts = trimmed.split(",")
        for (part in parts) {
            val token = part.trim()
            if (token.isEmpty()) continue
            if ('-' in token) {
                val bounds = token.split("-")
                require(bounds.size == 2) { "Invalid page range '$token'. Use format like 1-3, 5." }
                val start = bounds[0].trim().toIntOrNull()
                    ?: throw IllegalArgumentException("Invalid page number in '$token'.")
                val end = bounds[1].trim().toIntOrNull()
                    ?: throw IllegalArgumentException("Invalid page number in '$token'.")
                require(start in 1..pageCount && end in 1..pageCount && start <= end) {
                    "Page range '$token' is out of bounds (1..$pageCount)."
                }
                for (p in start..end) indices += (p - 1)
            } else {
                val page = token.toIntOrNull()
                    ?: throw IllegalArgumentException("Invalid page number '$token'.")
                require(page in 1..pageCount) {
                    "Page $page is out of bounds (1..$pageCount)."
                }
                indices += (page - 1)
            }
        }
        require(indices.isNotEmpty()) { "No valid pages selected in range '$spec'." }
        return indices.toList()
    }
}

class PdfConversionEngine(
    private val context: Context,
    private val fileManager: LocalFileManager
) : ConversionEngine {

    override val category: ToolCategory = ToolCategory.PDF
    override val engineName: String = "Local PDF Engine"
    override val isAvailableLocally: Boolean = true
    override val supportedInputFormats: Set<String> = setOf("PDF", "PNG", "JPG", "JPEG", "WEBP", "HEIC")
    override val supportedOutputFormats: Set<String> = setOf("PDF", "PNG", "ZIP")

    override fun inspectCapability(inputFormat: String, targetFormat: String): EngineCapabilityReport {
        return EngineCapabilityReport(
            category = category,
            isEngineImplemented = true,
            summary = "Ready to process locally via Android PdfDocument & PdfRenderer ($inputFormat -> $targetFormat)."
        )
    }

    suspend fun inspectPdfPages(uri: Uri): List<PdfPageThumbnail> = withContext(Dispatchers.IO) {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return@withContext emptyList()
        pfd.use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                (0 until renderer.pageCount).map { idx ->
                    renderer.openPage(idx).use { page ->
                        PdfPageThumbnail(
                            pageIndex = idx,
                            pageNumber = idx + 1,
                            width = page.width,
                            height = page.height
                        )
                    }
                }
            }
        }
    }

    suspend fun renderPreviewBitmap(uri: Uri, pageIndex: Int, maxDim: Int = 520): Bitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return@withContext null
                pfd.use { descriptor ->
                    PdfRenderer(descriptor).use { renderer ->
                        if (pageIndex !in 0 until renderer.pageCount) return@withContext null
                        renderer.openPage(pageIndex).use { page ->
                            val ratio = (maxDim.toFloat() / max(page.width, page.height).coerceAtLeast(1)).coerceAtMost(2f)
                            val w = (page.width * ratio).roundToInt().coerceAtLeast(1)
                            val h = (page.height * ratio).roundToInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, Rect(0, 0, w, h), null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bmp
                        }
                    }
                }
            }.getOrNull()
        }

    override suspend fun execute(
        request: ConversionRequest,
        onProgress: (ConversionProgress) -> Unit
    ): ConversionResult = withContext(Dispatchers.IO) {
        try {
            val totalInputBytes = request.allSourceUriStrings.sumOf { uriStr ->
                fileManager.queryUriSizeBytes(Uri.parse(uriStr)) ?: 0L
            }
            val storageCheck = fileManager.checkStorageForOperation(
                knownInputBytes = totalInputBytes,
                operationLabel = "PDF processing (${request.sourceFileName})",
                multiplier = 2.0
            )
            if (storageCheck is StorageCheckResult.Insufficient) {
                return@withContext ConversionResult.Failure(storageCheck.message)
            }

            when (request.toolId) {
                "pdf_from_images" -> imagesToPdf(request, onProgress)
                "pdf_merge" -> mergePdfs(request, onProgress)
                "pdf_split" -> splitOrRenderPdf(request, onProgress)
                "pdf_compress" -> compressPdf(request, onProgress)
                "pdf_organize" -> organizePdf(request, onProgress)
                else -> ConversionResult.Failure("Unknown PDF tool: ${request.toolId}")
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            ConversionResult.Failure(t.message ?: "PDF processing failed.")
        }
    }

    private suspend fun imagesToPdf(
        request: ConversionRequest,
        onProgress: (ConversionProgress) -> Unit
    ): ConversionResult {
        val uris = request.allSourceUriStrings.map { Uri.parse(it) }
        val document = PdfDocument()
        var tempFile: File? = null
        try {
            uris.forEachIndexed { index, uri ->
                coroutineContext.ensureActive()
                onProgress(
                    ConversionProgress.Running(
                        fraction = (index + 0.5f) / uris.size.toFloat(),
                        step = "Adding image ${index + 1} of ${uris.size}..."
                    )
                )
                val bitmap = decodeImageBounded(uri, MAX_PDF_IMAGE_DIM)
                    ?: throw IllegalStateException("Unable to decode image #${index + 1}")
                try {
                    val pageWidth = bitmap.width.coerceAtLeast(1)
                    val pageHeight = bitmap.height.coerceAtLeast(1)
                    val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, index + 1).create()
                    val page = document.startPage(pageInfo)
                    page.canvas.drawColor(Color.WHITE)
                    page.canvas.drawBitmap(bitmap, 0f, 0f, null)
                    document.finishPage(page)
                } finally {
                    bitmap.recycle()
                }
            }

            val outputFile = fileManager.resolveUniqueOutputFile(request.sourceFileName, "pdf")
            tempFile = fileManager.createTempOutputFile("pdf_img_", ".pdf")
            FileOutputStream(tempFile).use { out ->
                document.writeTo(out)
            }
            fileManager.finalizeTempOutput(tempFile, outputFile)
            tempFile = null
            fileManager.refreshWorkspaceFiles()
            return ConversionResult.Success(
                outputUriString = fileManager.buildFileProviderUri(outputFile).toString(),
                outputFileName = outputFile.name,
                outputSizeBytes = outputFile.length(),
                mimeType = "application/pdf",
                detailNote = "${uris.size} page(s) written"
            )
        } finally {
            fileManager.cleanupTempFile(tempFile)
            document.close()
        }
    }

    private suspend fun mergePdfs(
        request: ConversionRequest,
        onProgress: (ConversionProgress) -> Unit
    ): ConversionResult {
        val uris = request.allSourceUriStrings.map { Uri.parse(it) }
        val outDoc = PdfDocument()
        var totalPages = 0
        var tempFile: File? = null
        try {
            uris.forEachIndexed { fileIdx, uri ->
                val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                    ?: throw IllegalStateException("Could not open PDF #${fileIdx + 1}")
                pfd.use { descriptor ->
                    PdfRenderer(descriptor).use { renderer ->
                        for (pageIdx in 0 until renderer.pageCount) {
                            coroutineContext.ensureActive()
                            totalPages++
                            onProgress(
                                ConversionProgress.Running(
                                    fraction = (fileIdx + (pageIdx + 1f) / renderer.pageCount.coerceAtLeast(1)) / uris.size,
                                    step = "Merging file ${fileIdx + 1}/${uris.size}, page ${pageIdx + 1}..."
                                )
                            )
                            renderPdfPageIntoOutDoc(renderer, pageIdx, rotationDegrees = 0, scale = 2.0f, outPageNumber = totalPages, outDoc = outDoc)
                        }
                    }
                }
            }

            if (totalPages == 0) {
                return ConversionResult.Failure("Selected PDF(s) contain 0 pages.")
            }

            val baseName = if (uris.size > 1) "merged_${uris.size}_pdfs.pdf" else request.sourceFileName
            val outputFile = fileManager.resolveUniqueOutputFile(baseName, "pdf")
            tempFile = fileManager.createTempOutputFile("pdf_merge_", ".pdf")
            FileOutputStream(tempFile).use { outDoc.writeTo(it) }
            fileManager.finalizeTempOutput(tempFile, outputFile)
            tempFile = null
            fileManager.refreshWorkspaceFiles()

            return ConversionResult.Success(
                outputUriString = fileManager.buildFileProviderUri(outputFile).toString(),
                outputFileName = outputFile.name,
                outputSizeBytes = outputFile.length(),
                mimeType = "application/pdf",
                detailNote = "Merged ${uris.size} file(s) • $totalPages total pages"
            )
        } finally {
            fileManager.cleanupTempFile(tempFile)
            outDoc.close()
        }
    }

    private suspend fun splitOrRenderPdf(
        request: ConversionRequest,
        onProgress: (ConversionProgress) -> Unit
    ): ConversionResult {
        val target = request.targetFormat.uppercase(Locale.US)
        val uri = Uri.parse(request.sourceUriString)
        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            ?: return ConversionResult.Failure("Cannot open selected PDF file.")

        return pfd.use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                val count = renderer.pageCount
                if (count == 0) {
                    return@use ConversionResult.Failure("PDF contains no pages.")
                }
                val selectedPages = PdfPageRangeParser.parseZeroBasedIndices(request.pageRangeSpec, count)

                if (target == "PDF") {
                    val outDoc = PdfDocument()
                    var tempFile: File? = null
                    try {
                        selectedPages.forEachIndexed { outIdx, pageIndex ->
                            coroutineContext.ensureActive()
                            onProgress(
                                ConversionProgress.Running(
                                    fraction = (outIdx + 1f) / selectedPages.size.toFloat(),
                                    step = "Extracting page ${pageIndex + 1} (${outIdx + 1}/${selectedPages.size})..."
                                )
                            )
                            renderPdfPageIntoOutDoc(renderer, pageIndex, rotationDegrees = 0, scale = 2.0f, outPageNumber = outIdx + 1, outDoc = outDoc)
                        }
                        val suffix = if (request.pageRangeSpec.isBlank()) "_extracted.pdf" else "_pages.pdf"
                        val outName = request.sourceFileName.substringBeforeLast('.') + suffix
                        val outputFile = fileManager.resolveUniqueOutputFile(outName, "pdf")
                        tempFile = fileManager.createTempOutputFile("pdf_split_", ".pdf")
                        FileOutputStream(tempFile).use { outDoc.writeTo(it) }
                        fileManager.finalizeTempOutput(tempFile, outputFile)
                        tempFile = null
                        fileManager.refreshWorkspaceFiles()
                        return@use ConversionResult.Success(
                            outputUriString = fileManager.buildFileProviderUri(outputFile).toString(),
                            outputFileName = outputFile.name,
                            outputSizeBytes = outputFile.length(),
                            mimeType = "application/pdf",
                            detailNote = "Extracted ${selectedPages.size} of $count page(s)"
                        )
                    } finally {
                        fileManager.cleanupTempFile(tempFile)
                        outDoc.close()
                    }
                }

                if (target == "ZIP") {
                    val zipFile = fileManager.resolveUniqueOutputFile(request.sourceFileName, "zip")
                    var tempZip: File? = fileManager.createTempOutputFile("pdf_zip_", ".zip")
                    try {
                        ZipOutputStream(FileOutputStream(tempZip!!)).use { zipOut ->
                            selectedPages.forEachIndexed { idx, pageIdx ->
                                coroutineContext.ensureActive()
                                onProgress(
                                    ConversionProgress.Running(
                                        fraction = (idx + 1f) / selectedPages.size.toFloat(),
                                        step = "Rendering page ${pageIdx + 1} (${idx + 1}/${selectedPages.size})..."
                                    )
                                )
                                val pngBytes = renderPageToPngBytes(renderer, pageIdx)
                                zipOut.putNextEntry(ZipEntry("page_${pageIdx + 1}.png"))
                                zipOut.write(pngBytes)
                                zipOut.closeEntry()
                            }
                        }
                        fileManager.finalizeTempOutput(tempZip, zipFile)
                        tempZip = null
                        fileManager.refreshWorkspaceFiles()
                        return@use ConversionResult.Success(
                            outputUriString = fileManager.buildFileProviderUri(zipFile).toString(),
                            outputFileName = zipFile.name,
                            outputSizeBytes = zipFile.length(),
                            mimeType = "application/zip",
                            detailNote = "Rendered ${selectedPages.size} page(s) to PNG inside ZIP"
                        )
                    } finally {
                        fileManager.cleanupTempFile(tempZip)
                    }
                }

                // Target == "PNG"
                val outFiles = mutableListOf<File>()
                val targetFolder = if (selectedPages.size > 1) {
                    val base = request.sourceFileName.substringBeforeLast('.')
                    fileManager.resolveUniqueSubdirectory("${base}_pages")
                } else {
                    fileManager.outputDirectory
                }
                var activeTempPng: File? = null

                try {
                    selectedPages.forEachIndexed { idx, pageIdx ->
                        coroutineContext.ensureActive()
                        onProgress(
                            ConversionProgress.Running(
                                fraction = (idx + 1f) / selectedPages.size.toFloat(),
                                step = "Rendering page ${pageIdx + 1} (${idx + 1}/${selectedPages.size})..."
                            )
                        )
                        val pngBytes = renderPageToPngBytes(renderer, pageIdx)
                        val name = if (selectedPages.size == 1) {
                            request.sourceFileName.substringBeforeLast('.') + "_page${pageIdx + 1}.png"
                        } else {
                            "page_${pageIdx + 1}.png"
                        }
                        val outFile = fileManager.resolveUniqueFile(name, targetFolder)
                        activeTempPng = fileManager.createTempOutputFile("pdf_pg_", ".png")
                        FileOutputStream(activeTempPng!!).use { it.write(pngBytes) }
                        fileManager.finalizeTempOutput(activeTempPng!!, outFile)
                        activeTempPng = null
                        outFiles += outFile
                    }
                } catch (t: Throwable) {
                    fileManager.cleanupTempFile(activeTempPng)
                    outFiles.forEach { it.delete() }
                    if (selectedPages.size > 1 && targetFolder != fileManager.outputDirectory) {
                        targetFolder.delete()
                    }
                    throw t
                }

                fileManager.refreshWorkspaceFiles()
                val primary = outFiles.first()
                ConversionResult.Success(
                    outputUriString = fileManager.buildFileProviderUri(primary).toString(),
                    outputFileName = primary.name,
                    outputSizeBytes = outFiles.sumOf { it.length() },
                    mimeType = MimeTypeUtils.mimeTypeForExtension("png"),
                    detailNote = if (selectedPages.size == 1) {
                        "Rendered page ${selectedPages.first() + 1} as PNG"
                    } else {
                        "Rendered ${selectedPages.size} PNG pages into ${targetFolder.name}/"
                    }
                )
            }
        }
    }

    private suspend fun compressPdf(
        request: ConversionRequest,
        onProgress: (ConversionProgress) -> Unit
    ): ConversionResult {
        val uri = Uri.parse(request.sourceUriString)
        val inputBytes = fileManager.queryUriSizeBytes(uri) ?: 0L
        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            ?: return ConversionResult.Failure("Cannot open selected PDF file.")

        val quality = request.quality.coerceIn(30, 95)
        val renderScale = when {
            quality <= 55 -> 1.15f
            quality <= 78 -> 1.45f
            else -> 1.75f
        }

        return pfd.use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                val count = renderer.pageCount
                if (count == 0) return@use ConversionResult.Failure("PDF contains no pages.")

                val outDoc = PdfDocument()
                var tempFile: File? = null
                try {
                    for (i in 0 until count) {
                        coroutineContext.ensureActive()
                        onProgress(
                            ConversionProgress.Running(
                                fraction = (i + 1f) / count.toFloat(),
                                step = "Compressing page ${i + 1} of $count at $quality% quality..."
                            )
                        )
                        renderer.openPage(i).use { page ->
                            val w = (page.width * renderScale).roundToInt().coerceIn(1, 1650)
                            val h = (page.height * renderScale).roundToInt().coerceIn(1, 2200)
                            val rawBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            var compressedBitmap: Bitmap? = null
                            try {
                                rawBitmap.eraseColor(Color.WHITE)
                                page.render(rawBitmap, Rect(0, 0, w, h), null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val baos = ByteArrayOutputStream()
                                rawBitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)
                                val jpegBytes = baos.toByteArray()
                                compressedBitmap = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
                                val drawBitmap = compressedBitmap ?: rawBitmap

                                val pageInfo = PdfDocument.PageInfo.Builder(page.width, page.height, i + 1).create()
                                val outPage = outDoc.startPage(pageInfo)
                                outPage.canvas.drawBitmap(drawBitmap, null, Rect(0, 0, page.width, page.height), null)
                                outDoc.finishPage(outPage)
                            } finally {
                                compressedBitmap?.recycle()
                                rawBitmap.recycle()
                            }
                        }
                    }

                    val outName = request.sourceFileName.substringBeforeLast('.') + "_compressed.pdf"
                    val outputFile = fileManager.resolveUniqueOutputFile(outName, "pdf")
                    tempFile = fileManager.createTempOutputFile("pdf_comp_", ".pdf")
                    FileOutputStream(tempFile).use { outDoc.writeTo(it) }
                    fileManager.finalizeTempOutput(tempFile, outputFile)
                    tempFile = null
                    fileManager.refreshWorkspaceFiles()

                    val savingsNote = if (inputBytes > 0L) {
                        val diffPct = (((inputBytes - outputFile.length()).toDouble() / inputBytes.toDouble()) * 100.0).roundToInt()
                        if (diffPct > 0) "Saved $diffPct% (${FormatUtils.formatBytes(inputBytes)} -> ${FormatUtils.formatBytes(outputFile.length())})"
                        else "Re-encoded $count page(s) at $quality% quality"
                    } else {
                        "Compressed $count page(s) at $quality% quality"
                    }

                    ConversionResult.Success(
                        outputUriString = fileManager.buildFileProviderUri(outputFile).toString(),
                        outputFileName = outputFile.name,
                        outputSizeBytes = outputFile.length(),
                        mimeType = "application/pdf",
                        detailNote = savingsNote
                    )
                } finally {
                    fileManager.cleanupTempFile(tempFile)
                    outDoc.close()
                }
            }
        }
    }

    private suspend fun organizePdf(
        request: ConversionRequest,
        onProgress: (ConversionProgress) -> Unit
    ): ConversionResult {
        val uri = Uri.parse(request.sourceUriString)
        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            ?: return ConversionResult.Failure("Cannot open selected PDF file.")

        return pfd.use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                val count = renderer.pageCount
                if (count == 0) return@use ConversionResult.Failure("PDF contains no pages.")

                val transforms = if (request.pageTransforms.isNotEmpty()) {
                    request.pageTransforms.filter { it.sourcePageIndex in 0 until count }
                } else {
                    (0 until count).map { PdfPageTransform(sourcePageIndex = it, rotationDegrees = 0) }
                }
                if (transforms.isEmpty()) {
                    return@use ConversionResult.Failure("Keep at least 1 page before exporting the organized PDF.")
                }

                val outDoc = PdfDocument()
                var tempFile: File? = null
                try {
                    transforms.forEachIndexed { outIdx, transform ->
                        coroutineContext.ensureActive()
                        onProgress(
                            ConversionProgress.Running(
                                fraction = (outIdx + 1f) / transforms.size.toFloat(),
                                step = "Writing page ${outIdx + 1} of ${transforms.size}..."
                            )
                        )
                        renderPdfPageIntoOutDoc(
                            renderer = renderer,
                            pageIndex = transform.sourcePageIndex,
                            rotationDegrees = transform.rotationDegrees,
                            scale = 2.0f,
                            outPageNumber = outIdx + 1,
                            outDoc = outDoc
                        )
                    }

                    val outName = request.sourceFileName.substringBeforeLast('.') + "_organized.pdf"
                    val outputFile = fileManager.resolveUniqueOutputFile(outName, "pdf")
                    tempFile = fileManager.createTempOutputFile("pdf_org_", ".pdf")
                    FileOutputStream(tempFile).use { outDoc.writeTo(it) }
                    fileManager.finalizeTempOutput(tempFile, outputFile)
                    tempFile = null
                    fileManager.refreshWorkspaceFiles()

                    ConversionResult.Success(
                        outputUriString = fileManager.buildFileProviderUri(outputFile).toString(),
                        outputFileName = outputFile.name,
                        outputSizeBytes = outputFile.length(),
                        mimeType = "application/pdf",
                        detailNote = "${transforms.size} page(s) reordered & rotated locally"
                    )
                } finally {
                    fileManager.cleanupTempFile(tempFile)
                    outDoc.close()
                }
            }
        }
    }

    private fun renderPdfPageIntoOutDoc(
        renderer: PdfRenderer,
        pageIndex: Int,
        rotationDegrees: Int,
        scale: Float,
        outPageNumber: Int,
        outDoc: PdfDocument
    ) {
        val normalizedRot = ((rotationDegrees % 360) + 360) % 360
        renderer.openPage(pageIndex).use { page ->
            val w = (page.width * scale).roundToInt().coerceIn(1, 2400)
            val h = (page.height * scale).roundToInt().coerceIn(1, 3200)
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            var rotatedBitmap: Bitmap? = null
            try {
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, Rect(0, 0, w, h), null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                val finalBitmap = if (normalizedRot != 0) {
                    val matrix = Matrix().apply { postRotate(normalizedRot.toFloat()) }
                    Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                        .also { rotatedBitmap = it }
                } else {
                    bitmap
                }
                val swapAxes = normalizedRot == 90 || normalizedRot == 270
                val outW = if (swapAxes) page.height else page.width
                val outH = if (swapAxes) page.width else page.height
                val pageInfo = PdfDocument.PageInfo.Builder(outW, outH, outPageNumber).create()
                val outPage = outDoc.startPage(pageInfo)
                outPage.canvas.drawBitmap(finalBitmap, null, Rect(0, 0, outW, outH), null)
                outDoc.finishPage(outPage)
            } finally {
                rotatedBitmap?.recycle()
                bitmap.recycle()
            }
        }
    }

    private fun renderPageToPngBytes(renderer: PdfRenderer, pageIndex: Int): ByteArray {
        return renderer.openPage(pageIndex).use { page ->
            val scale = 2.0f
            val w = (page.width * scale).roundToInt().coerceIn(1, 2400)
            val h = (page.height * scale).roundToInt().coerceIn(1, 3200)
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, Rect(0, 0, w, h), null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                ByteArrayOutputStream().use { baos ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
                    baos.toByteArray()
                }
            } finally {
                bitmap.recycle()
            }
        }
    }

    private fun decodeImageBounded(uri: Uri, maxDim: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val largest = max(info.size.width, info.size.height)
                if (largest > maxDim) {
                    val ratio = maxDim.toFloat() / largest.toFloat()
                    decoder.setTargetSize(
                        (info.size.width * ratio).roundToInt().coerceAtLeast(1),
                        (info.size.height * ratio).roundToInt().coerceAtLeast(1)
                    )
                }
            }
        }
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1
        while (max(opts.outWidth / sample, opts.outHeight / sample) > maxDim) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        }
    }

    companion object {
        private const val MAX_PDF_IMAGE_DIM = 2048
    }
}
