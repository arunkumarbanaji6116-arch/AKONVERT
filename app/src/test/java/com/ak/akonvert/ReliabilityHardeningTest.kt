package com.ak.akonvert

import com.ak.akonvert.engine.ArchiveCodec
import com.ak.akonvert.engine.ArchiveExtractionLimits
import com.ak.akonvert.engine.ArchiveLimitException
import com.ak.akonvert.engine.ImageSamplingCalculator
import com.ak.akonvert.engine.UnsupportedPcmEncodingException
import com.ak.akonvert.engine.VideoConversionEngine
import com.ak.akonvert.engine.WavAudioSpec
import com.ak.akonvert.engine.WordDocumentParser
import com.ak.akonvert.filemanager.StorageCheckResult
import com.ak.akonvert.filemanager.StoragePreflight
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Random
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ReliabilityHardeningTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun largeImageSamplingCalculatorComputesPowerOfTwoAndCapsPixels() {
        // 4000x3000 resized to 1600 -> sample 2 (2000x1500 decoded cleanly instead of 4000x3000)
        assertEquals(
            2,
            ImageSamplingCalculator.calculateInSampleSize(
                srcWidth = 4000,
                srcHeight = 3000,
                targetMaxDimension = 1600
            )
        )
        // 4000x3000 resized to 800 -> sample 4 (1000x750)
        assertEquals(
            4,
            ImageSamplingCalculator.calculateInSampleSize(
                srcWidth = 4000,
                srcHeight = 3000,
                targetMaxDimension = 800
            )
        )
        // 8000x6000 (48 MP) exceeds MAX_DECODE_PIXELS (16 MP) even if caller allows full 4096 dim
        val sample48Mp = ImageSamplingCalculator.calculateInSampleSize(
            srcWidth = 8000,
            srcHeight = 6000,
            targetMaxDimension = 4096
        )
        assertTrue(sample48Mp >= 2)
        assertTrue((8000L / sample48Mp) * (6000L / sample48Mp) <= ImageSamplingCalculator.MAX_DECODE_PIXELS)
        assertEquals(1600, ImageSamplingCalculator.resolveTargetMaxDimension(null, "image_resize"))
    }

    @Test
    fun tarStreamingHandlesLargeAndUnknownSizeStreamsRoundTrip() {
        val payloadA = ByteArray(128 * 1024) { idx -> (idx % 251).toByte() }
        val payloadB = ByteArray(48 * 1024) { idx -> ((idx * 3) % 199).toByte() }
        val tarFile = tempFolder.newFile("streamed.tar")
        val spoolDir = tempFolder.newFolder("tar_spool")

        tarFile.outputStream().use { out ->
            ArchiveCodec.createTar(
                entries = listOf(
                    ArchiveCodec.ArchiveInputEntry("known_large.bin", payloadA.size.toLong()) {
                        ByteArrayInputStream(payloadA)
                    },
                    // Unknown size (-1L) must spool to tempDir cleanly instead of buffering in RAM
                    ArchiveCodec.ArchiveInputEntry("unknown_size.bin", -1L) {
                        ByteArrayInputStream(payloadB)
                    }
                ),
                outputStream = out,
                tempDir = spoolDir
            )
        }
        // Temp spool files must be cleaned up automatically
        assertEquals(0, spoolDir.listFiles()?.size ?: 0)

        val extractDir = tempFolder.newFolder("tar_out")
        val extracted = tarFile.inputStream().use { ArchiveCodec.extractTar(it, extractDir) }
        assertEquals(2, extracted.size)
        assertArrayEquals(payloadA, extracted.first { it.name == "known_large.bin" }.readBytes())
        assertArrayEquals(payloadB, extracted.first { it.name == "unknown_size.bin" }.readBytes())
    }

    @Test
    fun zipExtractionRejectsEntryCountLimitAndCleansPartialOutput() {
        val zipBytes = buildZip(
            mapOf(
                "one.txt" to "1".toByteArray(),
                "two.txt" to "2".toByteArray(),
                "three.txt" to "3".toByteArray(),
                "four.txt" to "4".toByteArray()
            )
        )
        val outDir = tempFolder.newFolder("zip_count_limit")
        val strictLimits = ArchiveExtractionLimits(maxEntryCount = 3)

        try {
            ArchiveCodec.extractZip(ByteArrayInputStream(zipBytes), outDir, strictLimits)
            fail("Expected ArchiveLimitException for entry count > 3")
        } catch (expected: ArchiveLimitException) {
            assertTrue(expected.message!!.contains("entry limit"))
        }

        // Partial files from entries 1..3 must have been cleaned up on failure
        assertEquals(0, outDir.listFiles()?.size ?: 0)
    }

    @Test
    fun zipExtractionRejectsTotalSizeAndExpansionRatioAndCleansPartialOutput() {
        val repetitive = ByteArray(256 * 1024) { 'A'.code.toByte() }
        val zipBytes = buildZip(mapOf("bomb.txt" to repetitive))
        val outDir = tempFolder.newFolder("zip_size_limit")

        // 1. Total extracted limit
        val sizeLimits = ArchiveExtractionLimits(
            maxTotalExtractedBytes = 64 * 1024L,
            maxSingleEntryBytes = 512 * 1024L
        )
        try {
            ArchiveCodec.extractZip(ByteArrayInputStream(zipBytes), outDir, sizeLimits)
            fail("Expected ArchiveLimitException for exceeding total extraction size")
        } catch (_: ArchiveLimitException) {
            // Expected
        }
        assertEquals(0, outDir.listFiles()?.size ?: 0)

        // 2. Zip-bomb expansion ratio limit (>100x over >1 MB entry)
        val zeroBomb = ByteArray(1_200_000) // Compresses ~1000x in DEFLATE
        val bombZip = buildZip(mapOf("zeros.bin" to zeroBomb))
        val ratioLimits = ArchiveExtractionLimits(
            maxTotalExtractedBytes = 50L * 1024L * 1024L,
            maxSingleEntryBytes = 50L * 1024L * 1024L,
            maxCompressionRatio = 50.0
        )
        try {
            ArchiveCodec.extractZip(ByteArrayInputStream(bombZip), outDir, ratioLimits)
            fail("Expected ArchiveLimitException for excessive compression ratio")
        } catch (e: ArchiveLimitException) {
            assertTrue(e.message!!.contains("compression ratio"))
        }
        assertEquals(0, outDir.listFiles()?.size ?: 0)

        // 3. Zip-Slip protection remains effective
        try {
            ArchiveCodec.safeResolveEntry(outDir, "../../escape.txt")
            fail("Expected SecurityException for Zip-Slip path")
        } catch (_: SecurityException) {
            // Expected
        }
    }

    @Test
    fun wordParserRejectsOversizedInputsBeforeAndDuringReading() {
        var streamReadCalled = false
        val failingIfReadStream = object : InputStream() {
            override fun read(): Int {
                streamReadCalled = true
                return 0
            }
        }

        try {
            WordDocumentParser.parse(
                inputStream = failingIfReadStream,
                fileName = "huge.docx",
                knownSizeBytes = WordDocumentParser.MAX_INPUT_FILE_BYTES + 1L
            )
            fail("Expected IllegalArgumentException for oversized knownSizeBytes")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("safety limit"))
        }
        assertEquals(false, streamReadCalled)

        // Unknown size (-1L) must still abort immediately when streamed bytes cross custom limit
        val oversizedBytes = ByteArray(4096) { 0x41 }
        try {
            WordDocumentParser.parse(
                inputStream = ByteArrayInputStream(oversizedBytes),
                fileName = "unknown_huge.doc",
                knownSizeBytes = -1L,
                maxInputBytes = 1024L
            )
            fail("Expected IllegalArgumentException when streaming past maxInputBytes")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("safety limit"))
        }
    }

    @Test
    fun wavHeaderCalculationHandlesSupportedPcmFormatsAndRejectsUnsupported() {
        val pcm16 = WavAudioSpec.resolvePcmFormat(WavAudioSpec.PCM_ENCODING_16BIT)
        assertEquals(16, pcm16.bitsPerSample)
        assertEquals(WavAudioSpec.WAVE_FORMAT_PCM, pcm16.audioFormatCode)

        val header16 = WavAudioSpec.buildWavHeader(
            totalAudioLen = 88_200L,
            sampleRate = 44_100,
            channels = 2,
            spec = pcm16
        )
        assertEquals(44, header16.size)
        val buf = ByteBuffer.wrap(header16).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(header16, 0, 4))
        assertEquals(88_236, buf.getInt(4))
        assertEquals("WAVE", String(header16, 8, 4))
        assertEquals(1.toShort(), buf.getShort(20)) // WAVE_FORMAT_PCM
        assertEquals(2.toShort(), buf.getShort(22)) // Stereo
        assertEquals(44_100, buf.getInt(24))
        assertEquals(176_400, buf.getInt(28)) // 44100 * 2 * 2 bytes
        assertEquals(4.toShort(), buf.getShort(32)) // blockAlign
        assertEquals(16.toShort(), buf.getShort(34)) // bitsPerSample
        assertEquals("data", String(header16, 36, 4))
        assertEquals(88_200, buf.getInt(40))

        // IEEE float 32-bit encoding
        val pcmFloat = WavAudioSpec.resolvePcmFormat(WavAudioSpec.PCM_ENCODING_FLOAT)
        assertEquals(32, pcmFloat.bitsPerSample)
        assertEquals(WavAudioSpec.WAVE_FORMAT_IEEE_FLOAT, pcmFloat.audioFormatCode)

        // 8-bit & 24-bit integer PCM
        assertEquals(8, WavAudioSpec.resolvePcmFormat(WavAudioSpec.PCM_ENCODING_8BIT).bitsPerSample)
        assertEquals(24, WavAudioSpec.resolvePcmFormat(WavAudioSpec.PCM_ENCODING_24BIT_PACKED).bitsPerSample)

        // Unsupported PCM encoding must throw explicitly
        try {
            WavAudioSpec.resolvePcmFormat(9999)
            fail("Expected UnsupportedPcmEncodingException")
        } catch (_: UnsupportedPcmEncodingException) {
            // Expected
        }
    }

    @Test
    fun storagePreflightDetectsInsufficientAndSufficientFreeSpace() {
        val reqUnknown = StoragePreflight.estimateRequiredBytes(knownInputBytes = -1L)
        assertTrue(reqUnknown >= StoragePreflight.DEFAULT_UNKNOWN_INPUT_ESTIMATE_BYTES)

        val lowCheck = StoragePreflight.checkAvailableSpace(
            availableBytes = 4L * 1024L * 1024L,
            requiredBytes = 25L * 1024L * 1024L,
            operationLabel = "test conversion"
        )
        assertTrue(lowCheck is StorageCheckResult.Insufficient)
        assertTrue((lowCheck as StorageCheckResult.Insufficient).message.contains("Insufficient storage"))

        val okCheck = StoragePreflight.checkAvailableSpace(
            availableBytes = 100L * 1024L * 1024L,
            requiredBytes = 25L * 1024L * 1024L,
            operationLabel = "test conversion"
        )
        assertTrue(okCheck is StorageCheckResult.Sufficient)
    }

    @Test
    fun zipRollbackPreservesPreExistingKeepTxtAndCleansOnlyNewlyCreatedItems() {
        val destDir = tempFolder.newFolder("zip_existing_dest")
        val keepFile = File(destDir, "keep.txt").apply { writeText("important user data") }
        val existingSubDir = File(destDir, "existing_folder").apply { mkdirs() }
        val existingNested = File(existingSubDir, "old.txt").apply { writeText("keep nested") }

        val zipBytes = buildZip(
            linkedMapOf(
                "valid1.txt" to "hello".toByteArray(),
                "new_dir/deep/valid2.txt" to "nested".toByteArray(),
                "new_dir/bomb.bin" to ByteArray(256 * 1024) { 0x5A }
            )
        )
        val limits = ArchiveExtractionLimits(
            maxTotalExtractedBytes = 64 * 1024L,
            maxSingleEntryBytes = 512 * 1024L
        )

        try {
            ArchiveCodec.extractZip(ByteArrayInputStream(zipBytes), destDir, limits)
            fail("Expected ArchiveLimitException")
        } catch (_: ArchiveLimitException) {
            // Expected
        }

        assertTrue(destDir.exists())
        assertTrue(keepFile.exists())
        assertEquals("important user data", keepFile.readText())
        assertTrue(existingSubDir.exists())
        assertTrue(existingNested.exists())
        assertEquals("keep nested", existingNested.readText())

        // All items created by the failed extraction (including multi-level dirs) must be gone
        assertEquals(false, File(destDir, "valid1.txt").exists())
        assertEquals(false, File(destDir, "new_dir").exists())
    }

    @Test
    fun tarRollbackPreservesPreExistingKeepTxtAndTruncatedTarFailsSafely() {
        val destDir = tempFolder.newFolder("tar_existing_dest")
        val keepFile = File(destDir, "keep.txt").apply { writeText("keep tar sibling") }

        val tarBytes = buildRawTarWithPaths(
            listOf(
                "ok1.txt" to "alpha".toByteArray(),
                "nested/sub/ok2.txt" to "beta".toByteArray(),
                "oversized.bin" to ByteArray(128 * 1024) { 0x33 }
            )
        )
        val limits = ArchiveExtractionLimits(
            maxTotalExtractedBytes = 512 * 1024L,
            maxSingleEntryBytes = 32 * 1024L
        )

        try {
            ArchiveCodec.extractTar(ByteArrayInputStream(tarBytes), destDir, limits)
            fail("Expected ArchiveLimitException for oversized TAR entry")
        } catch (_: ArchiveLimitException) {
            // Expected
        }

        assertTrue(destDir.exists())
        assertTrue(keepFile.exists())
        assertEquals("keep tar sibling", keepFile.readText())
        assertEquals(false, File(destDir, "ok1.txt").exists())
        assertEquals(false, File(destDir, "nested").exists())
        assertEquals(false, File(destDir, "oversized.bin").exists())

        // Truncated/malformed TAR must throw EOFException instead of silently truncating & clean partial output
        val validThenTruncated = buildRawTarWithPaths(
            listOf(
                "partial_ok.txt" to "valid".toByteArray(),
                "truncated.bin" to ByteArray(4096) { 0x7F }
            )
        ).let { it.copyOf(it.size - 2048) }

        try {
            ArchiveCodec.extractTar(ByteArrayInputStream(validThenTruncated), destDir)
            fail("Expected EOFException on truncated TAR payload")
        } catch (_: EOFException) {
            // Expected
        }
        assertTrue(keepFile.exists())
        assertEquals("keep tar sibling", keepFile.readText())
        assertEquals(false, File(destDir, "partial_ok.txt").exists())
        assertEquals(false, File(destDir, "truncated.bin").exists())
    }

    @Test
    fun zipRatioAccountingIsolatesEntriesHandlesSmallEmptyAndRejectsMalformed() {
        // Entry 1: empty + Entry 2: tiny + Entry 3: ~1.1 MB pseudo-random legitimate payload (no false positive)
        val randomBytes = ByteArray(1_150_000).also { Random(42L).nextBytes(it) }
        val validMultiZip = buildZip(
            linkedMapOf(
                "empty.txt" to ByteArray(0),
                "tiny.txt" to "ok".toByteArray(),
                "legit_large.bin" to randomBytes
            )
        )
        val validOut = tempFolder.newFolder("zip_ratio_valid")
        val extracted = ArchiveCodec.extractZip(ByteArrayInputStream(validMultiZip), validOut)
        assertEquals(3, extracted.size)
        assertEquals(0L, File(validOut, "empty.txt").length())
        assertArrayEquals(randomBytes, File(validOut, "legit_large.bin").readBytes())

        // Entry 1's 1.1 MB compressed bytes must NOT bleed into Entry 2's Zip-bomb ratio check
        val mixedBombZip = buildZip(
            linkedMapOf(
                "legit_first.bin" to randomBytes,
                "hidden_bomb.bin" to ByteArray(1_200_000) // ~1 KB compressed -> >500x ratio
            )
        )
        val bombOut = tempFolder.newFolder("zip_mixed_bomb")
        val keepInBombOut = File(bombOut, "keep.txt").apply { writeText("stay safe") }
        try {
            ArchiveCodec.extractZip(ByteArrayInputStream(mixedBombZip), bombOut)
            fail("Expected ArchiveLimitException on second entry Zip bomb")
        } catch (e: ArchiveLimitException) {
            assertTrue(e.message!!.contains("hidden_bomb.bin"))
        }
        assertTrue(keepInBombOut.exists())
        assertEquals(false, File(bombOut, "legit_first.bin").exists())
        assertEquals(false, File(bombOut, "hidden_bomb.bin").exists())

        // Malformed ZIP fails safely and leaves pre-existing keep.txt intact
        val corruptZip = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x01, 0x02, 0x03)
        try {
            ArchiveCodec.extractZip(ByteArrayInputStream(corruptZip), bombOut)
            fail("Expected failure on malformed ZIP bytes")
        } catch (_: Throwable) {
            // Expected
        }
        assertTrue(keepInBombOut.exists())
    }

    @Test
    fun videoOutputValidationRejectsMissingAndEmptyFilesAndAcceptsNonEmptyFile() {
        val missing = File(tempFolder.root, "missing_output.mp4")
        val empty = tempFolder.newFile("empty_output.mp4")
        val valid = tempFolder.newFile("valid_output.mp4").apply {
            writeBytes(byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70))
        }

        assertTrue(VideoConversionEngine.validateNonEmptyOutputFile(null) != null)
        assertTrue(VideoConversionEngine.validateNonEmptyOutputFile(missing) != null)
        assertTrue(VideoConversionEngine.validateNonEmptyOutputFile(empty) != null)
        assertEquals(null, VideoConversionEngine.validateNonEmptyOutputFile(valid))
    }

    private fun buildRawTarWithPaths(entries: List<Pair<String, ByteArray>>): ByteArray {
        val baos = ByteArrayOutputStream()
        for ((name, data) in entries) {
            val header = ByteArray(512)
            val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
            System.arraycopy(nameBytes, 0, header, 0, minOf(nameBytes.size, 100))
            fun putOctal(off: Int, len: Int, value: Long) {
                val s = java.lang.Long.toOctalString(value).padStart(len - 1, '0').toByteArray(StandardCharsets.US_ASCII)
                System.arraycopy(s, 0, header, off, s.size)
            }
            putOctal(100, 8, 420L)
            putOctal(108, 8, 0L)
            putOctal(116, 8, 0L)
            putOctal(124, 12, data.size.toLong())
            putOctal(136, 12, 0L)
            for (i in 148 until 156) header[i] = ' '.code.toByte()
            header[156] = '0'.code.toByte()
            val chk = header.sumOf { it.toInt() and 0xFF }.toLong()
            val chkBytes = String.format("%06o\u0000 ", chk).toByteArray(StandardCharsets.US_ASCII)
            System.arraycopy(chkBytes, 0, header, 148, 8)
            baos.write(header)
            baos.write(data)
            val rem = data.size % 512
            if (rem != 0) baos.write(ByteArray(512 - rem))
        }
        baos.write(ByteArray(1024))
        return baos.toByteArray()
    }

    private fun buildZip(entries: Map<String, ByteArray>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            entries.forEach { (name, data) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }
}
