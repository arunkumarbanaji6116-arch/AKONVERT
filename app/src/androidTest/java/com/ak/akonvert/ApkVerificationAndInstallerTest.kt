package com.ak.akonvert

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ak.akonvert.update.ApkDownloadManager
import com.ak.akonvert.update.ApkDownloadResult
import com.ak.akonvert.update.ApkInstaller
import com.ak.akonvert.update.ApkSecurityVerifier
import com.ak.akonvert.update.ApkVerificationResult
import com.ak.akonvert.update.UpdateConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest

@RunWith(AndroidJUnit4::class)
class ApkVerificationAndInstallerTest {

    private fun installedDebugCertSha256(): String {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val pm = context.packageManager
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
        }
        val sig = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.signingInfo!!.apkContentsSigners.first()
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.signatures!!.first()
        }
        return MessageDigest.getInstance("SHA-256")
            .digest(sig.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    @Test
    fun scenario6_permanentReleaseCertVerifierRejectsDebugSignedApk() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val installedApk = File(context.applicationInfo.sourceDir)
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val stagedApk = File(updatesDir, "debug-rejected.apk")
        installedApk.copyTo(stagedApk, overwrite = true)

        val productionVerifier = ApkSecurityVerifier(context)
        val installedVersion = UpdateConfig.getInstalledVersion(context)
        val result = productionVerifier.verifyDownloadedApk(stagedApk, installedVersion.versionCode)

        assertTrue(result is ApkVerificationResult.Rejected)
        assertFalse(stagedApk.exists())
    }

    @Test
    fun scenario7_verifierRejectsWrongPackageIdAndDigestMismatch() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val installedApk = File(context.applicationInfo.sourceDir)
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val stagedApk = File(updatesDir, "wrong-pkg.apk")
        installedApk.copyTo(stagedApk, overwrite = true)

        val debugCert = installedDebugCertSha256()
        val wrongPackageVerifier = ApkSecurityVerifier(
            context = context,
            expectedPackageId = "com.example.otherapp",
            expectedCertSha256 = debugCert
        )
        val installedVersion = UpdateConfig.getInstalledVersion(context)
        val pkgResult = wrongPackageVerifier.verifyDownloadedApk(stagedApk, installedVersion.versionCode)
        assertTrue(pkgResult is ApkVerificationResult.Rejected)
        assertFalse(stagedApk.exists())

        // Also reject wrong file SHA-256 digest
        installedApk.copyTo(stagedApk, overwrite = true)
        val matchingVerifier = ApkSecurityVerifier(context, UpdateConfig.EXPECTED_PACKAGE_ID, debugCert)
        val digestResult = matchingVerifier.verifyDownloadedApk(
            apkFile = stagedApk,
            expectedVersionCode = installedVersion.versionCode,
            expectedAssetSha256 = "0000000000000000000000000000000000000000000000000000000000000000"
        )
        assertTrue(digestResult is ApkVerificationResult.Rejected)
        assertFalse(stagedApk.exists())
    }

    @Test
    fun scenario8And9_verifierAcceptsValidApkAndInstallerBuildsFileProviderAndPermissionIntents() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val installedApk = File(context.applicationInfo.sourceDir)
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val stagedApk = File(updatesDir, "valid-update.apk")
        installedApk.copyTo(stagedApk, overwrite = true)

        try {
            val debugCert = installedDebugCertSha256()
            val verifier = ApkSecurityVerifier(
                context = context,
                expectedPackageId = UpdateConfig.EXPECTED_PACKAGE_ID,
                expectedCertSha256 = debugCert
            )
            val installedVersion = UpdateConfig.getInstalledVersion(context)
            val ok = verifier.verifyDownloadedApk(stagedApk, installedVersion.versionCode)
            assertTrue(ok is ApkVerificationResult.Verified)

            val installer = ApkInstaller(context)
            val installIntent = installer.buildInstallIntent(stagedApk)
            assertEquals(Intent.ACTION_VIEW, installIntent.action)
            assertEquals("application/vnd.android.package-archive", installIntent.type)
            assertEquals("content", installIntent.data?.scheme)
            assertEquals("${context.packageName}.fileprovider", installIntent.data?.authority)
            assertTrue((installIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

            val permIntent = installer.buildManageUnknownSourcesIntent()
            assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, permIntent.action)
            assertEquals("package:${context.packageName}", permIntent.dataString)
        } finally {
            stagedApk.delete()
        }
    }

    @Test
    fun scenario5_downloadManagerRejectsUntrustedUrlCleanly() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = ApkDownloadManager(context)
        val result = manager.downloadApk("https://evil.example.org/app-release.apk") { _, _ -> }
        assertTrue(result is ApkDownloadResult.Failure)
    }
}
