package com.ak.akonvert.engine

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.ak.akonvert.domain.model.ToolCategory
import com.ak.akonvert.filemanager.LocalFileManager
import com.ak.akonvert.filemanager.StorageCheckResult
import com.ak.akonvert.utils.MimeTypeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.coroutines.coroutineContext

class UnsupportedPcmEncodingException(message: String) : IllegalArgumentException(message)

/**
 * Pure-Kotlin PCM encoding & RIFF/WAVE header builder validated across 8/16/24/32-bit integer
 * and 32-bit IEEE float PCM encodings.
 */
object WavAudioSpec {
    const val PCM_ENCODING_16BIT = AudioFormat.ENCODING_PCM_16BIT // 2
    const val PCM_ENCODING_8BIT = AudioFormat.ENCODING_PCM_8BIT // 3
    const val PCM_ENCODING_FLOAT = AudioFormat.ENCODING_PCM_FLOAT // 4
    const val PCM_ENCODING_24BIT_PACKED = 21
    const val PCM_ENCODING_32BIT = 22

    const val WAVE_FORMAT_PCM: Short = 1
    const val WAVE_FORMAT_IEEE_FLOAT: Short = 3
    const val MAX_WAV_DATA_BYTES: Long = 0xFFFFFFFFL - 36L

    data class WavFormatSpec(
        val bitsPerSample: Int,
        val audioFormatCode: Short,
        val description: String
    )

    fun resolvePcmFormat(pcmEncoding: Int): WavFormatSpec = when (pcmEncoding) {
        PCM_ENCODING_8BIT -> WavFormatSpec(8, WAVE_FORMAT_PCM, "8-bit PCM")
        PCM_ENCODING_16BIT -> WavFormatSpec(16, WAVE_FORMAT_PCM, "16-bit PCM")
        PCM_ENCODING_24BIT_PACKED -> WavFormatSpec(24, WAVE_FORMAT_PCM, "24-bit PCM")
        PCM_ENCODING_32BIT -> WavFormatSpec(32, WAVE_FORMAT_PCM, "32-bit PCM")
        PCM_ENCODING_FLOAT -> WavFormatSpec(32, WAVE_FORMAT_IEEE_FLOAT, "32-bit Float")
        else -> throw UnsupportedPcmEncodingException(
            "Unsupported decoded audio PCM encoding ($pcmEncoding)."
        )
    }

    fun buildWavHeader(
        totalAudioLen: Long,
        sampleRate: Int,
        channels: Int,
        spec: WavFormatSpec
    ): ByteArray {
        require(sampleRate > 0) { "Invalid audio sample rate: $sampleRate" }
        require(channels in 1..16) { "Invalid audio channel count: $channels" }
        require(totalAudioLen in 0L..MAX_WAV_DATA_BYTES) {
            "Audio stream size ($totalAudioLen bytes) exceeds 4 GB RIFF WAV limit."
        }

        val blockAlign = channels * (spec.bitsPerSample / 8)
        val byteRate = sampleRate.toLong() * blockAlign.toLong()
        val totalDataLen = totalAudioLen + 36L

        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen.toInt())
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM/IEEE fmt chunk size
            putShort(spec.audioFormatCode)
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate.toInt())
            putShort(blockAlign.toShort())
            putShort(spec.bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(totalAudioLen.toInt())
        }.array()
    }
}

@OptIn(UnstableApi::class)
class AudioConversionEngine(
    private val context: Context,
    private val fileManager: LocalFileManager
) : ConversionEngine {

    override val category: ToolCategory = ToolCategory.AUDIO
    override val engineName: String = "Local Audio Engine"
    override val isAvailableLocally: Boolean = true
    override val supportedInputFormats: Set<String> = setOf("MP3", "AAC", "M4A", "WAV", "FLAC", "OGG", "MP4", "MKV", "MOV", "WEBM")
    override val supportedOutputFormats: Set<String> = setOf("M4A", "WAV")

    override fun inspectCapability(inputFormat: String, targetFormat: String): EngineCapabilityReport {
        return EngineCapabilityReport(
            category = category,
            isEngineImplemented = true,
            summary = "Ready to convert audio locally to $targetFormat using Android MediaCodec / Media3."
        )
    }

    override suspend fun execute(
        request: ConversionRequest,
        onProgress: (ConversionProgress) -> Unit
    ): ConversionResult {
        val target = request.targetFormat.uppercase(Locale.US)
        val sourceUri = Uri.parse(request.sourceUriString)
        val knownBytes = fileManager.queryUriSizeBytes(sourceUri) ?: -1L
        val storageCheck = fileManager.checkStorageForOperation(
            knownInputBytes = knownBytes,
            operationLabel = "audio conversion to $target",
            multiplier = if (target == "WAV") 10.0 else 1.5
        )
        if (storageCheck is StorageCheckResult.Insufficient) {
            return ConversionResult.Failure(storageCheck.message)
        }

        return when (target) {
            "WAV" -> decodeAudioToWav(sourceUri, request.sourceFileName, onProgress)
            "M4A", "AAC" -> {
                val outFile = fileManager.resolveUniqueOutputFile(request.sourceFileName, "m4a")
                var tempFile: File? = fileManager.createTempOutputFile("aud_", ".m4a")
                try {
                    val result = VideoConversionEngine.runTransformer(
                        context = context,
                        sourceUri = sourceUri,
                        outputPath = tempFile!!.absolutePath,
                        targetFormat = "M4A",
                        removeVideo = true,
                        compressTo720p = false,
                        onProgress = onProgress
                    )
                    if (result !is ConversionResult.Success) {
                        return result
                    }
                    fileManager.finalizeTempOutput(tempFile, outFile)
                    tempFile = null
                    fileManager.refreshWorkspaceFiles()
                    ConversionResult.Success(
                        outputUriString = fileManager.buildFileProviderUri(outFile).toString(),
                        outputFileName = outFile.name,
                        outputSizeBytes = outFile.length(),
                        mimeType = MimeTypeUtils.mimeTypeForExtension("m4a"),
                        detailNote = "Encoded AAC/M4A locally"
                    )
                } finally {
                    fileManager.cleanupTempFile(tempFile)
                }
            }
            else -> ConversionResult.Failure("Unsupported audio output format: $target")
        }
    }

    private suspend fun decodeAudioToWav(
        sourceUri: Uri,
        sourceFileName: String,
        onProgress: (ConversionProgress) -> Unit
    ): ConversionResult = withContext(Dispatchers.IO) {
        onProgress(ConversionProgress.Preparing("Extracting audio stream..."))
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        val outFile = fileManager.resolveUniqueOutputFile(sourceFileName, "wav")
        var tempFile: File? = null

        try {
            extractor.setDataSource(context, sourceUri, null)
            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || inputFormat == null) {
                return@withContext ConversionResult.Failure("No audio track found in selected file.")
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)!!
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }

            var sampleRate = inputFormat.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, 44100)
            var channels = inputFormat.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 2)
            var pcmEncoding = inputFormat.getIntegerOrDefault(
                MediaFormat.KEY_PCM_ENCODING,
                WavAudioSpec.PCM_ENCODING_16BIT
            )
            var wavSpec = WavAudioSpec.resolvePcmFormat(pcmEncoding)

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(inputFormat, null, null, 0)
                start()
            }

            // Re-inspect decoder output format immediately if available on API 26+
            runCatching { codec.outputFormat }.getOrNull()?.let { outFmt ->
                sampleRate = outFmt.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                channels = outFmt.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, channels)
                if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                    pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    wavSpec = WavAudioSpec.resolvePcmFormat(pcmEncoding)
                }
            }

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var totalPcmBytes = 0L
            tempFile = fileManager.createTempOutputFile("aud_", ".wav")

            BufferedOutputStream(FileOutputStream(tempFile)).use { bos ->
                // Reserve placeholder 44-byte WAV header
                bos.write(ByteArray(44))

                while (!outputDone) {
                    coroutineContext.ensureActive()

                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)!!
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val pts = extractor.sampleTime
                                codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                extractor.advance()
                                if (durationUs > 0L) {
                                    onProgress(
                                        ConversionProgress.Running(
                                            fraction = (pts.toFloat() / durationUs.toFloat()).coerceIn(0f, 0.99f),
                                            step = "Decoding PCM audio to WAV..."
                                        )
                                    )
                                }
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFmt = codec.outputFormat
                            sampleRate = outFmt.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                            channels = outFmt.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, channels)
                            pcmEncoding = if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            } else {
                                WavAudioSpec.PCM_ENCODING_16BIT
                            }
                            wavSpec = WavAudioSpec.resolvePcmFormat(pcmEncoding)
                        }
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && bufferInfo.size > 0) {
                                if (totalPcmBytes + bufferInfo.size > WavAudioSpec.MAX_WAV_DATA_BYTES) {
                                    codec.releaseOutputBuffer(outIdx, false)
                                    throw IllegalStateException("Decoded WAV audio exceeds 4 GB RIFF limit.")
                                }
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                val chunk = ByteArray(bufferInfo.size)
                                outBuf.get(chunk)
                                bos.write(chunk)
                                totalPcmBytes += chunk.size
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
            }

            coroutineContext.ensureActive()
            writeWavHeader(tempFile, totalPcmBytes, sampleRate, channels, wavSpec)
            fileManager.finalizeTempOutput(tempFile, outFile)
            tempFile = null
            fileManager.refreshWorkspaceFiles()

            ConversionResult.Success(
                outputUriString = fileManager.buildFileProviderUri(outFile).toString(),
                outputFileName = outFile.name,
                outputSizeBytes = outFile.length(),
                mimeType = "audio/wav",
                detailNote = "${sampleRate} Hz • ${channels}ch ${wavSpec.description} WAV"
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            ConversionResult.Failure(t.message ?: "WAV conversion failed.")
        } finally {
            fileManager.cleanupTempFile(tempFile)
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun writeWavHeader(
        file: File,
        totalAudioLen: Long,
        sampleRate: Int,
        channels: Int,
        spec: WavAudioSpec.WavFormatSpec
    ) {
        val header = WavAudioSpec.buildWavHeader(
            totalAudioLen = totalAudioLen,
            sampleRate = sampleRate,
            channels = channels,
            spec = spec
        )
        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0L)
            raf.write(header)
        }
    }

    private fun MediaFormat.getIntegerOrDefault(key: String, default: Int): Int {
        return if (containsKey(key)) getInteger(key) else default
    }
}
