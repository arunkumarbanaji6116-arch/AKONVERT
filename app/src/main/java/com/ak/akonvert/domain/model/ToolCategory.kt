package com.ak.akonvert.domain.model

/**
 * Core tool categories available in AKONVERT.
 */
enum class ToolCategory(
    val id: String,
    val title: String,
    val subtitle: String,
    val primaryFormats: List<String>
) {
    IMAGE(
        id = "image",
        title = "Image converter",
        subtitle = "Convert, resize & strip metadata locally",
        primaryFormats = listOf("PNG", "JPG", "WEBP", "HEIC")
    ),
    PDF(
        id = "pdf",
        title = "PDF tools",
        subtitle = "Merge, split, render & images to PDF",
        primaryFormats = listOf("PDF", "PNG", "ZIP")
    ),
    VIDEO(
        id = "video",
        title = "Video converter",
        subtitle = "Transcode, compress & extract audio tracks",
        primaryFormats = listOf("MP4", "WEBM", "M4A", "WAV")
    ),
    AUDIO(
        id = "audio",
        title = "Audio converter",
        subtitle = "Convert tracks locally to M4A & WAV",
        primaryFormats = listOf("M4A", "WAV", "MP3", "FLAC")
    ),
    DOCUMENT(
        id = "document",
        title = "Document converter",
        subtitle = "Transform plain text, Markdown, CSV & HTML",
        primaryFormats = listOf("TXT", "MD", "HTML", "PDF")
    ),
    ARCHIVE(
        id = "archive",
        title = "Archive tools",
        subtitle = "Create & extract compressed archives",
        primaryFormats = listOf("ZIP", "TAR", "GZ")
    );

    companion object {
        fun fromId(id: String): ToolCategory? = entries.firstOrNull { it.id == id }
    }
}
