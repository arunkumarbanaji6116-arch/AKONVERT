package com.ak.akonvert.data.repository

import com.ak.akonvert.data.local.HistoryStorage
import com.ak.akonvert.domain.model.ConversionRecord
import com.ak.akonvert.domain.repository.ConversionHistoryRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Asynchronous SQLite history repository ensuring database open/migration/queries never
 * execute synchronously on the main UI thread.
 */
class ConversionHistoryRepositoryImpl(
    private val dbStorage: HistoryStorage,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    autoLoad: Boolean = true
) : ConversionHistoryRepository {

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val dbMutex = Mutex()
    private val recordsState = MutableStateFlow<List<ConversionRecord>>(emptyList())
    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: Flow<String?> = _lastError.asStateFlow()

    @Volatile
    private var initialLoadCompleted = false

    init {
        if (autoLoad) {
            scope.launch {
                loadInitialHistory()
            }
        }
    }

    suspend fun loadInitialHistory() = withContext(ioDispatcher) {
        dbMutex.withLock {
            if (initialLoadCompleted) return@withLock
            runCatching {
                recordsState.value = dbStorage.queryAll()
                _lastError.value = null
                initialLoadCompleted = true
            }.onFailure { err ->
                _lastError.value = err.message ?: "Unable to open conversion history database."
            }
        }
    }

    override fun observeHistory(): Flow<List<ConversionRecord>> = recordsState

    override fun observeRecent(limit: Int): Flow<List<ConversionRecord>> =
        recordsState.map { list -> list.take(limit) }

    override suspend fun insertRecord(record: ConversionRecord): Long = withContext(ioDispatcher) {
        dbMutex.withLock {
            runCatching {
                val insertedId = dbStorage.insert(record)
                recordsState.value = dbStorage.queryAll()
                _lastError.value = null
                initialLoadCompleted = true
                insertedId
            }.getOrElse { err ->
                _lastError.value = err.message ?: "Failed to record conversion history."
                -1L
            }
        }
    }

    override suspend fun deleteRecord(id: Long) = withContext(ioDispatcher) {
        dbMutex.withLock {
            runCatching {
                dbStorage.deleteById(id)
                recordsState.value = dbStorage.queryAll()
                _lastError.value = null
                initialLoadCompleted = true
            }.onFailure { err ->
                _lastError.value = err.message ?: "Failed to delete history entry."
            }
            Unit
        }
    }

    override suspend fun clearHistory() = withContext(ioDispatcher) {
        dbMutex.withLock {
            runCatching {
                dbStorage.deleteAll()
                recordsState.value = emptyList()
                _lastError.value = null
                initialLoadCompleted = true
            }.onFailure { err ->
                _lastError.value = err.message ?: "Failed to clear conversion history."
            }
            Unit
        }
    }
}
