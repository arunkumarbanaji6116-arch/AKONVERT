package com.ak.akonvert.update

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import com.ak.akonvert.BuildConfig

/**
 * Single centralized configuration for AKONVERT's GitHub Releases update system.
 */
object UpdateConfig {
    const val GITHUB_OWNER: String = "arunkumarbanaji6116-arch"
    const val GITHUB_REPO: String = "AKONVERT"
    const val LATEST_RELEASE_API_URL: String =
        "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
    const val PREFERRED_ASSET_PREFIX: String = "AKONVERT"
    const val EXPECTED_ASSET_NAME: String = "app-release.apk"
    const val EXPECTED_PACKAGE_ID: String = "com.ak.akonvert"
    const val EXPECTED_RELEASE_DOWNLOAD_PREFIX: String =
        "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases/download/"
    const val PERMANENT_CERT_SHA256: String =
        "0d1f8ff3757954f59edce9d77cd840cda0fb02e98e04a89b61e27a2b7519f706"

    val TRUSTED_API_HOSTS: Set<String> = setOf("api.github.com")

    val TRUSTED_DOWNLOAD_HOSTS: Set<String> = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com"
    )

    data class InstalledVersion(
        val versionName: String,
        val versionCode: Long
    )

    fun getInstalledVersion(context: Context): InstalledVersion {
        val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
        return InstalledVersion(
            versionName = packageInfo.versionName ?: BuildConfig.VERSION_NAME,
            versionCode = PackageInfoCompat.getLongVersionCode(packageInfo)
        )
    }
}
