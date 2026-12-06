package com.ak.akonvert.engine

import com.ak.akonvert.domain.model.ConversionRecord
import com.ak.akonvert.domain.model.ConversionStatus
import com.ak.akonvert.domain.repository.ConversionHistoryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

enum class QueueJobState {
    QUEUED,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class ConversionQueueJob(
    val id: String = UUID.randomUUID().toString(),
    val toolId: String,
    val toolName: String,
    val fileName: String,
    val sourceFormat: String,
    val targetFormat: String,
    val request: ConversionRequest,
    val state: QueueJobState = QueueJobState.QUEUED,
    val progressFraction: Float = 0f,
    val statusText: String = "Queued",
    val result: ConversionResult? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
)

/**
 * Application-scoped local conversion queue managing single & batch jobs,
 * live status reporting, per-job cancellation, and SQLite conversion history logging.
 */
class ConversionQueueManager(
    private val engineRegistry: EngineRegistry,
    private val historyRepository: ConversionHistoryRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _jobs = MutableStateFlow<List<ConversionQueueJob>>(emptyList())
    val jobs: StateFlow<List<ConversionQueueJob>> = _jobs.asStateFlow()

    private val pendingQueue = ArrayDeque<String>()
    private var processorJob: Job? = null
    private var currentItemJob: Job? = null
    private var activeExecutionJobId: String? = null

    fun enqueue(requests: List<Pair<String, ConversionRequest>>): List<String> {
        if (requests.isEmpty()) return emptyList()
        val newJobs = requests.map { (toolName, req) ->
            ConversionQueueJob(
                toolId = req.toolId,
                toolName = toolName,
                fileName = if (req.additionalSourceNames.isEmpty()) {
                    req.sourceFileName
                } else {
                    "${req.sourceFileName} (+${req.additionalSourceNames.size})"
                },
                sourceFormat = req.sourceFormat,
                targetFormat = req.targetFormat,
                request = req
            )
        }
        synchronized(this) {
            newJobs.forEach { pendingQueue.addLast(it.id) }
            _jobs.update { existing -> (newJobs.reversed() + existing).take(40) }
            ensureProcessorRunningLocked()
        }
        return newJobs.map { it.id }
    }

    fun cancelJob(jobId: String) {
        synchronized(this) {
            if (activeExecutionJobId == jobId) {
                currentItemJob?.cancel()
            } else {
                pendingQueue.remove(jobId)
                updateJob(jobId) {
                    it.copy(
                        state = QueueJobState.CANCELLED,
                        statusText = "Cancelled"
                    )
                }
            }
        }
    }

    fun clearFinished() {
        _jobs.update { list ->
            list.filter { it.state == QueueJobState.QUEUED || it.state == QueueJobState.RUNNING }
        }
    }

    private fun ensureProcessorRunningLocked() {
        if (processorJob?.isActive == true) return
        processorJob = scope.launch {
            while (true) {
                val nextJobId = synchronized(this@ConversionQueueManager) {
                    if (pendingQueue.isEmpty()) {
                        activeExecutionJobId = null
                        currentItemJob = null
                        null
                    } else {
                        pendingQueue.removeFirst().also { activeExecutionJobId = it }
                    }
                } ?: break

                val snapshot = _jobs.value.firstOrNull { it.id == nextJobId } ?: continue
                updateJob(nextJobId) {
                    it.copy(
                        state = QueueJobState.RUNNING,
                        progressFraction = 0.05f,
                        statusText = "Preparing ${snapshot.fileName}..."
                    )
                }

                val itemJob = launch {
                    runSingleJob(nextJobId, snapshot)
                }
                synchronized(this@ConversionQueueManager) {
                    currentItemJob = itemJob
                }
                itemJob.join()
            }
        }
    }

    private suspend fun runSingleJob(jobId: String, snapshot: ConversionQueueJob) {
        try {
            val outcome = engineRegistry.executeConversion(snapshot.request) { progress ->
                when (progress) {
                    is ConversionProgress.Preparing -> updateJob(jobId) {
                        it.copy(state = QueueJobState.RUNNING, statusText = progress.label)
                    }
                    is ConversionProgress.Running -> updateJob(jobId) {
                        it.copy(
                            state = QueueJobState.RUNNING,
                            progressFraction = progress.fraction.coerceIn(0f, 1f),
                            statusText = progress.step
                        )
                    }
                    else -> Unit
                }
            }

            when (outcome) {
                is ConversionResult.Success -> {
                    updateJob(jobId) {
                        it.copy(
                            state = QueueJobState.COMPLETED,
                            progressFraction = 1f,
                            statusText = outcome.detailNote ?: "Completed",
                            result = outcome
                        )
                    }
                    historyRepository.insertRecord(
                        ConversionRecord(
                            sourceFileName = snapshot.fileName,
                            targetFileName = outcome.outputFileName,
                            sourceFormat = snapshot.sourceFormat,
                            targetFormat = snapshot.targetFormat,
                            category = snapshot.request.category,
                            outputUri = outcome.outputUriString,
                            outputSizeBytes = outcome.outputSizeBytes,
                            timestampMillis = System.currentTimeMillis(),
                            status = ConversionStatus.COMPLETED
                        )
                    )
                }
                is ConversionResult.Failure -> {
                    updateJob(jobId) {
                        it.copy(
                            state = QueueJobState.FAILED,
                            statusText = outcome.errorMessage,
                            result = outcome
                        )
                    }
                    historyRepository.insertRecord(
                        ConversionRecord(
                            sourceFileName = snapshot.fileName,
                            targetFileName = "${snapshot.request.sourceFileName.substringBeforeLast('.')}.${snapshot.targetFormat.lowercase()}",
                            sourceFormat = snapshot.sourceFormat,
                            targetFormat = snapshot.targetFormat,
                            category = snapshot.request.category,
                            outputUri = null,
                            outputSizeBytes = 0L,
                            timestampMillis = System.currentTimeMillis(),
                            status = ConversionStatus.FAILED
                        )
                    )
                }
                is ConversionResult.NotImplementedYet -> {
                    updateJob(jobId) {
                        it.copy(
                            state = QueueJobState.FAILED,
                            statusText = outcome.reason,
                            result = outcome
                        )
                    }
                }
            }
        } catch (_: CancellationException) {
            updateJob(jobId) {
                it.copy(
                    state = QueueJobState.CANCELLED,
                    statusText = "Cancelled"
                )
            }
            historyRepository.insertRecord(
                ConversionRecord(
                    sourceFileName = snapshot.fileName,
                    targetFileName = "${snapshot.request.sourceFileName.substringBeforeLast('.')}.${snapshot.targetFormat.lowercase()}",
                    sourceFormat = snapshot.sourceFormat,
                    targetFormat = snapshot.targetFormat,
                    category = snapshot.request.category,
                    outputUri = null,
                    outputSizeBytes = 0L,
                    timestampMillis = System.currentTimeMillis(),
                    status = ConversionStatus.CANCELLED
                )
            )
        }
    }

    private fun updateJob(jobId: String, transform: (ConversionQueueJob) -> ConversionQueueJob) {
        _jobs.update { list ->
            list.map { if (it.id == jobId) transform(it) else it }
        }
    }
}
