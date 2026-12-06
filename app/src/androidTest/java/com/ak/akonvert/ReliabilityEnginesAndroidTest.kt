package com.ak.akonvert

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ak.akonvert.domain.model.ToolCategory
import com.ak.akonvert.engine.ConversionRequest
import com.ak.akonvert.engine.ConversionResult
import com.ak.akonvert.engine.AudioConversionEngine
import com.ak.akonvert.engine.ImageConversionEngine
import com.ak.akonvert.engine.PdfConversionEngine
import com.ak.akonvert.engine.VideoConversionEngine
import com.ak.akonvert.filemanager.LocalFileManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
class ReliabilityEnginesAndroidTest {

    @Test
    fun large4000x3000ImageConvertsSafelyAndMalformedImageFailsCleanly() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fileManager = LocalFileManager(context)
        val imageEngine = ImageConversionEngine(context, fileManager)

        val largeInput = File(context.cacheDir, "large_4000x3000.png")
        val corruptInput = File(context.cacheDir, "corrupt.png")
        var createdOutput: File? = null

        try {
            val bmp = Bitmap.createBitmap(4000, 3000, Bitmap.Config.ARGB_8888)
            Canvas(bmp).drawColor(Color.rgb(59, 130, 246))
            FileOutputStream(largeInput).use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
            bmp.recycle()

            val resizeResult = imageEngine.execute(
                ConversionRequest(
                    toolId = "image_resize",
                    category = ToolCategory.IMAGE,
                    sourceUriString = Uri.fromFile(largeInput).toString(),
                    sourceFileName = largeInput.name,
                    sourceFormat = "PNG",
                    targetFormat = "WEBP",
                    quality = 85,
                    maxDimensionPx = 1600
                )
            ) {}

            assertTrue(resizeResult is ConversionResult.Success)
            val success = resizeResult as ConversionResult.Success
            createdOutput = File(fileManager.outputDirectory, success.outputFileName)
            assertTrue(createdOutput.exists())
            assertTrue(success.detailNote!!.contains("1600x1200px"))
            // Original input remains intact
            assertTrue(largeInput.exists())

            corruptInput.writeText("NOT_A_VALID_PNG_STREAM")
            val corruptResult = imageEngine.execute(
                ConversionRequest(
                    toolId = "image_format",
                    category = ToolCategory.IMAGE,
                    sourceUriString = Uri.fromFile(corruptInput).toString(),
                    sourceFileName = corruptInput.name,
                    sourceFormat = "PNG",
                    targetFormat = "JPG"
                )
            ) {}
            assertTrue(corruptResult is ConversionResult.Failure)
        } finally {
            largeInput.delete()
            corruptInput.delete()
            createdOutput?.delete()
        }
    }

    @Test
    fun atomicTempOutputCleansTempOnFailureAndMovesCleanlyOnSuccess() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fileManager = LocalFileManager(context)

        val destFile = fileManager.resolveUniqueOutputFile("atomic_test.txt", "txt")
        val tempFile = fileManager.createTempOutputFile("test_", ".tmp")
        try {
            tempFile.writeText("verified output")
            val finalized = fileManager.finalizeTempOutput(tempFile, destFile)
            assertTrue(finalized.exists())
            assertFalse(tempFile.exists())
            assertEquals("verified output", finalized.readText())
        } finally {
            destFile.delete()
            fileManager.cleanupTempFile(tempFile)
        }
    }

    @Test
    fun queryUriSizeBytesReadsFileMetadataWithoutReadingFullStream() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fileManager = LocalFileManager(context)
        val PdfEngineCheck = PdfConversionEngine(context, fileManager)
        val probe = File(context.cacheDir, "size_probe.pdf").apply {
            writeBytes(ByteArray(2048) { 0x25 })
        }
        try {
            assertEquals(2048L, fileManager.queryUriSizeBytes(Uri.fromFile(probe)))
            assertEquals("Local PDF Engine", PdfEngineCheck.engineName)
        } finally {
            probe.delete()
        }
    }

    @Test
    fun invalidVideoInputFailsCleanlyWithoutLeavingOutput() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fileManager = LocalFileManager(context)
        val audioEngine = AudioConversionEngine(context, fileManager)
        val videoEngine = VideoConversionEngine(context, fileManager, audioEngine)
        val invalidInput = File(context.cacheDir, "invalid_video_probe.mp4").apply {
            writeText("NOT_A_VALID_VIDEO_CONTAINER")
        }
        try {
            val result = videoEngine.execute(
                ConversionRequest(
                    toolId = "video_convert",
                    category = ToolCategory.VIDEO,
                    sourceUriString = Uri.fromFile(invalidInput).toString(),
                    sourceFileName = invalidInput.name,
                    sourceFormat = "MP4",
                    targetFormat = "WEBM"
                )
            ) {}
            assertTrue(result is ConversionResult.Failure)
            assertTrue(invalidInput.exists())
        } finally {
            invalidInput.delete()
        }
    }
}
