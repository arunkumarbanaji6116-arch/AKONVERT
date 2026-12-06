package com.ak.akonvert.ui.screens.tools

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ak.akonvert.IncomingShareRequest
import com.ak.akonvert.domain.model.ConversionTool
import com.ak.akonvert.domain.model.LocalFileItem
import com.ak.akonvert.domain.model.ToolCategory
import com.ak.akonvert.domain.repository.ToolCatalogRepository
import com.ak.akonvert.domain.usecase.MatchToolsForSharedFilesUseCase
import com.ak.akonvert.engine.ConversionProgress
import com.ak.akonvert.engine.ConversionQueueJob
import com.ak.akonvert.engine.ConversionQueueManager
import com.ak.akonvert.engine.ConversionRequest
import com.ak.akonvert.engine.ConversionResult
import com.ak.akonvert.engine.EngineCapabilityReport
import com.ak.akonvert.engine.EngineRegistry
import com.ak.akonvert.engine.PdfConversionEngine
import com.ak.akonvert.engine.PdfPageTransform
import com.ak.akonvert.engine.QueueJobState
import com.ak.akonvert.filemanager.LocalFileManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class OrganizerPageItem(
    val sourcePageIndex: Int,
    val originalPageNumber: Int,
    val rotationDegrees: Int = 0,
    val thumbnail: Bitmap? = null
)

data class SharedConversionPrompt(
    val files: List<LocalFileItem>,
    val recommendedTools: List<ConversionTool>
)

data class ToolsUiState(
    val selectedCategory: ToolCategory? = null,
    val tools: List<ConversionTool> = emptyList(),
    val selectedTool: ConversionTool? = null,
    val selectedTargetFormat: String = "",
    val inspectedFiles: List<LocalFileItem> = emptyList(),
    val quality: Int = 92,
    val maxDimensionPx: Int? = 1600,
    val pageRangeSpec: String = "",
    val organizerPages: List<OrganizerPageItem> = emptyList(),
    val activeJobIds: Set<String> = emptySet(),
    val capabilityReport: EngineCapabilityReport? = null,
    val progress: ConversionProgress = ConversionProgress.Idle,
    val isConverting: Boolean = false,
    val lastConversionResult: ConversionResult? = null,
    val exportMessage: String? = null
) {
    val primaryFile: LocalFileItem? get() = inspectedFiles.firstOrNull()
}

class ToolsViewModel(
    private val toolCatalogRepository: ToolCatalogRepository,
    private val matchToolsForSharedFilesUseCase: MatchToolsForSharedFilesUseCase,
    private val localFileManager: LocalFileManager,
    private val engineRegistry: EngineRegistry,
    private val pdfConversionEngine: PdfConversionEngine,
    private val queueManager: ConversionQueueManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ToolsUiState(tools = toolCatalogRepository.getAllTools())
    )
    val uiState: StateFlow<ToolsUiState> = _uiState.asStateFlow()

    private val _sharedPrompt = MutableStateFlow<SharedConversionPrompt?>(null)
    val sharedPrompt: StateFlow<SharedConversionPrompt?> = _sharedPrompt.asStateFlow()

    private var preloadedShareToolId: String? = null

    val queueJobs: StateFlow<List<ConversionQueueJob>> = queueManager.jobs

    init {
        viewModelScope.launch {
            queueManager.jobs.collect { jobs ->
                val trackedIds = _uiState.value.activeJobIds
                if (trackedIds.isEmpty()) return@collect
                val tracked = jobs.filter { it.id in trackedIds }
                if (tracked.isEmpty()) return@collect

                val stillRunning = tracked.any {
                    it.state == QueueJobState.QUEUED || it.state == QueueJobState.RUNNING
                }
                val runningJob = tracked.firstOrNull { it.state == QueueJobState.RUNNING }
                val completedJobs = tracked.filter { it.state == QueueJobState.COMPLETED }
                val failedJob = tracked.firstOrNull { it.state == QueueJobState.FAILED }

                val progress = when {
                    runningJob != null -> ConversionProgress.Running(
                        fraction = runningJob.progressFraction,
                        step = if (tracked.size > 1) {
                            "${runningJob.fileName} (${completedJobs.size + 1}/${tracked.size}): ${runningJob.statusText}"
                        } else {
                            runningJob.statusText
                        }
                    )
                    stillRunning -> ConversionProgress.Preparing("Waiting in conversion queue...")
                    else -> ConversionProgress.Idle
                }

                val summaryResult = if (!stillRunning) {
                    val lastSuccess = tracked.firstOrNull { it.result is ConversionResult.Success }?.result
                        as? ConversionResult.Success
                    if (tracked.size > 1 && completedJobs.isNotEmpty()) {
                        lastSuccess?.copy(
                            detailNote = "Batch complete: ${completedJobs.size}/${tracked.size} file(s) succeeded"
                        )
                    } else {
                        lastSuccess ?: failedJob?.result
                    }
                } else {
                    _uiState.value.lastConversionResult
                }

                _uiState.update {
                    it.copy(
                        isConverting = stillRunning,
                        progress = progress,
                        lastConversionResult = summaryResult
                    )
                }
            }
        }
    }

    fun selectCategory(category: ToolCategory?) {
        val filtered = if (category == null) {
            toolCatalogRepository.getAllTools()
        } else {
            toolCatalogRepository.getToolsByCategory(category)
        }
        _uiState.update { it.copy(selectedCategory = category, tools = filtered) }
    }

    fun openTool(toolId: String) {
        if (preloadedShareToolId == toolId && _uiState.value.inspectedFiles.isNotEmpty()) {
            preloadedShareToolId = null
            return
        }
        preloadedShareToolId = null
        localFileManager.clearActiveSharedImports()
        val tool = toolCatalogRepository.getToolById(toolId) ?: return
        val defaultTarget = tool.outputFormats.firstOrNull().orEmpty()
        val capability = engineRegistry.inspectCategory(
            category = tool.category,
            inputFormat = tool.inputFormats.firstOrNull().orEmpty(),
            targetFormat = defaultTarget
        )
        recycleOrganizerThumbnails()
        _uiState.update {
            it.copy(
                selectedTool = tool,
                selectedTargetFormat = defaultTarget,
                inspectedFiles = emptyList(),
                quality = if (tool.id == "pdf_compress") 72 else 92,
                maxDimensionPx = if (tool.id == "image_resize") 1600 else null,
                pageRangeSpec = "",
                organizerPages = emptyList(),
                activeJobIds = emptySet(),
                capabilityReport = capability,
                progress = ConversionProgress.Idle,
                isConverting = false,
                lastConversionResult = null,
                exportMessage = null
            )
        }
    }

    fun handleIncomingShare(request: IncomingShareRequest) {
        viewModelScope.launch {
            val staged = withContext(Dispatchers.IO) {
                localFileManager.stageSharedInputs(
                    uris = request.uris,
                    sharedTextFallback = request.sharedText
                )
            }
            if (staged.isEmpty()) return@launch
            val recommended = matchToolsForSharedFilesUseCase(staged)
            if (recommended.isEmpty()) return@launch
            localFileManager.setActiveSharedImports(staged.map { it.id })
            _sharedPrompt.value = SharedConversionPrompt(
                files = staged,
                recommendedTools = recommended
            )
        }
    }

    fun selectToolForSharedFiles(toolId: String): Boolean {
        val stagedFiles = _sharedPrompt.value?.files ?: return false
        val tool = toolCatalogRepository.getToolById(toolId) ?: return false
        _sharedPrompt.value = null
        preloadedShareToolId = toolId
        val defaultTarget = tool.outputFormats.firstOrNull().orEmpty()
        recycleOrganizerThumbnails()
        _uiState.update {
            it.copy(
                selectedTool = tool,
                selectedTargetFormat = defaultTarget,
                inspectedFiles = stagedFiles,
                quality = if (tool.id == "pdf_compress") 72 else 92,
                maxDimensionPx = if (tool.id == "image_resize") 1600 else null,
                pageRangeSpec = "",
                organizerPages = emptyList(),
                activeJobIds = emptySet(),
                isConverting = false,
                progress = ConversionProgress.Idle,
                lastConversionResult = null,
                exportMessage = null
            )
        }
        viewModelScope.launch {
            prepareToolWithFiles(tool, stagedFiles, defaultTarget)
        }
        return true
    }

    fun dismissSharedPrompt() {
        _sharedPrompt.value = null
        preloadedShareToolId = null
        localFileManager.clearActiveSharedImports()
    }

    fun selectTargetFormat(format: String) {
        val tool = _uiState.value.selectedTool ?: return
        val inputFmt = _uiState.value.primaryFile?.extension
            ?: tool.inputFormats.firstOrNull().orEmpty()
        _uiState.update {
            it.copy(
                selectedTargetFormat = format,
                capabilityReport = engineRegistry.inspectCategory(tool.category, inputFmt, format),
                lastConversionResult = null,
                exportMessage = null
            )
        }
    }

    fun setQuality(quality: Int) {
        _uiState.update { it.copy(quality = quality.coerceIn(30, 100)) }
    }

    fun setMaxDimension(maxPx: Int?) {
        _uiState.update { it.copy(maxDimensionPx = maxPx) }
    }

    fun setPageRangeSpec(spec: String) {
        _uiState.update { it.copy(pageRangeSpec = spec) }
    }

    fun rotateOrganizerPage(index: Int) {
        _uiState.update { state ->
            val updated = state.organizerPages.mapIndexed { idx, item ->
                if (idx == index) item.copy(rotationDegrees = (item.rotationDegrees + 90) % 360) else item
            }
            state.copy(organizerPages = updated)
        }
    }

    fun moveOrganizerPage(index: Int, delta: Int) {
        _uiState.update { state ->
            val list = state.organizerPages.toMutableList()
            val targetIdx = index + delta
            if (index !in list.indices || targetIdx !in list.indices) return@update state
            val moved = list.removeAt(index)
            list.add(targetIdx, moved)
            state.copy(organizerPages = list)
        }
    }

    fun removeOrganizerPage(index: Int) {
        _uiState.update { state ->
            if (state.organizerPages.size <= 1 || index !in state.organizerPages.indices) return@update state
            val list = state.organizerPages.toMutableList()
            val removed = list.removeAt(index)
            removed.thumbnail?.recycle()
            state.copy(organizerPages = list)
        }
    }

    fun inspectPickedFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val inspected = uris.mapNotNull { localFileManager.inspectUri(it) }
            val tool = _uiState.value.selectedTool
            val target = _uiState.value.selectedTargetFormat
            prepareToolWithFiles(tool, inspected, target)
        }
    }

    private suspend fun prepareToolWithFiles(
        tool: ConversionTool?,
        inspected: List<LocalFileItem>,
        target: String
    ) {
        val firstExt = inspected.firstOrNull()?.extension.orEmpty()
        val report = if (tool != null && firstExt.isNotEmpty()) {
            engineRegistry.inspectCategory(tool.category, firstExt, target)
        } else {
            _uiState.value.capabilityReport
        }

        recycleOrganizerThumbnails()
        _uiState.update {
            it.copy(
                inspectedFiles = inspected,
                organizerPages = emptyList(),
                capabilityReport = report,
                progress = ConversionProgress.Idle,
                lastConversionResult = null,
                exportMessage = null
            )
        }

        if (tool?.id == "pdf_organize" && inspected.isNotEmpty()) {
            val pdfUri = Uri.parse(inspected.first().uriString)
            val metaPages = pdfConversionEngine.inspectPdfPages(pdfUri)
            val initialList = metaPages.map {
                OrganizerPageItem(sourcePageIndex = it.pageIndex, originalPageNumber = it.pageNumber)
            }
            _uiState.update { it.copy(organizerPages = initialList) }

            metaPages.take(24).forEach { meta ->
                val bmp = pdfConversionEngine.renderPreviewBitmap(pdfUri, meta.pageIndex, maxDim = 260)
                if (bmp != null) {
                    _uiState.update { state ->
                        val updated = state.organizerPages.map { page ->
                            if (page.sourcePageIndex == meta.pageIndex) page.copy(thumbnail = bmp) else page
                        }
                        state.copy(organizerPages = updated)
                    }
                }
            }
        }
    }

    fun runConversion() {
        val state = _uiState.value
        val tool = state.selectedTool ?: return
        val files = state.inspectedFiles
        if (files.isEmpty() || state.isConverting) return

        val combinesInputs = tool.id in COMBINING_TOOLS
        val jobsToEnqueue: List<Pair<String, ConversionRequest>> = if (combinesInputs) {
            val primary = files.first()
            val extra = files.drop(1)
            listOf(
                tool.name to ConversionRequest(
                    toolId = tool.id,
                    category = tool.category,
                    sourceUriString = primary.uriString,
                    sourceFileName = primary.name,
                    sourceFormat = primary.extension,
                    targetFormat = state.selectedTargetFormat,
                    additionalSourceUris = extra.map { it.uriString },
                    additionalSourceNames = extra.map { it.name },
                    quality = state.quality,
                    maxDimensionPx = if (tool.id == "image_resize") state.maxDimensionPx else null,
                    pageRangeSpec = state.pageRangeSpec,
                    pageTransforms = if (tool.id == "pdf_organize") {
                        state.organizerPages.map {
                            PdfPageTransform(
                                sourcePageIndex = it.sourcePageIndex,
                                rotationDegrees = it.rotationDegrees
                            )
                        }
                    } else emptyList()
                )
            )
        } else {
            // Batch execution: enqueue one clean job per selected file
            files.map { file ->
                tool.name to ConversionRequest(
                    toolId = tool.id,
                    category = tool.category,
                    sourceUriString = file.uriString,
                    sourceFileName = file.name,
                    sourceFormat = file.extension,
                    targetFormat = state.selectedTargetFormat,
                    quality = state.quality,
                    maxDimensionPx = if (tool.id == "image_resize") state.maxDimensionPx else null,
                    pageRangeSpec = state.pageRangeSpec,
                    pageTransforms = if (tool.id == "pdf_organize") {
                        state.organizerPages.map {
                            PdfPageTransform(
                                sourcePageIndex = it.sourcePageIndex,
                                rotationDegrees = it.rotationDegrees
                            )
                        }
                    } else emptyList()
                )
            }
        }

        val jobIds = queueManager.enqueue(jobsToEnqueue).toSet()
        _uiState.update {
            it.copy(
                activeJobIds = jobIds,
                isConverting = true,
                progress = ConversionProgress.Preparing("Queued ${jobsToEnqueue.size} job(s)..."),
                lastConversionResult = null,
                exportMessage = null
            )
        }
    }

    fun cancelActiveJobs() {
        _uiState.value.activeJobIds.forEach { jobId ->
            queueManager.cancelJob(jobId)
        }
    }

    fun cancelQueueJob(jobId: String) {
        queueManager.cancelJob(jobId)
    }

    fun exportResultToUri(destinationUri: Uri) {
        val result = _uiState.value.lastConversionResult as? ConversionResult.Success ?: return
        viewModelScope.launch {
            val ok = localFileManager.exportUriToDestination(
                sourceUri = Uri.parse(result.outputUriString),
                destinationUri = destinationUri
            )
            _uiState.update {
                it.copy(
                    exportMessage = if (ok) {
                        "Saved ${result.outputFileName} to chosen location."
                    } else {
                        "Could not save file to chosen location."
                    }
                )
            }
        }
    }

    fun buildShareIntent(result: ConversionResult.Success): Intent =
        localFileManager.createShareIntentForUri(result.outputUriString, result.mimeType)

    private fun recycleOrganizerThumbnails() {
        _uiState.value.organizerPages.forEach { it.thumbnail?.recycle() }
    }

    override fun onCleared() {
        super.onCleared()
        recycleOrganizerThumbnails()
    }

    companion object {
        val COMBINING_TOOLS = setOf("pdf_from_images", "pdf_merge", "archive_create")
    }

    class Factory(
        private val toolCatalogRepository: ToolCatalogRepository,
        private val matchToolsForSharedFilesUseCase: MatchToolsForSharedFilesUseCase,
        private val localFileManager: LocalFileManager,
        private val engineRegistry: EngineRegistry,
        private val pdfConversionEngine: PdfConversionEngine,
        private val conversionQueueManager: ConversionQueueManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ToolsViewModel(
                toolCatalogRepository = toolCatalogRepository,
                matchToolsForSharedFilesUseCase = matchToolsForSharedFilesUseCase,
                localFileManager = localFileManager,
                engineRegistry = engineRegistry,
                pdfConversionEngine = pdfConversionEngine,
                queueManager = conversionQueueManager
            ) as T
        }
    }
}
