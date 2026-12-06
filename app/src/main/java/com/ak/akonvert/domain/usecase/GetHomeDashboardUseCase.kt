package com.ak.akonvert.domain.usecase

import com.ak.akonvert.domain.model.HomeDashboardState
import com.ak.akonvert.domain.model.LocalFileItem
import com.ak.akonvert.domain.repository.ConversionHistoryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * Combines search query, local workspace files, and recent conversion records
 * into a single reactive [HomeDashboardState].
 */
class GetHomeDashboardUseCase(
    private val historyRepository: ConversionHistoryRepository,
    private val searchUseCase: SearchToolsAndFilesUseCase
) {
    operator fun invoke(
        queryFlow: Flow<String>,
        localFilesFlow: Flow<List<LocalFileItem>>
    ): Flow<HomeDashboardState> {
        return combine(
            queryFlow,
            localFilesFlow,
            historyRepository.observeRecent(limit = 5)
        ) { query, files, recentRecords ->
            val filtered = searchUseCase(
                query = query,
                files = files,
                records = recentRecords
            )
            HomeDashboardState(
                searchQuery = query,
                categories = filtered.categories,
                matchingTools = filtered.tools,
                recentConversions = filtered.records,
                matchingFiles = filtered.files,
                localOutputCount = files.size,
                localOutputBytes = files.sumOf { it.sizeBytes },
                isLoading = false
            )
        }
    }
}
