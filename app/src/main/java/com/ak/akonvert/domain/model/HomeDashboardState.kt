package com.ak.akonvert.domain.model

/**
 * Aggregated state rendered by the Home dashboard.
 */
data class HomeDashboardState(
    val searchQuery: String = "",
    val categories: List<ToolCategory> = ToolCategory.entries,
    val matchingTools: List<ConversionTool> = emptyList(),
    val recentConversions: List<ConversionRecord> = emptyList(),
    val matchingFiles: List<LocalFileItem> = emptyList(),
    val localOutputCount: Int = 0,
    val localOutputBytes: Long = 0L,
    val isLoading: Boolean = false
)
