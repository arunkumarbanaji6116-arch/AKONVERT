package com.ak.akonvert.domain.model

/**
 * Represents a concrete conversion or transformation action under a [ToolCategory].
 */
data class ConversionTool(
    val id: String,
    val category: ToolCategory,
    val name: String,
    val description: String,
    val inputFormats: List<String>,
    val outputFormats: List<String>,
    val isEngineImplemented: Boolean = false
)
