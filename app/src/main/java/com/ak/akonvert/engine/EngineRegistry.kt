package com.ak.akonvert.engine

import com.ak.akonvert.domain.model.ToolCategory

/**
 * Central registry mapping [ToolCategory] values to local [ConversionEngine] implementations.
 */
class EngineRegistry(
    engines: List<ConversionEngine> = emptyList()
) {
    private val engineMap: Map<ToolCategory, ConversionEngine> =
        engines.associateBy { it.category }

    fun getEngine(category: ToolCategory): ConversionEngine? = engineMap[category]

    fun inspectCategory(
        category: ToolCategory,
        inputFormat: String,
        targetFormat: String
    ): EngineCapabilityReport {
        val engine = engineMap[category]
        return engine?.inspectCapability(inputFormat, targetFormat)
            ?: EngineCapabilityReport(
                category = category,
                isEngineImplemented = false,
                summary = "${category.title} local engine is not registered."
            )
    }

    suspend fun executeConversion(
        request: ConversionRequest,
        onProgress: (ConversionProgress) -> Unit
    ): ConversionResult {
        val engine = engineMap[request.category]
        if (engine == null || !engine.isAvailableLocally) {
            return ConversionResult.NotImplementedYet(
                engineName = "${request.category.title} Engine",
                reason = "Local ${request.category.title.lowercase()} engine is not registered."
            )
        }
        return engine.execute(request, onProgress)
    }
}
