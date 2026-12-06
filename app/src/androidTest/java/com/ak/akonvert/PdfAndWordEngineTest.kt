package com.ak.akonvert

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ak.akonvert.domain.model.ToolCategory
import com.ak.akonvert.engine.ConversionRequest
import com.ak.akonvert.engine.ConversionResult
import com.ak.akonvert.engine.DocumentConversionEngine
import com.ak.akonvert.engine.PdfConversionEngine
import com.ak.akonvert.engine.PdfPageTransform
import com.ak.akonvert.filemanager.LocalFileManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class PdfAndWordEngineTest {

    @Test
    fun docxToPdfGeneratesMultiPageValidPdfAndOrganizeCompressWork() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fileManager = LocalFileManager(context)
        val docEngine = DocumentConversionEngine(context, fileManager)
        val pdfEngine = PdfConversionEngine(context, fileManager)

        val documentXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:pPr><w:pStyle w:val="Title"/></w:pPr><w:r><w:t>AKONVERT Report</w:t></w:r></w:p>
                <w:p><w:r><w:rPr><w:b/><w:color w:val="3B82F6"/></w:rPr><w:t>Formatted body text</w:t></w:r></w:p>
                <w:tbl><w:tr><w:tc><w:p><w:r><w:t>Col A</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Col B</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
                <w:p><w:r><w:br w:type="page"/></w:r></w:p>
                <w:p><w:r><w:t>Second page content</w:t></w:r></w:p>
              </w:body>
            </w:document>
        """.trimIndent()

        val tempDocx = File(context.cacheDir, "sample_word.docx")
        ZipOutputStream(FileOutputStream(tempDocx)).use { zos ->
            zos.putNextEntry(ZipEntry("word/document.xml"))
            zos.write(documentXml.toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()
        }

        val wordResult = docEngine.execute(
            ConversionRequest(
                toolId = "doc_word_pdf",
                category = ToolCategory.DOCUMENT,
                sourceUriString = Uri.fromFile(tempDocx).toString(),
                sourceFileName = "sample_word.docx",
                sourceFormat = "DOCX",
                targetFormat = "PDF"
            )
        ) {}

        assertTrue(wordResult is ConversionResult.Success)
        val success = wordResult as ConversionResult.Success
        assertTrue(success.outputFileName.endsWith(".pdf"))
        assertTrue(success.outputSizeBytes > 500L)

        val generatedPdfUri = Uri.parse(success.outputUriString)
        val pages = pdfEngine.inspectPdfPages(generatedPdfUri)
        assertEquals(2, pages.size)

        // Test PDF Compress
        val compressResult = pdfEngine.execute(
            ConversionRequest(
                toolId = "pdf_compress",
                category = ToolCategory.PDF,
                sourceUriString = success.outputUriString,
                sourceFileName = success.outputFileName,
                sourceFormat = "PDF",
                targetFormat = "PDF",
                quality = 60
            )
        ) {}
        assertTrue(compressResult is ConversionResult.Success)
        val compressedUri = Uri.parse((compressResult as ConversionResult.Success).outputUriString)
        assertEquals(2, pdfEngine.inspectPdfPages(compressedUri).size)

        // Test PDF Rotate & Reorder (swap pages & rotate page 0 by 90 deg)
        val organizeResult = pdfEngine.execute(
            ConversionRequest(
                toolId = "pdf_organize",
                category = ToolCategory.PDF,
                sourceUriString = success.outputUriString,
                sourceFileName = success.outputFileName,
                sourceFormat = "PDF",
                targetFormat = "PDF",
                pageTransforms = listOf(
                    PdfPageTransform(sourcePageIndex = 1, rotationDegrees = 90),
                    PdfPageTransform(sourcePageIndex = 0, rotationDegrees = 0)
                )
            )
        ) {}
        assertTrue(organizeResult is ConversionResult.Success)
        val organizedPages = pdfEngine.inspectPdfPages(Uri.parse((organizeResult as ConversionResult.Success).outputUriString))
        assertEquals(2, organizedPages.size)
        assertTrue(organizedPages[0].width > organizedPages[0].height) // Landscape after 90-degree rotation of A4
    }
}
