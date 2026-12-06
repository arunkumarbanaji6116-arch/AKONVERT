package com.ak.akonvert.engine

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.ak.akonvert.domain.model.ToolCategory
import com.ak.akonvert.filemanager.LocalFileManager
import com.ak.akonvert.filemanager.StorageCheckResult
import com.ak.akonvert.utils.MimeTypeUtils
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume

@OptIn(UnstableApi::class)
class VideoConversionEngine(
    private val context: Context,
    private val fileManager: LocalFileManager,
    private val audioEngine: AudioConversionEngine
) : ConversionEngine {

    override val category: ToolCategory = ToolCategory.VIDEO
    override val engineName: String = "Local Media3 Video Engine"
    override val isAvailableLocally: Boolean = true
    override val supportedInputFormats: Set<String> = setOf("MP4", "MKV", "MOV", "WEBM", "3GP")
    override val supportedOutputFormats: Set<String> = setOf("MP4", "WEBM", "M4A", "WAV")

    override fun inspectCapability(inputFormat: String, targetFormat: String): EngineCapabilityReport {
        return EngineCapabilityReport(
            category = category,
            isEngineImplemented = true,
            summary = "Ready to transcode/extract locally via hardware-accelerated Media3 Transformer ($inputFormat -> $targetFormat)."
        )
    }

    override suspend fun execute(
        request: ConversionRequest,
        onProgress: (ConversionProgress) -> Unit
    ): ConversionResult {
        val target = request.targetFormat.uppercase(Locale.US)
        if (request.toolId == "video_extract_audio" && target == "WAV") {
            return audioEngine.execute(request, onProgress)
        }

        val outExt = when (target) {
            "MP4" -> "mp4"
            "WEBM" -> "webm"
            "M4A", "AAC" -> "m4a"
            else -> return ConversionResult.Failure("Unsupported video target format: $target")
        }
        val sourceUri = Uri.parse(request.sourceUriString)
        val knownBytes = fileManager.queryUriSizeBytes(sourceUri) ?: -1L
        val storageCheck = fileManager.checkStorageForOperation(
            knownInputBytes = knownBytes,
            operationLabel = "video conversion (${request.sourceFileName})",
            multiplier = 1.5
        )
        if (storageCheck is StorageCheckResult.Insufficient) {
            return ConversionResult.Failure(storageCheck.message)
        }

        val outputFile = fileManager.resolveUniqueOutputFile(request.sourceFileName, outExt)
        var tempFile: File? = fileManager.createTempOutputFile("vid_", ".$outExt")

        try {
            val result = runTransformer(
                context = context,
                sourceUri = sourceUri,
                outputPath = tempFile!!.absolutePath,
                targetFormat = target,
                removeVideo = request.toolId == "video_extract_audio",
                compressTo720p = request.toolId == "video_trim",
                onProgress = onProgress
            )

            if (result !is ConversionResult.Success) {
                return result
            }

            validateNonEmptyOutputFile(tempFile)?.let { errorMsg ->
                return ConversionResult.Failure(errorMsg)
            }

            fileManager.finalizeTempOutput(tempFile, outputFile)
            tempFile = null
            fileManager.refreshWorkspaceFiles()
            return ConversionResult.Success(
                outputUriString = fileManager.buildFileProviderUri(outputFile).toString(),
                outputFileName = outputFile.name,
                outputSizeBytes = outputFile.length(),
                mimeType = MimeTypeUtils.mimeTypeForExtension(outExt),
                detailNote = when (request.toolId) {
                    "video_extract_audio" -> "Audio track extracted locally"
                    "video_trim" -> "Compressed to 720p H.264/AAC"
                    else -> "Transcoded locally via Media3"
                }
            )
        } finally {
            fileManager.cleanupTempFile(tempFile)
        }
    }

    companion object {
        internal fun validateNonEmptyOutputFile(file: File?): String? {
            if (file == null || !file.exists() || file.length() <= 0L) {
                return "Media conversion produced an empty output file."
            }
            return null
        }

        @OptIn(UnstableApi::class)
        suspend fun runTransformer(
            context: Context,
            sourceUri: Uri,
            outputPath: String,
            targetFormat: String,
            removeVideo: Boolean,
            compressTo720p: Boolean,
            onProgress: (ConversionProgress) -> Unit
        ): ConversionResult = suspendCancellableCoroutine { cont ->
            val thread = HandlerThread("AkonvertMedia3Thread").apply { start() }
            val handler = Handler(thread.looper)

            handler.post {
                var finished = false
                var transformer: Transformer? = null
                var pollRunnable: Runnable? = null

                fun failAndQuit(message: String) {
                    finished = true
                    pollRunnable?.let { handler.removeCallbacks(it) }
                    thread.quitSafely()
                    if (cont.isActive) {
                        cont.resume(ConversionResult.Failure(message))
                    }
                }

                try {
                    onProgress(ConversionProgress.Preparing("Initializing Media3 Transformer..."))
                    val builder = Transformer.Builder(context)
                        .setLooper(thread.looper)

                    when (targetFormat.uppercase(Locale.US)) {
                        "WEBM" -> builder
                            .setVideoMimeType(MimeTypes.VIDEO_VP9)
                            .setAudioMimeType(MimeTypes.AUDIO_OPUS)
                        "M4A", "AAC" -> builder
                            .setAudioMimeType(MimeTypes.AUDIO_AAC)
                        else -> builder
                            .setVideoMimeType(MimeTypes.VIDEO_H264)
                            .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    }

                    val mediaItem = MediaItem.fromUri(sourceUri)
                    val editedBuilder = EditedMediaItem.Builder(mediaItem)
                        .setRemoveVideo(removeVideo)

                    if (compressTo720p && !removeVideo) {
                        editedBuilder.setEffects(
                            Effects(emptyList(), listOf(Presentation.createForHeight(720)))
                        )
                    }

                    val progressHolder = ProgressHolder()
                    val scheduledPoll = object : Runnable {
                        override fun run() {
                            if (finished) return
                            val activeTransformer = transformer ?: return
                            val state = activeTransformer.getProgress(progressHolder)
                            if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                                onProgress(
                                    ConversionProgress.Running(
                                        fraction = (progressHolder.progress / 100f).coerceIn(0f, 0.99f),
                                        step = "Processing media (${progressHolder.progress}%)..."
                                    )
                                )
                            }
                            handler.postDelayed(this, 200L)
                        }
                    }
                    pollRunnable = scheduledPoll

                    val builtTransformer = builder.addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            finished = true
                            handler.removeCallbacks(scheduledPoll)
                            thread.quitSafely()
                            if (cont.isActive) {
                                cont.resume(
                                    ConversionResult.Success(
                                        outputUriString = outputPath,
                                        outputFileName = "",
                                        outputSizeBytes = exportResult.fileSizeBytes,
                                        mimeType = ""
                                    )
                                )
                            }
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            failAndQuit(exportException.message ?: "Media3 conversion failed.")
                        }
                    }).build()
                    transformer = builtTransformer

                    cont.invokeOnCancellation {
                        handler.post {
                            finished = true
                            handler.removeCallbacks(scheduledPoll)
                            runCatching { builtTransformer.cancel() }
                            thread.quitSafely()
                        }
                    }

                    builtTransformer.start(editedBuilder.build(), outputPath)
                    handler.postDelayed(scheduledPoll, 200L)
                } catch (t: Throwable) {
                    failAndQuit(t.message ?: "Unable to start Media3 conversion.")
                }
            }
        }
    }
}
