package com.ak.akonvert.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ak.akonvert.domain.model.AppSettings
import com.ak.akonvert.domain.model.ThemeMode
import com.ak.akonvert.domain.repository.SettingsRepository
import com.ak.akonvert.filemanager.LocalFileManager
import com.ak.akonvert.utils.FormatUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val cacheSizeBytes: Long = 0L,
    val workspaceSizeBytes: Long = 0L,
    val outputDirectoryPath: String = "",
    val cacheClearMessage: String? = null
)

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val localFileManager: LocalFileManager
) : ViewModel() {

    private val cacheBytesFlow = MutableStateFlow(0L)
    private val workspaceBytesFlow = MutableStateFlow(0L)
    private val outputPathFlow = MutableStateFlow("")
    private val cacheMessageFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsRepository.observeSettings(),
        cacheBytesFlow,
        workspaceBytesFlow,
        outputPathFlow,
        cacheMessageFlow
    ) { settings, cacheBytes, workspaceBytes, outputPath, cacheMessage ->
        SettingsUiState(
            settings = settings,
            cacheSizeBytes = cacheBytes,
            workspaceSizeBytes = workspaceBytes,
            outputDirectoryPath = outputPath,
            cacheClearMessage = cacheMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState()
    )

    init {
        refreshStorageMetrics()
    }

    fun refreshStorageMetrics() {
        viewModelScope.launch {
            outputPathFlow.value = localFileManager.resolveOutputDirectoryPath()
            cacheBytesFlow.value = localFileManager.calculateCacheSizeBytes()
            workspaceBytesFlow.value = localFileManager.calculateWorkspaceSizeBytes()
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            settingsRepository.setThemeMode(mode)
        }
    }

    fun setPlaySplashAnimation(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setPlaySplashAnimation(enabled)
        }
    }

    fun setAmoledPureBlack(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAmoledPureBlack(enabled)
        }
    }

    fun setKeepOriginalFiles(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setKeepOriginalFiles(enabled)
        }
    }

    fun setShowEngineStatusBadges(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setShowEngineStatusBadges(enabled)
        }
    }

    fun clearAppCache() {
        viewModelScope.launch {
            val result = localFileManager.clearAppCacheSafe()
            cacheBytesFlow.value = result.remainingBytes
            cacheMessageFlow.value = when {
                !result.isFullySuccessful -> {
                    "Cleared ${result.deletedCount} inactive item(s); ${result.failedCount} file(s) failed to delete."
                }
                result.deletedCount == 0 && result.skippedProtectedCount > 0 -> {
                    "No inactive cache cleared (${result.skippedProtectedCount} active file(s) protected)."
                }
                result.deletedCount == 0 -> {
                    "No inactive temporary files to clean."
                }
                result.skippedProtectedCount > 0 -> {
                    "Cleared ${FormatUtils.formatBytes(result.bytesFreed)} (${result.skippedProtectedCount} active file(s) protected)."
                }
                else -> {
                    "Cleared ${FormatUtils.formatBytes(result.bytesFreed)} of inactive cache."
                }
            }
        }
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val localFileManager: LocalFileManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(settingsRepository, localFileManager) as T
        }
    }
}
