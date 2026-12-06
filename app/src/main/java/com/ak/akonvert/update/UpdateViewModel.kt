package com.ak.akonvert.update

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ak.akonvert.domain.repository.SettingsRepository
import com.ak.akonvert.update.model.UpdateCheckResult
import com.ak.akonvert.update.model.UpdateInfo
import com.ak.akonvert.update.model.UpdateUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class UpdateViewModel(
    private val updateChecker: UpdateChecker,
    private val downloadManager: ApkDownloadManager,
    private val securityVerifier: ApkSecurityVerifier,
    private val apkInstaller: ApkInstaller,
    private val settingsRepository: SettingsRepository,
    private val installedVersionProvider: () -> UpdateConfig.InstalledVersion
) : ViewModel() {

    private val _uiState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val uiState: StateFlow<UpdateUiState> = _uiState.asStateFlow()

    private val _showUpdateDialog = MutableStateFlow(false)
    val showUpdateDialog: StateFlow<Boolean> = _showUpdateDialog.asStateFlow()

    private val _latestKnownInfo = MutableStateFlow<UpdateInfo?>(null)
    val latestKnownInfo: StateFlow<UpdateInfo?> = _latestKnownInfo.asStateFlow()

    private var startupCheckAttempted = false
    private var downloadJob: Job? = null

    val installedVersion: UpdateConfig.InstalledVersion
        get() = installedVersionProvider()

    fun checkOnStartup() {
        if (startupCheckAttempted) return
        startupCheckAttempted = true
        performCheck(manual = false)
    }

    fun checkManually() {
        performCheck(manual = true)
    }

    fun openAvailableUpdateDialog() {
        val info = _latestKnownInfo.value ?: return
        val installed = installedVersionProvider()
        if (info.latestVersionCode > installed.versionCode) {
            val isRequired = info.forceUpdate &&
                installed.versionCode < info.minimumSupportedVersionCode
            if (_uiState.value !is UpdateUiState.Downloading &&
                _uiState.value !is UpdateUiState.Verifying
            ) {
                _uiState.value = UpdateUiState.Available(
                    updateInfo = info,
                    installedVersionName = installed.versionName,
                    installedVersionCode = installed.versionCode,
                    isRequired = isRequired
                )
            }
            _showUpdateDialog.value = true
        }
    }

    private fun performCheck(manual: Boolean) {
        if (_uiState.value is UpdateUiState.Checking ||
            _uiState.value is UpdateUiState.Downloading ||
            _uiState.value is UpdateUiState.Verifying
        ) {
            return
        }

        viewModelScope.launch {
            if (manual) {
                _uiState.value = UpdateUiState.Checking
            }
            withContext(Dispatchers.IO) {
                downloadManager.reconcilePendingUpdate(installedVersionProvider().versionCode)
            }
            when (val result = updateChecker.checkForUpdate(manual = manual)) {
                is UpdateCheckResult.UpdateAvailable -> {
                    settingsRepository.setLastUpdateCheckMillis(result.checkedAtMillis)
                    _latestKnownInfo.value = result.updateInfo
                    _uiState.value = UpdateUiState.Available(
                        updateInfo = result.updateInfo,
                        installedVersionName = result.installedVersionName,
                        installedVersionCode = result.installedVersionCode,
                        isRequired = result.isRequired
                    )
                    _showUpdateDialog.value = true
                }
                is UpdateCheckResult.UpToDate -> {
                    settingsRepository.setLastUpdateCheckMillis(result.checkedAtMillis)
                    _latestKnownInfo.value = result.latestKnownInfo
                    if (manual) {
                        _uiState.value = UpdateUiState.UpToDate(
                            installedVersionName = result.installedVersionName,
                            installedVersionCode = result.installedVersionCode,
                            latestKnownInfo = result.latestKnownInfo
                        )
                    } else if (_uiState.value is UpdateUiState.Checking) {
                        _uiState.value = UpdateUiState.Idle
                    }
                }
                is UpdateCheckResult.Error -> {
                    settingsRepository.setLastUpdateCheckMillis(result.checkedAtMillis)
                    if (manual) {
                        _uiState.value = UpdateUiState.Error(result.message)
                    }
                }
            }
        }
    }

    fun startUpdateDownload() {
        val current = _uiState.value
        val (info, isRequired) = when (current) {
            is UpdateUiState.Available -> current.updateInfo to current.isRequired
            is UpdateUiState.Error -> (current.updateInfo ?: return) to current.isRequired
            else -> return
        }
        val installed = installedVersionProvider()

        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            _uiState.value = UpdateUiState.Downloading(
                updateInfo = info,
                installedVersionName = installed.versionName,
                installedVersionCode = installed.versionCode,
                isRequired = isRequired,
                progressFraction = null,
                downloadedBytes = 0L,
                totalBytes = info.assetSizeBytes
            )

            when (
                val downloadResult = downloadManager.downloadApk(
                    downloadUrl = info.apkDownloadUrl,
                    expectedAssetSizeBytes = info.assetSizeBytes,
                    expectedVersionCode = info.latestVersionCode
                ) { downloaded, total ->
                    val fraction = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else null
                    _uiState.value = UpdateUiState.Downloading(
                        updateInfo = info,
                        installedVersionName = installed.versionName,
                        installedVersionCode = installed.versionCode,
                        isRequired = isRequired,
                        progressFraction = fraction,
                        downloadedBytes = downloaded,
                        totalBytes = total
                    )
                }
            ) {
                is ApkDownloadResult.Failure -> {
                    _uiState.value = UpdateUiState.Error(
                        message = downloadResult.errorMessage,
                        updateInfo = info,
                        isRequired = isRequired
                    )
                }
                is ApkDownloadResult.Success -> {
                    verifyAndProceedToInstall(
                        apkFile = downloadResult.apkFile,
                        info = info,
                        isRequired = isRequired
                    )
                }
            }
        }
    }

    private suspend fun verifyAndProceedToInstall(
        apkFile: File,
        info: UpdateInfo,
        isRequired: Boolean
    ) {
        _uiState.value = UpdateUiState.Verifying(info, isRequired)
        val verifyResult = withContext(Dispatchers.IO) {
            securityVerifier.verifyDownloadedApk(
                apkFile = apkFile,
                expectedVersionCode = info.latestVersionCode,
                expectedAssetSha256 = info.assetSha256Digest
            )
        }
        when (verifyResult) {
            is ApkVerificationResult.Rejected -> {
                downloadManager.clearPendingUpdate()
                _uiState.value = UpdateUiState.Error(
                    message = verifyResult.reason,
                    updateInfo = info,
                    isRequired = isRequired
                )
            }
            is ApkVerificationResult.Verified -> {
                if (apkInstaller.canRequestPackageInstalls()) {
                    _uiState.value = UpdateUiState.ReadyToInstall(info, apkFile, isRequired)
                    launchInstaller(apkFile, info, isRequired)
                } else {
                    _uiState.value = UpdateUiState.AwaitingInstallPermission(info, apkFile, isRequired)
                }
            }
        }
    }

    fun buildManageUnknownSourcesIntent(): Intent =
        apkInstaller.buildManageUnknownSourcesIntent()

    fun onInstallPermissionReturned() {
        val state = _uiState.value
        if (state is UpdateUiState.AwaitingInstallPermission) {
            if (apkInstaller.canRequestPackageInstalls()) {
                _uiState.value = UpdateUiState.ReadyToInstall(state.updateInfo, state.apkFile, state.isRequired)
                launchInstaller(state.apkFile, state.updateInfo, state.isRequired)
            } else {
                _uiState.value = UpdateUiState.Error(
                    message = "Install permission is required to hand off the update to Android's installer.",
                    updateInfo = state.updateInfo,
                    isRequired = state.isRequired
                )
            }
        }
    }

    fun retryInstall() {
        val state = _uiState.value
        if (state is UpdateUiState.ReadyToInstall) {
            launchInstaller(state.apkFile, state.updateInfo, state.isRequired)
        }
    }

    private fun launchInstaller(apkFile: File, info: UpdateInfo, isRequired: Boolean) {
        apkInstaller.launchSystemInstaller(apkFile).onFailure { error ->
            _uiState.value = UpdateUiState.Error(
                message = error.message ?: "Failed to launch Android package installer.",
                updateInfo = info,
                isRequired = isRequired
            )
        }
    }

    fun cancelDownloadOrDismiss() {
        val state = _uiState.value
        val isRequired = when (state) {
            is UpdateUiState.Available -> state.isRequired
            is UpdateUiState.Downloading -> state.isRequired
            is UpdateUiState.Verifying -> state.isRequired
            is UpdateUiState.AwaitingInstallPermission -> state.isRequired
            is UpdateUiState.ReadyToInstall -> state.isRequired
            is UpdateUiState.Error -> state.isRequired
            else -> false
        }

        if (state is UpdateUiState.Downloading) {
            downloadJob?.cancel()
            downloadManager.clearCachedApks()
            val installed = installedVersionProvider()
            _uiState.value = UpdateUiState.Available(
                updateInfo = state.updateInfo,
                installedVersionName = installed.versionName,
                installedVersionCode = installed.versionCode,
                isRequired = state.isRequired
            )
            return
        }

        if (isRequired) return

        if (state is UpdateUiState.Error) {
            downloadManager.clearPendingUpdate()
        }

        val versionToSuppress = when (state) {
            is UpdateUiState.Available -> state.updateInfo.latestVersionCode
            is UpdateUiState.Error -> state.updateInfo?.latestVersionCode
            else -> null
        }
        if (versionToSuppress != null) {
            updateChecker.markDismissedForSession(versionToSuppress)
        }
        _showUpdateDialog.value = false
    }

    class Factory(
        private val updateChecker: UpdateChecker,
        private val downloadManager: ApkDownloadManager,
        private val securityVerifier: ApkSecurityVerifier,
        private val apkInstaller: ApkInstaller,
        private val settingsRepository: SettingsRepository,
        private val installedVersionProvider: () -> UpdateConfig.InstalledVersion
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return UpdateViewModel(
                updateChecker = updateChecker,
                downloadManager = downloadManager,
                securityVerifier = securityVerifier,
                apkInstaller = apkInstaller,
                settingsRepository = settingsRepository,
                installedVersionProvider = installedVersionProvider
            ) as T
        }
    }
}
