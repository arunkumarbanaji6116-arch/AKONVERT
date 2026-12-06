package com.ak.akonvert.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Locale

sealed interface ApkVerificationResult {
    data object Verified : ApkVerificationResult
    data class Rejected(val reason: String) : ApkVerificationResult
}

/**
 * Verifies a downloaded APK before installation:
 * 1. Valid Android package archive.
 * 2. Exact application ID match (com.ak.akonvert).
 * 3. Exact versionCode match with release metadata.
 * 4. Signing certificate SHA-256 match against the permanent AKONVERT release certificate.
 * 5. Optional file SHA-256 digest match when provided by GitHub Releases API.
 */
class ApkSecurityVerifier(
    private val context: Context,
    private val expectedPackageId: String = UpdateConfig.EXPECTED_PACKAGE_ID,
    private val expectedCertSha256: String = UpdateConfig.PERMANENT_CERT_SHA256
) {

    fun verifyDownloadedApk(
        apkFile: File,
        expectedVersionCode: Long,
        expectedAssetSha256: String? = null
    ): ApkVerificationResult {
        if (!apkFile.exists() || apkFile.length() <= 0L) {
            return ApkVerificationResult.Rejected("Downloaded APK file is missing or empty.")
        }

        if (!expectedAssetSha256.isNullOrBlank()) {
            val actualFileHash = computeFileSha256Hex(apkFile)
            val normalizedExpected = expectedAssetSha256.trim().lowercase(Locale.US)
            if (actualFileHash != normalizedExpected) {
                apkFile.delete()
                return ApkVerificationResult.Rejected(
                    "Downloaded APK digest mismatch against GitHub release asset."
                )
            }
        }

        val pm = context.packageManager
        val archiveInfo = readArchiveInfo(pm, apkFile.absolutePath)
        if (archiveInfo == null) {
            apkFile.delete()
            return ApkVerificationResult.Rejected("Downloaded file is not a valid Android APK package.")
        }

        if (archiveInfo.packageName != expectedPackageId) {
            apkFile.delete()
            return ApkVerificationResult.Rejected(
                "Package ID mismatch: expected $expectedPackageId, found ${archiveInfo.packageName}."
            )
        }

        val archiveVersionCode = PackageInfoCompat.getLongVersionCode(archiveInfo)
        if (archiveVersionCode != expectedVersionCode) {
            apkFile.delete()
            return ApkVerificationResult.Rejected(
                "APK versionCode ($archiveVersionCode) does not match release metadata ($expectedVersionCode)."
            )
        }

        val normalizedCert = expectedCertSha256.trim().lowercase(Locale.US)
        val archiveDigests = extractSignerDigests(archiveInfo)
        if (archiveDigests.isEmpty() || normalizedCert !in archiveDigests) {
            apkFile.delete()
            return ApkVerificationResult.Rejected(
                "APK signing certificate SHA-256 does not match the permanent AKONVERT release key."
            )
        }

        return ApkVerificationResult.Verified
    }

    private fun readArchiveInfo(pm: PackageManager, apkPath: String): PackageInfo? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(
                apkPath,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNATURES)
        }
    }

    private fun extractSignerDigests(packageInfo: PackageInfo): Set<String> {
        val signatures: Array<Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = packageInfo.signingInfo ?: return emptySet()
            if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
        } else {
            @Suppress("DEPRECATION")
            packageInfo.signatures ?: emptyArray()
        }
        return signatures.map { sha256Hex(it.toByteArray()) }.toSet()
    }

    private fun computeFileSha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(16 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
