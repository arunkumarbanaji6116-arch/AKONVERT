package com.ak.akonvert.domain.model

/**
 * Status of a persisted local conversion job.
 */
enum class ConversionStatus {
    COMPLETED,
    FAILED,
    CANCELLED
}

/**
 * Persisted record of a local file conversion performed on device.
 */
data class ConversionRecord(
    val id: Long = 0L,
    val sourceFileName: String,
    val targetFileName: String,
    val sourceFormat: String,
    val targetFormat: String,
    val category: ToolCategory,
    val outputUri: String?,
    val outputSizeBytes: Long,
    val timestampMillis: Long,
    val status: ConversionStatus
)
