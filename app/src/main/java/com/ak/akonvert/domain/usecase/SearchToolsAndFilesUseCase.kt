package com.ak.akonvert.domain.usecase

import com.ak.akonvert.domain.model.ConversionRecord
import com.ak.akonvert.domain.model.ConversionTool
import com.ak.akonvert.domain.model.LocalFileItem
import com.ak.akonvert.domain.model.ToolCategory
import com.ak.akonvert.domain.repository.ToolCatalogRepository

/**
 * Filters tool categories, individual tools, local files, and conversion records
 * against a user query without altering order unnecessarily.
 */
class SearchToolsAndFilesUseCase(
    private val toolCatalogRepository: ToolCatalogRepository
) {
    data class SearchResult(
        val categories: List<ToolCategory>,
        val tools: List<ConversionTool>,
        val files: List<LocalFileItem>,
        val records: List<ConversionRecord>
    )

    operator fun invoke(
        query: String,
        files: List<LocalFileItem>,
        records: List<ConversionRecord>
    ): SearchResult {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return SearchResult(
                categories = toolCatalogRepository.getCategories(),
                tools = emptyList(),
                files = emptyList(),
                records = records
            )
        }

        val needle = trimmed.lowercase()
        val allTools = toolCatalogRepository.getAllTools()

        val matchingTools = allTools.filter { tool ->
            tool.name.lowercase().contains(needle) ||
                tool.description.lowercase().contains(needle) ||
                tool.category.title.lowercase().contains(needle) ||
                tool.inputFormats.any { it.lowercase().contains(needle) } ||
                tool.outputFormats.any { it.lowercase().contains(needle) }
        }

        val matchingCategories = toolCatalogRepository.getCategories().filter { category ->
            category.title.lowercase().contains(needle) ||
                category.subtitle.lowercase().contains(needle) ||
                category.primaryFormats.any { it.lowercase().contains(needle) } ||
                matchingTools.any { it.category == category }
        }

        val matchingFiles = files.filter { file ->
            file.name.lowercase().contains(needle) ||
                file.extension.lowercase().contains(needle)
        }

        val matchingRecords = records.filter { record ->
            record.sourceFileName.lowercase().contains(needle) ||
                record.targetFileName.lowercase().contains(needle) ||
                record.sourceFormat.lowercase().contains(needle) ||
                record.targetFormat.lowercase().contains(needle)
        }

        return SearchResult(
            categories = matchingCategories,
            tools = matchingTools,
            files = matchingFiles,
            records = matchingRecords
        )
    }
}
