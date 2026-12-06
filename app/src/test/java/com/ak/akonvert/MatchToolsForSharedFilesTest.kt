package com.ak.akonvert

import com.ak.akonvert.data.repository.ToolCatalogRepositoryImpl
import com.ak.akonvert.domain.model.LocalFileItem
import com.ak.akonvert.domain.usecase.MatchToolsForSharedFilesUseCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchToolsForSharedFilesTest {

    private val useCase = MatchToolsForSharedFilesUseCase(ToolCatalogRepositoryImpl())

    private fun fakeFile(name: String, ext: String, mime: String = "application/octet-stream") =
        LocalFileItem(
            id = name,
            name = name,
            extension = ext,
            mimeType = mime,
            sizeBytes = 1024L,
            lastModifiedMillis = 1000L,
            uriString = "content://com.ak.akonvert.fileprovider/cache/$name"
        )

    @Test
    fun matchesImageFilesToImageAndPdfTools() {
        val tools = useCase(listOf(fakeFile("photo.png", "PNG", "image/png")))
        val ids = tools.map { it.id }
        assertEquals("image_format", ids.first())
        assertTrue(ids.contains("pdf_from_images"))
        assertTrue(ids.contains("archive_create"))
    }

    @Test
    fun matchesWordDocumentToWordToPdf() {
        val tools = useCase(listOf(fakeFile("resume.docx", "DOCX")))
        assertEquals("doc_word_pdf", tools.first().id)
    }

    @Test
    fun matchesSingleVsMultiplePdfsAppropriately() {
        val single = useCase(listOf(fakeFile("doc.pdf", "PDF", "application/pdf")))
        assertEquals("pdf_split", single.first().id)

        val multi = useCase(
            listOf(
                fakeFile("part1.pdf", "PDF", "application/pdf"),
                fakeFile("part2.pdf", "PDF", "application/pdf")
            )
        )
        assertEquals("pdf_merge", multi.first().id)
    }

    @Test
    fun matchesVideoAudioAndArchiveFiles() {
        assertEquals("video_transcode", useCase(listOf(fakeFile("clip.mp4", "MP4"))).first().id)
        assertEquals("audio_convert", useCase(listOf(fakeFile("song.mp3", "MP3"))).first().id)
        assertEquals("archive_extract", useCase(listOf(fakeFile("bundle.zip", "ZIP"))).first().id)
    }
}
