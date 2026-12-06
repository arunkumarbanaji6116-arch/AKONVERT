package com.ak.akonvert.ui.screens.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ak.akonvert.domain.model.ConversionRecord
import com.ak.akonvert.domain.model.ConversionStatus
import com.ak.akonvert.domain.repository.ConversionHistoryRepository
import com.ak.akonvert.engine.ConversionQueueJob
import com.ak.akonvert.engine.ConversionQueueManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HistoryUiState(
    val filter: ConversionStatus? = null,
    val records: List<ConversionRecord> = emptyList(),
    val queueJobs: List<ConversionQueueJob> = emptyList()
)

class HistoryViewModel(
    private val historyRepository: ConversionHistoryRepository,
    private val conversionQueueManager: ConversionQueueManager
) : ViewModel() {

    private val filterFlow = MutableStateFlow<ConversionStatus?>(null)

    val uiState: StateFlow<HistoryUiState> = combine(
        filterFlow,
        historyRepository.observeHistory(),
        conversionQueueManager.jobs
    ) { filter, records, jobs ->
        val filtered = if (filter == null) records else records.filter { it.status == filter }
        HistoryUiState(
            filter = filter,
            records = filtered,
            queueJobs = jobs
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HistoryUiState()
    )

    fun setFilter(status: ConversionStatus?) {
        filterFlow.value = status
    }

    fun cancelQueueJob(jobId: String) {
        conversionQueueManager.cancelJob(jobId)
    }

    fun clearFinishedQueueJobs() {
        conversionQueueManager.clearFinished()
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            historyRepository.clearHistory()
        }
    }

    class Factory(
        private val historyRepository: ConversionHistoryRepository,
        private val conversionQueueManager: ConversionQueueManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HistoryViewModel(historyRepository, conversionQueueManager) as T
        }
    }
}
