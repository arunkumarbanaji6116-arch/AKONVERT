package com.ak.akonvert.domain.model

/**
 * Represents a real local file inspected or managed inside AKONVERT's local workspace.
 */
data class LocalFileItem(
    val id: String,
    val name: String,
    val extension: String,
    val mimeType: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val uriString: String,
    val isAppOutput: Boolean = true
)
