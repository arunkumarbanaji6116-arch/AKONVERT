package com.ak.akonvert.engine

import com.ak.akonvert.domain.model.ToolCategory

data class PdfPageTransform(
    val sourcePageIndex: Int,
    val rotationDegrees: Int = 0
)

/**
 * Input specification for a local conversion job.
 */
data class ConversionRequest(
    val toolId: String,
    val category: ToolCategory,
    val sourceUriString: String,
    val sourceFileName: String,
    val sourceFormat: String,
    val targetFormat: String,
    val additionalSourceUris: List<String> = emptyList(),
    val additionalSourceNames: List<String> = emptyList(),
    val quality: Int = 92,
    val maxDimensionPx: Int? = null,
    val pageRangeSpec: String = "",
    val pageTransforms: List<PdfPageTransform> = emptyList()
) {
    val allSourceUriStrings: List<String>
        get() = listOf(sourceUriString) + additionalSourceUris
}

/**
 * Progress emitted while a local engine processes a file.
 */
sealed interface ConversionProgress {
    data object Idle : ConversionProgress
    data class Preparing(val label: String) : ConversionProgress
    data class Running(val fraction: Float, val step: String) : ConversionProgress
    data class Completed(val result: ConversionResult) : ConversionProgress
}

/**
 * Explicit outcome of a local conversion attempt.
 */
sealed interface ConversionResult {
    data class Success(
        val outputUriString: String,
        val outputFileName: String,
        val outputSizeBytes: Long,
        val mimeType: String,
        val detailNote: String? = null
    ) : ConversionResult

    data class NotImplementedYet(
        val engineName: String,
        val reason: String
    ) : ConversionResult

    data class Failure(
        val errorMessage: String
    ) : ConversionResult
}

/**
 * Reports whether an engine can locally process a given input format.
 */
data class EngineCapabilityReport(
    val category: ToolCategory,
    val isEngineImplemented: Boolean,
    val summary: String
)
