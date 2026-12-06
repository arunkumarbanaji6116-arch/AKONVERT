package com.ak.akonvert.engine

import com.ak.akonvert.domain.model.ToolCategory

/**
 * Contract implemented by each local conversion engine in subsequent milestones.
 */
interface ConversionEngine {
    val category: ToolCategory
    val engineName: String
    val isAvailableLocally: Boolean
    val supportedInputFormats: Set<String>
    val supportedOutputFormats: Set<String>

    fun inspectCapability(inputFormat: String, targetFormat: String): EngineCapabilityReport

    suspend fun execute(
        request: ConversionRequest,
        onProgress: (ConversionProgress) -> Unit
    ): ConversionResult
}
