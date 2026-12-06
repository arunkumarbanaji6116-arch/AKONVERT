package com.ak.akonvert.update.model

import java.io.File

/**
 * Raw subset of GitHub's latest release API payload used for validation.
 */
data class GitHubReleasePayload(
    val tagName: String,
    val name: String,
    val body: String,
    val htmlUrl: String,
    val isDraft: Boolean,
    val isPrerelease: Boolean,
    val assets: List<GitHubReleaseAsset>
)

data class GitHubReleaseAsset(
    val name: String,
    val browserDownloadUrl: String,
    val sizeBytes: Long,
    val sha256Digest: String?
)

/**
 * Validated release metadata extracted from a published GitHub release.
 */
data class UpdateInfo(
    val tagName: String,
    val releaseTitle: String,
    val latestVersion: String,
    val latestVersionCode: Long,
    val apkDownloadUrl: String,
    val assetSizeBytes: Long,
    val assetSha256Digest: String?,
    val htmlUrl: String,
    val releaseNotes: String,
    val minimumSupportedVersionCode: Long,
    val forceUpdate: Boolean
)

sealed interface UpdateCheckResult {
    data class UpdateAvailable(
        val updateInfo: UpdateInfo,
        val installedVersionName: String,
        val installedVersionCode: Long,
        val isRequired: Boolean,
        val checkedAtMillis: Long
    ) : UpdateCheckResult

    data class UpToDate(
        val installedVersionName: String,
        val installedVersionCode: Long,
        val latestKnownInfo: UpdateInfo,
        val checkedAtMillis: Long
    ) : UpdateCheckResult

    data class Error(
        val message: String,
        val checkedAtMillis: Long
    ) : UpdateCheckResult
}

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState

    data class Available(
        val updateInfo: UpdateInfo,
        val installedVersionName: String,
        val installedVersionCode: Long,
        val isRequired: Boolean
    ) : UpdateUiState

    data class Downloading(
        val updateInfo: UpdateInfo,
        val installedVersionName: String,
        val installedVersionCode: Long,
        val isRequired: Boolean,
        val progressFraction: Float?,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : UpdateUiState

    data class Verifying(
        val updateInfo: UpdateInfo,
        val isRequired: Boolean
    ) : UpdateUiState

    data class AwaitingInstallPermission(
        val updateInfo: UpdateInfo,
        val apkFile: File,
        val isRequired: Boolean
    ) : UpdateUiState

    data class ReadyToInstall(
        val updateInfo: UpdateInfo,
        val apkFile: File,
        val isRequired: Boolean
    ) : UpdateUiState

    data class UpToDate(
        val installedVersionName: String,
        val installedVersionCode: Long,
        val latestKnownInfo: UpdateInfo
    ) : UpdateUiState

    data class Error(
        val message: String,
        val updateInfo: UpdateInfo? = null,
        val isRequired: Boolean = false
    ) : UpdateUiState
}
