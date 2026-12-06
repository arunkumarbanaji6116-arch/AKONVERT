package com.ak.akonvert.domain.usecase

import com.ak.akonvert.domain.model.ConversionTool
import com.ak.akonvert.domain.model.LocalFileItem
import com.ak.akonvert.domain.repository.ToolCatalogRepository
import java.util.Locale

/**
 * Matches external shared files to the most relevant AKONVERT conversion tools.
 */
class MatchToolsForSharedFilesUseCase(
    private val toolCatalogRepository: ToolCatalogRepository
) {
    operator fun invoke(sharedFiles: List<LocalFileItem>): List<ConversionTool> {
        val allTools = toolCatalogRepository.getAllTools()
        if (sharedFiles.isEmpty()) return allTools

        val extensions = sharedFiles.map { it.extension.uppercase(Locale.US) }.toSet()
        val prioritizedIds = linkedSetOf<String>()

        if (extensions.all { it in IMAGE_EXTS }) {
            prioritizedIds += listOf("image_format", "image_resize", "image_exif", "pdf_from_images")
        }
        if (extensions.all { it in WORD_EXTS }) {
            prioritizedIds += listOf("doc_word_pdf")
        }
        if (extensions.all { it in TEXT_EXTS }) {
            prioritizedIds += listOf("doc_markdown_pdf", "doc_encoding")
        }
        if (extensions.all { it == "PDF" }) {
            if (sharedFiles.size > 1) {
                prioritizedIds += listOf("pdf_merge", "pdf_split", "pdf_compress", "pdf_organize")
            } else {
                prioritizedIds += listOf("pdf_split", "pdf_compress", "pdf_organize", "pdf_merge")
            }
        }
        if (extensions.all { it in VIDEO_EXTS }) {
            prioritizedIds += listOf("video_transcode", "video_extract_audio", "video_trim")
        }
        if (extensions.all { it in AUDIO_EXTS }) {
            prioritizedIds += listOf("audio_convert")
        }
        if (extensions.all { it in ARCHIVE_EXTS }) {
            prioritizedIds += listOf("archive_extract")
        }

        // Direct extension matching fallback for mixed batches
        if (prioritizedIds.isEmpty()) {
            allTools.forEach { tool ->
                if (extensions.any { ext -> ext in tool.inputFormats }) {
                    prioritizedIds += tool.id
                }
            }
        }

        // Always allow bundling shared files into an archive
        prioritizedIds += "archive_create"

        val byId = allTools.associateBy { it.id }
        return prioritizedIds.mapNotNull { byId[it] }
    }

    companion object {
        private val IMAGE_EXTS = setOf("PNG", "JPG", "JPEG", "WEBP", "HEIC", "BMP")
        private val WORD_EXTS = setOf("DOCX", "DOC", "RTF")
        private val TEXT_EXTS = setOf("TXT", "MD", "HTML", "HTM", "CSV")
        private val VIDEO_EXTS = setOf("MP4", "MKV", "MOV", "WEBM", "3GP")
        private val AUDIO_EXTS = setOf("MP3", "AAC", "M4A", "WAV", "FLAC", "OGG")
        private val ARCHIVE_EXTS = setOf("ZIP", "TAR", "GZ")
    }
}
