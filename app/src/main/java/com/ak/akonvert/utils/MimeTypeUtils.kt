package com.ak.akonvert.utils

import android.webkit.MimeTypeMap
import java.util.Locale

object MimeTypeUtils {
    fun extensionFromName(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        return if (dot in 1 until fileName.length - 1) {
            fileName.substring(dot + 1).uppercase(Locale.US)
        } else {
            "FILE"
        }
    }

    fun mimeTypeForExtension(extension: String): String {
        val clean = extension.lowercase(Locale.US).trimStart('.')
        return when (clean) {
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "doc" -> "application/msword"
            "md" -> "text/markdown"
            "csv" -> "text/csv"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(clean)
                ?: "application/octet-stream"
        }
    }

    fun mimeFilterForTool(toolId: String, categoryId: String): Array<String> {
        return when (toolId) {
            "doc_word_pdf" -> arrayOf(
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/msword",
                "application/octet-stream",
                "*/*"
            )
            "pdf_merge", "pdf_split", "pdf_compress", "pdf_organize" -> arrayOf("application/pdf")
            "pdf_from_images" -> arrayOf("image/*")
            else -> mimeFilterForCategory(categoryId)
        }
    }

    fun mimeFilterForCategory(categoryId: String): Array<String> {
        return when (categoryId) {
            "image" -> arrayOf("image/*")
            "pdf" -> arrayOf("application/pdf", "image/*")
            "video" -> arrayOf("video/*")
            "audio" -> arrayOf("audio/*")
            "document" -> arrayOf(
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/msword",
                "text/*",
                "application/octet-stream",
                "*/*"
            )
            "archive" -> arrayOf(
                "application/zip",
                "application/x-tar",
                "application/gzip",
                "application/octet-stream",
                "*/*"
            )
            else -> arrayOf("*/*")
        }
    }
}
