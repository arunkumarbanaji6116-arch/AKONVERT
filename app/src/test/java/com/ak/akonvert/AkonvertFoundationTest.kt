package com.ak.akonvert

import com.ak.akonvert.data.repository.ToolCatalogRepositoryImpl
import com.ak.akonvert.domain.model.AppSettings
import com.ak.akonvert.domain.model.ThemeMode
import com.ak.akonvert.domain.model.ToolCategory
import com.ak.akonvert.domain.usecase.SearchToolsAndFilesUseCase
import com.ak.akonvert.engine.ArchiveCodec
import com.ak.akonvert.engine.ConversionRequest
import com.ak.akonvert.engine.ConversionResult
import com.ak.akonvert.engine.DocumentTransform
import com.ak.akonvert.engine.EngineRegistry
import com.ak.akonvert.utils.FormatUtils
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class AkonvertFoundationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun searchFindsPdfToolsAndCategories() {
        val repo = ToolCatalogRepositoryImpl()
        val useCase = SearchToolsAndFilesUseCase(repo)

        val result = useCase(query = "pdf", files = emptyList(), records = emptyList())

        assertTrue(result.categories.contains(ToolCategory.PDF))
        assertTrue(result.tools.any { it.category == ToolCategory.PDF })
    }

    @Test
    fun formatUtilsFormatsBytesCorrectly() {
        assertEquals("0 B", FormatUtils.formatBytes(0L))
        assertEquals("512 B", FormatUtils.formatBytes(512L))
        assertEquals("1.0 KB", FormatUtils.formatBytes(1024L))
        assertEquals("1.5 MB", FormatUtils.formatBytes(1572864L))
    }

    @Test
    fun emptyEngineRegistryReportsMissingEngineWithoutFakingOutput() = runBlocking {
        val registry = EngineRegistry()
        val outcome = registry.executeConversion(
            ConversionRequest(
                toolId = "image_format",
                category = ToolCategory.IMAGE,
                sourceUriString = "content://test/sample.png",
                sourceFileName = "sample.png",
                sourceFormat = "PNG",
                targetFormat = "WEBP"
            )
        ) {}

        assertTrue(outcome is ConversionResult.NotImplementedYet)
    }

    @Test
    fun documentTransformConvertsMarkdownAndEscapesHtml() {
        val md = "# AKONVERT\n\nHello **world** and <script>alert(1)</script>!\n- Item `one`"
        val html = DocumentTransform.transformText(md, "MD", "HTML", title = "Note")

        assertTrue(html.contains("<h1>AKONVERT</h1>"))
        assertTrue(html.contains("<strong>world</strong>"))
        assertTrue(html.contains("<code>one</code>"))
        assertFalse(html.contains("<script>alert(1)</script>"))
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"))

        val plain = DocumentTransform.transformText(html, "HTML", "TXT")
        assertTrue(plain.contains("AKONVERT"))
        assertTrue(plain.contains("Hello world"))
    }

    @Test
    fun archiveCodecCreatesAndExtractsZipAndTarGzRoundTrip() {
        val entries = listOf(
            ArchiveCodec.ArchiveInputEntry("hello.txt", 5L) {
                ByteArrayInputStream("hello".toByteArray())
            },
            ArchiveCodec.ArchiveInputEntry("notes.md", 7L) {
                ByteArrayInputStream("# title".toByteArray())
            }
        )

        val zipBytes = ByteArrayOutputStream().apply {
            ArchiveCodec.createZip(entries, this)
        }.toByteArray()
        val zipOutDir = tempFolder.newFolder("zip_out")
        val zipExtracted = ArchiveCodec.extractZip(ByteArrayInputStream(zipBytes), zipOutDir)
        assertEquals(2, zipExtracted.size)
        assertEquals("hello", zipExtracted.first { it.name == "hello.txt" }.readText())

        val tarGzBytes = ByteArrayOutputStream().apply {
            ArchiveCodec.createTarGz(entries, this)
        }.toByteArray()
        val tarOutDir = tempFolder.newFolder("targz_out")
        val tarExtracted = ArchiveCodec.extractGzip(
            ByteArrayInputStream(tarGzBytes),
            "bundle.tar.gz",
            tarOutDir
        )
        assertEquals(2, tarExtracted.size)
        assertEquals("# title", tarExtracted.first { it.name == "notes.md" }.readText())
    }

    @Test(expected = SecurityException::class)
    fun archiveCodecBlocksPathTraversalZipSlip() {
        val targetDir = tempFolder.newFolder("safe_dir")
        ArchiveCodec.safeResolveEntry(targetDir, "../../evil.txt")
    }

    @Test
    fun themeModeDefaultsToDarkAndParsesModesSafely() {
        assertEquals(ThemeMode.DARK, AppSettings().themeMode)
        assertEquals(ThemeMode.DARK, ThemeMode.fromName(null))
        assertEquals(ThemeMode.DARK, ThemeMode.fromName("UNKNOWN"))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromName("LIGHT"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromName("SYSTEM"))
    }
}
