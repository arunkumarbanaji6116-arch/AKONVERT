package com.ak.akonvert.update

import com.ak.akonvert.update.model.UpdateCheckResult

/**
 * Coordinates version comparison, required-update enforcement,
 * and single-session popup dismissal rules.
 */
class UpdateChecker(
    private val updateRepository: UpdateRepository,
    private val installedVersionProvider: () -> UpdateConfig.InstalledVersion,
    private val clockMillis: () -> Long = { System.currentTimeMillis() }
) {
    private var dismissedVersionCodeInSession: Long? = null

    suspend fun checkForUpdate(manual: Boolean): UpdateCheckResult {
        val checkedAt = clockMillis()
        val installed = installedVersionProvider()
        val releaseResult = updateRepository.fetchLatestRelease()

        return releaseResult.fold(
            onSuccess = { remote ->
                if (remote.latestVersionCode > installed.versionCode) {
                    val isRequired = remote.forceUpdate &&
                        installed.versionCode < remote.minimumSupportedVersionCode

                    if (!manual && !isRequired && dismissedVersionCodeInSession == remote.latestVersionCode) {
                        UpdateCheckResult.UpToDate(
                            installedVersionName = installed.versionName,
                            installedVersionCode = installed.versionCode,
                            latestKnownInfo = remote,
                            checkedAtMillis = checkedAt
                        )
                    } else {
                        UpdateCheckResult.UpdateAvailable(
                            updateInfo = remote,
                            installedVersionName = installed.versionName,
                            installedVersionCode = installed.versionCode,
                            isRequired = isRequired,
                            checkedAtMillis = checkedAt
                        )
                    }
                } else {
                    UpdateCheckResult.UpToDate(
                        installedVersionName = installed.versionName,
                        installedVersionCode = installed.versionCode,
                        latestKnownInfo = remote,
                        checkedAtMillis = checkedAt
                    )
                }
            },
            onFailure = { error ->
                UpdateCheckResult.Error(
                    message = error.message ?: "Unable to check for updates. Check your internet connection.",
                    checkedAtMillis = checkedAt
                )
            }
        )
    }

    fun markDismissedForSession(versionCode: Long) {
        dismissedVersionCodeInSession = versionCode
    }
}
