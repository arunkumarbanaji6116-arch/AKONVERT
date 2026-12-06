package com.ak.akonvert

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.ak.akonvert.data.repository.ToolCatalogRepositoryImpl
import com.ak.akonvert.domain.model.ConversionRecord
import com.ak.akonvert.domain.model.ConversionStatus
import com.ak.akonvert.domain.model.ToolCategory
import com.ak.akonvert.domain.repository.ConversionHistoryRepository
import com.ak.akonvert.engine.ConversionEngine
import com.ak.akonvert.engine.ConversionProgress
import com.ak.akonvert.engine.ConversionQueueManager
import com.ak.akonvert.engine.ConversionRequest
import com.ak.akonvert.engine.ConversionResult
import com.ak.akonvert.engine.EngineCapabilityReport
import com.ak.akonvert.engine.EngineRegistry
import com.ak.akonvert.engine.PdfPageRangeParser
import com.ak.akonvert.engine.QueueJobState
import com.ak.akonvert.engine.WordAlignment
import com.ak.akonvert.engine.WordDocumentParser
import com.ak.akonvert.engine.WordPageBreak
import com.ak.akonvert.engine.WordParagraph
import com.ak.akonvert.engine.WordParagraphStyle
import com.ak.akonvert.engine.WordTable
import com.ak.akonvert.ui.theme.AkonvertPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class UpgradeFeaturesTest {

    @Test
    fun paletteHasOfficialBlueCyanMidnightColorsAndZeroViolet() {
        assertEquals(Color(0xFF090D18), AkonvertPalette.DarkBackground)
        assertEquals(Color(0xFF151D30), AkonvertPalette.DarkSurface)
        assertEquals(Color(0xFF1C2740), AkonvertPalette.DarkSurfaceElevated)
        assertEquals(Color(0xFF3B82F6), AkonvertPalette.DarkPrimary)
        assertEquals(Color(0xFF22D3EE), AkonvertPalette.DarkSecondary)
        assertEquals(Color(0xFFF8FAFC), AkonvertPalette.DarkTextPrimary)
        assertEquals(Color(0xFF94A3B8), AkonvertPalette.DarkTextSecondary)

        val allPaletteColors = listOf(
            AkonvertPalette.DarkPrimary,
            AkonvertPalette.DarkSecondary,
            AkonvertPalette.DarkCategoryImage,
            AkonvertPalette.DarkCategoryPdf,
            AkonvertPalette.DarkCategoryVideo,
            AkonvertPalette.DarkCategoryAudio,
            AkonvertPalette.DarkCategoryDocument,
            AkonvertPalette.DarkCategoryArchive,
            AkonvertPalette.LightPrimary,
            AkonvertPalette.LightSecondary,
            AkonvertPalette.LightCategoryImage,
            AkonvertPalette.LightCategoryPdf,
            AkonvertPalette.LightCategoryVideo,
            AkonvertPalette.LightCategoryAudio,
            AkonvertPalette.LightCategoryDocument,
            AkonvertPalette.LightCategoryArchive
        ).map { it.toArgb() }

        val forbiddenViolets = setOf(
            Color(0xFFA78BFA).toArgb(),
            Color(0xFF7C3AED).toArgb(),
            Color(0xFF818CF8).toArgb(),
            Color(0xFF4F46E5).toArgb()
        )
        allPaletteColors.forEach { argb ->
            assertFalse("Forbidden violet color found: 0x${argb.toUInt().toString(16)}", argb in forbiddenViolets)
        }
    }

    @Test
    fun catalogIncludesWordToPdfAndPdfToolkitWithRealEngines() {
        val repo = ToolCatalogRepositoryImpl()
        val ids = repo.getAllTools().map { it.id }.toSet()
        assertTrue("doc_word_pdf" in ids)
        assertTrue("pdf_compress" in ids)
        assertTrue("pdf_organize" in ids)
        assertTrue("pdf_split" in ids)
        assertTrue("pdf_merge" in ids)
        assertTrue(repo.getAllTools().all { it.isEngineImplemented })
    }

    @Test
    fun wordDocxParserExtractsHeadingsFormattingListsTablesAndPageBreaks() {
        val documentXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p>
                  <w:pPr><w:pStyle w:val="Heading1"/><w:jc w:val="center"/></w:pPr>
                  <w:r><w:rPr><w:b/></w:rPr><w:t>Project Spec</w:t></w:r>
                </w:p>
                <w:p>
                  <w:pPr><w:numPr><w:ilvl w:val="0"/><w:numId w:val="1"/></w:numPr></w:pPr>
                  <w:r><w:rPr><w:i/></w:rPr><w:t>First bullet</w:t></w:r>
                </w:p>
                <w:tbl>
                  <w:tr><w:tc><w:p><w:r><w:t>Name</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Value</w:t></w:r></w:p></w:tc></w:tr>
                  <w:tr><w:tc><w:p><w:r><w:t>Version</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>1.0.1</w:t></w:r></w:p></w:tc></w:tr>
                </w:tbl>
                <w:p><w:r><w:br w:type="page"/></w:r></w:p>
                <w:p><w:r><w:t>Page two</w:t></w:r></w:p>
              </w:body>
            </w:document>
        """.trimIndent()

        val docxBytes = buildZipBytes(
            mapOf("word/document.xml" to documentXml.toByteArray(StandardCharsets.UTF_8))
        )
        val parsed = WordDocumentParser.parse(ByteArrayInputStream(docxBytes), "spec.docx")

        assertEquals("DOCX", parsed.sourceFormatLabel)
        val h1 = parsed.blocks.filterIsInstance<WordParagraph>().first()
        assertEquals(WordParagraphStyle.HEADING_1, h1.style)
        assertEquals(WordAlignment.CENTER, h1.alignment)
        assertTrue(h1.runs.first().bold)
        assertEquals("Project Spec", h1.runs.first().text)

        val bullet = parsed.blocks.filterIsInstance<WordParagraph>()[1]
        assertTrue(bullet.listMarker?.contains("•") == true)
        assertTrue(bullet.runs.first().italic)

        val table = parsed.blocks.filterIsInstance<WordTable>().single()
        assertEquals(listOf("Name", "Value"), table.rows[0])
        assertEquals(listOf("Version", "1.0.1"), table.rows[1])

        assertTrue(parsed.blocks.any { it is WordPageBreak })
        assertTrue(parsed.blocks.filterIsInstance<WordParagraph>().any { it.runs.any { r -> r.text == "Page two" } })
    }

    @Test(expected = IllegalArgumentException::class)
    fun wordDocxParserRejectsEncryptedArchiveCleanly() {
        val encryptedDocx = buildZipBytes(
            mapOf("EncryptedPackage" to byteArrayOf(1, 2, 3, 4))
        )
        WordDocumentParser.parse(ByteArrayInputStream(encryptedDocx), "secret.docx")
    }

    @Test
    fun wordParserSupportsRtfBackedDocAndRejectsCorruptDoc() {
        val rtfDoc = "{\\rtf1\\ansi Hello AKONVERT\\par Second line}".toByteArray(StandardCharsets.ISO_8859_1)
        val parsed = WordDocumentParser.parse(ByteArrayInputStream(rtfDoc), "legacy.doc")
        val lines = parsed.blocks.filterIsInstance<WordParagraph>().flatMap { it.runs }.map { it.text }
        assertTrue(lines.contains("Hello AKONVERT"))
        assertTrue(lines.contains("Second line"))

        var failed = false
        try {
            WordDocumentParser.parse(ByteArrayInputStream(byteArrayOf(0x01, 0x02, 0x03)), "broken.doc")
        } catch (_: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun pdfPageRangeParserParsesAndValidatesRanges() {
        assertEquals(listOf(0, 1, 2, 4), PdfPageRangeParser.parseZeroBasedIndices("1-3, 5", 6))
        assertEquals(listOf(0, 1, 2), PdfPageRangeParser.parseZeroBasedIndices("", 3))
        assertEquals(listOf(0, 1, 2), PdfPageRangeParser.parseZeroBasedIndices("ALL", 3))

        var threw = false
        try {
            PdfPageRangeParser.parseZeroBasedIndices("4-2", 5)
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun conversionQueueProcessesBatchAndSurvivesSingleJobCancel() = runBlocking {
        val insertedRecords = mutableListOf<ConversionRecord>()
        var nextId = 1L
        val fakeHistory = object : ConversionHistoryRepository {
            private val flow = MutableStateFlow<List<ConversionRecord>>(emptyList())
            override fun observeHistory(): Flow<List<ConversionRecord>> = flow
            override fun observeRecent(limit: Int): Flow<List<ConversionRecord>> = flow
            override suspend fun insertRecord(record: ConversionRecord): Long {
                val id = nextId++
                insertedRecords += record.copy(id = id)
                flow.value = insertedRecords.toList()
                return id
            }
            override suspend fun deleteRecord(id: Long) {
                insertedRecords.removeAll { it.id == id }
                flow.value = insertedRecords.toList()
            }
            override suspend fun clearHistory() {
                insertedRecords.clear()
                flow.value = emptyList()
            }
        }
        val slowFakeEngine = object : ConversionEngine {
            override val category = ToolCategory.IMAGE
            override val engineName = "FakeImageEngine"
            override val isAvailableLocally = true
            override val supportedInputFormats = setOf("PNG")
            override val supportedOutputFormats = setOf("JPG")
            override fun inspectCapability(inputFormat: String, targetFormat: String) =
                EngineCapabilityReport(category, true, "Ready")
            override suspend fun execute(
                request: ConversionRequest,
                onProgress: (ConversionProgress) -> Unit
            ): ConversionResult {
                delay(if (request.sourceFileName == "first.png") 400 else 30)
                return ConversionResult.Success(
                    outputUriString = "content://test/${request.sourceFileName}.jpg",
                    outputFileName = "${request.sourceFileName}.jpg",
                    outputSizeBytes = 1024L,
                    mimeType = "image/jpeg"
                )
            }
        }

        val queue = ConversionQueueManager(EngineRegistry(listOf(slowFakeEngine)), fakeHistory)
        val req1 = ConversionRequest("image_format", ToolCategory.IMAGE, "content://1", "first.png", "PNG", "JPG")
        val req2 = ConversionRequest("image_format", ToolCategory.IMAGE, "content://2", "second.png", "PNG", "JPG")
        val ids = queue.enqueue(listOf("Image" to req1, "Image" to req2))

        delay(80)
        queue.cancelJob(ids[0])
        delay(250)

        val jobs = queue.jobs.value
        val job1 = jobs.first { it.id == ids[0] }
        val job2 = jobs.first { it.id == ids[1] }
        assertEquals(QueueJobState.CANCELLED, job1.state)
        assertEquals(QueueJobState.COMPLETED, job2.state)
        assertTrue(insertedRecords.any { it.status == ConversionStatus.CANCELLED })
        assertTrue(insertedRecords.any { it.status == ConversionStatus.COMPLETED })
    }

    private fun buildZipBytes(entries: Map<String, ByteArray>): ByteArray {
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
