package com.ak.akonvert.data.repository

import com.ak.akonvert.domain.model.ConversionTool
import com.ak.akonvert.domain.model.ToolCategory
import com.ak.akonvert.domain.repository.ToolCatalogRepository

/**
 * Provides the structured catalog of AKONVERT tool suites and real local conversion actions.
 */
class ToolCatalogRepositoryImpl : ToolCatalogRepository {

    private val tools: List<ConversionTool> = listOf(
        // Image Converter
        ConversionTool(
            id = "image_format",
            category = ToolCategory.IMAGE,
            name = "Image Format Converter",
            description = "Convert photos and graphics between PNG, JPEG, and WEBP locally.",
            inputFormats = listOf("PNG", "JPG", "JPEG", "WEBP", "HEIC", "BMP"),
            outputFormats = listOf("PNG", "JPG", "WEBP"),
            isEngineImplemented = true
        ),
        ConversionTool(
            id = "image_resize",
            category = ToolCategory.IMAGE,
            name = "Resize & Compress Image",
            description = "Scale dimensions and control compression quality locally on device.",
            inputFormats = listOf("PNG", "JPG", "JPEG", "WEBP", "HEIC"),
            outputFormats = listOf("JPG", "WEBP", "PNG"),
            isEngineImplemented = true
        ),
        ConversionTool(
            id = "image_exif",
            category = ToolCategory.IMAGE,
            name = "Strip EXIF Metadata",
            description = "Remove camera, GPS, and device metadata before sharing.",
            inputFormats = listOf("JPG", "JPEG", "WEBP", "PNG"),
            outputFormats = listOf("JPG", "WEBP", "PNG"),
            isEngineImplemented = true
        ),

        // PDF Tools
        ConversionTool(
            id = "pdf_from_images",
            category = ToolCategory.PDF,
            name = "Images to PDF",
            description = "Combine one or more selected images into a multi-page PDF document.",
            inputFormats = listOf("PNG", "JPG", "JPEG", "WEBP", "HEIC"),
            outputFormats = listOf("PDF"),
            isEngineImplemented = true
        ),
        ConversionTool(
            id = "pdf_merge",
            category = ToolCategory.PDF,
            name = "Merge PDFs",
            description = "Join multiple PDF documents in order locally on your device.",
            inputFormats = listOf("PDF"),
            outputFormats = listOf("PDF"),
            isEngineImplemented = true
        ),
        ConversionTool(
            id = "pdf_split",
            category = ToolCategory.PDF,
            name = "Split & Extract PDF",
            description = "Extract page ranges to PDF or render pages into crisp PNG images or a ZIP bundle.",
            inputFormats = listOf("PDF"),
            outputFormats = listOf("PDF", "PNG", "ZIP"),
            isEngineImplemented = true
        ),
        ConversionTool(
            id = "pdf_compress",
            category = ToolCategory.PDF,
            name = "Compress PDF",
            description = "Reduce PDF file size locally using adjustable image quality and resolution.",
            inputFormats = listOf("PDF"),
            outputFormats = listOf("PDF"),
            isEngineImplemented = true
        ),
        ConversionTool(
            id = "pdf_organize",
            category = ToolCategory.PDF,
            name = "Rotate & Reorder PDF",
            description = "Visually rotate, reorder, or remove individual PDF pages locally.",
            inputFormats = listOf("PDF"),
            outputFormats = listOf("PDF"),
            isEngineImplemented = true
        ),

        // Video Converter
        ConversionTool(
            id = "video_transcode",
            category = ToolCategory.VIDEO,
            name = "Video Format Converter",
            description = "Transcode clips locally using Android Media3 hardware codecs.",
            inputFormats = listOf("MP4", "MKV", "MOV", "WEBM", "3GP"),
            outputFormats = listOf("MP4", "WEBM"),
            isEngineImplemented = true
        ),
        ConversionTool(
            id = "video_extract_audio",
            category = ToolCategory.VIDEO,
            name = "Extract Audio from Video",
            description = "Extract clean audio tracks from video files into M4A (AAC) or WAV.",
            inputFormats = listOf("MP4", "MKV", "MOV", "WEBM"),
            outputFormats = listOf("M4A", "WAV"),
            isEngineImplemented = true
        ),
        ConversionTool(
            id = "video_trim",
            category = ToolCategory.VIDEO,
            name = "Compress Video",
            description = "Re-encode video cleanly to reduce file size locally via Media3.",
            inputFormats = listOf("MP4", "MOV", "MKV", "WEBM"),
            outputFormats = listOf("MP4"),
            isEngineImplemented = true
        ),

        // Audio Converter
        ConversionTool(
            id = "audio_convert",
            category = ToolCategory.AUDIO,
            name = "Audio Format Converter",
            description = "Convert audio tracks locally to M4A (AAC) or uncompressed WAV.",
            inputFormats = listOf("MP3", "AAC", "M4A", "WAV", "FLAC", "OGG"),
            outputFormats = listOf("M4A", "WAV"),
            isEngineImplemented = true
        ),

        // Document Converter
        ConversionTool(
            id = "doc_word_pdf",
            category = ToolCategory.DOCUMENT,
            name = "Word to PDF (DOCX / DOC)",
            description = "Convert Word documents locally with headings, text styling, lists, tables, and embedded images.",
            inputFormats = listOf("DOCX", "DOC"),
            outputFormats = listOf("PDF"),
            isEngineImplemented = true
        ),
        ConversionTool(
            id = "doc_markdown_pdf",
            category = ToolCategory.DOCUMENT,
            name = "Text & Markdown to PDF",
            description = "Render plain text, Markdown, CSV, or HTML into formatted PDF pages.",
            inputFormats = listOf("TXT", "MD", "HTML", "CSV"),
            outputFormats = listOf("PDF", "HTML"),
            isEngineImplemented = true
        ),
        ConversionTool(
            id = "doc_encoding",
            category = ToolCategory.DOCUMENT,
            name = "Text & Markup Transform",
            description = "Convert locally between Markdown, HTML, CSV, and UTF-8 plain text.",
            inputFormats = listOf("MD", "HTML", "TXT", "CSV"),
            outputFormats = listOf("HTML", "TXT", "MD"),
            isEngineImplemented = true
        ),

        // Archive Tools
        ConversionTool(
            id = "archive_create",
            category = ToolCategory.ARCHIVE,
            name = "Create ZIP / TAR Archive",
            description = "Bundle one or more files into ZIP, TAR, or TAR.GZ archives locally.",
            inputFormats = listOf("ANY"),
            outputFormats = listOf("ZIP", "TAR", "GZ"),
            isEngineImplemented = true
        ),
        ConversionTool(
            id = "archive_extract",
            category = ToolCategory.ARCHIVE,
            name = "Extract Archive",
            description = "Safely unpack ZIP, TAR, and GZ archives into your AKONVERT workspace.",
            inputFormats = listOf("ZIP", "TAR", "GZ"),
            outputFormats = listOf("FOLDER"),
            isEngineImplemented = true
        )
    )

    override fun getCategories(): List<ToolCategory> = ToolCategory.entries

    override fun getAllTools(): List<ConversionTool> = tools

    override fun getToolsByCategory(category: ToolCategory): List<ConversionTool> =
        tools.filter { it.category == category }

    override fun getToolById(toolId: String): ConversionTool? =
        tools.firstOrNull { it.id == toolId }
}
