package com.ak.akonvert

import com.ak.akonvert.update.GitHubReleaseParser
import com.ak.akonvert.update.UpdateChecker
import com.ak.akonvert.update.UpdateConfig
import com.ak.akonvert.update.UpdateRepository
import com.ak.akonvert.update.UpdateSecurityValidator
import com.ak.akonvert.update.model.UpdateCheckResult
import com.ak.akonvert.update.model.UpdateInfo
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class UpdateSystemTest {

    private fun sampleGitHubReleaseJson(
        tagName: String = "v1.0.0",
        body: String = """
            Version: 1.0.0
            Version Code: 1
            Minimum Supported Version Code: 1
            Force Update: false

            Initial release.
        """.trimIndent(),
        assetName: String = UpdateConfig.EXPECTED_ASSET_NAME,
        assetUrl: String = "${UpdateConfig.EXPECTED_RELEASE_DOWNLOAD_PREFIX}v1.0.0/app-release.apk",
        digest: String? = "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        draft: Boolean = false,
        prerelease: Boolean = false,
        includeAssets: Boolean = true
    ): String {
        val digestField = if (digest != null) ""","digest": "$digest"""" else ""
        val assetsJson = if (includeAssets) {
            """
            [
              {
                "name": "$assetName",
                "browser_download_url": "$assetUrl",
                "size": 5505081
                $digestField
              }
            ]
            """.trimIndent()
        } else {
            "[]"
        }
        val escapedBody = body
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
        return """
            {
              "tag_name": "$tagName",
              "name": "AKONVERT $tagName",
              "draft": $draft,
              "prerelease": $prerelease,
              "html_url": "https://github.com/arunkumarbanaji6116-arch/AKONVERT/releases/tag/$tagName",
              "body": "$escapedBody",
              "assets": $assetsJson
            }
        """.trimIndent()
    }

    @Test
    fun scenario1_installed100AgainstLatest100ReturnsUpToDate() = runBlocking {
        val json = sampleGitHubReleaseJson(tagName = "v1.0.0")
        val info = GitHubReleaseParser.parseRelease(json)
        val checker = UpdateChecker(
            updateRepository = FakeRepo(Result.success(info)),
            installedVersionProvider = { UpdateConfig.InstalledVersion("1.0.0", 1L) }
        )

        val result = checker.checkForUpdate(manual = false)
        assertTrue(result is UpdateCheckResult.UpToDate)
    }

    @Test
    fun scenario2_simulatedRemoteVersionCode2DetectsUpdateAndRespectsForceRule() = runBlocking {
        val optionalJson = sampleGitHubReleaseJson(
            tagName = "v1.0.1",
            body = "Version: 1.0.1\nVersion Code: 2\nMinimum Supported Version Code: 1\nForce Update: false\n\nImprovements",
            assetUrl = "${UpdateConfig.EXPECTED_RELEASE_DOWNLOAD_PREFIX}v1.0.1/app-release.apk"
        )
        val optionalInfo = GitHubReleaseParser.parseRelease(optionalJson)
        val checker = UpdateChecker(
            updateRepository = FakeRepo(Result.success(optionalInfo)),
            installedVersionProvider = { UpdateConfig.InstalledVersion("1.0.0", 1L) }
        )

        val first = checker.checkForUpdate(manual = false) as UpdateCheckResult.UpdateAvailable
        assertEquals(2L, first.updateInfo.latestVersionCode)
        assertFalse(first.isRequired)

        // Session dismissal suppresses repeat startup popup but not manual Settings check
        checker.markDismissedForSession(2L)
        assertTrue(checker.checkForUpdate(manual = false) is UpdateCheckResult.UpToDate)
        assertTrue(checker.checkForUpdate(manual = true) is UpdateCheckResult.UpdateAvailable)

        // Force Update = true when installed >= minSupported does NOT force update
        val forceAboveMin = GitHubReleaseParser.parseRelease(
            sampleGitHubReleaseJson(
                tagName = "v1.0.2",
                body = "Version: 1.0.2\nVersion Code: 3\nMinimum Supported Version Code: 1\nForce Update: true",
                assetUrl = "${UpdateConfig.EXPECTED_RELEASE_DOWNLOAD_PREFIX}v1.0.2/app-release.apk"
            )
        )
        val notForcedChecker = UpdateChecker(
            updateRepository = FakeRepo(Result.success(forceAboveMin)),
            installedVersionProvider = { UpdateConfig.InstalledVersion("1.0.0", 1L) }
        )
        val notForced = notForcedChecker.checkForUpdate(manual = false) as UpdateCheckResult.UpdateAvailable
        assertFalse(notForced.isRequired)

        // Force Update = true when installed < minSupported enforces required update
        val forceBelowMin = GitHubReleaseParser.parseRelease(
            sampleGitHubReleaseJson(
                tagName = "v1.1.0",
                body = "Version: 1.1.0\nVersion Code: 4\nMinimum Supported Version Code: 2\nForce Update: true",
                assetUrl = "${UpdateConfig.EXPECTED_RELEASE_DOWNLOAD_PREFIX}v1.1.0/app-release.apk"
            )
        )
        val forcedChecker = UpdateChecker(
            updateRepository = FakeRepo(Result.success(forceBelowMin)),
            installedVersionProvider = { UpdateConfig.InstalledVersion("1.0.0", 1L) }
        )
        val forced = forcedChecker.checkForUpdate(manual = false) as UpdateCheckResult.UpdateAvailable
        assertTrue(forced.isRequired)
    }

    @Test
    fun scenario3_invalidReleaseMetadataProducesSafeError() = runBlocking {
        val missingCodeJson = sampleGitHubReleaseJson(
            body = "Version: 1.0.1\nMinimum Supported Version Code: 1\nForce Update: false"
        )
        val repo = object : UpdateRepository {
            override suspend fun fetchLatestRelease() =
                runCatching { GitHubReleaseParser.parseRelease(missingCodeJson) }
        }
        val checker = UpdateChecker(
            updateRepository = repo,
            installedVersionProvider = { UpdateConfig.InstalledVersion("1.0.0", 1L) }
        )

        val result = checker.checkForUpdate(manual = true)
        assertTrue(result is UpdateCheckResult.Error)
    }

    @Test(expected = IllegalArgumentException::class)
    fun scenario3b_draftOrPrereleaseIsRejected() {
        val draftJson = sampleGitHubReleaseJson(draft = true)
        GitHubReleaseParser.parseRelease(draftJson)
    }

    @Test
    fun scenario4_missingApkAssetProducesSafeError() = runBlocking {
        val missingAssetJson = sampleGitHubReleaseJson(includeAssets = false)
        val repo = object : UpdateRepository {
            override suspend fun fetchLatestRelease() =
                runCatching { GitHubReleaseParser.parseRelease(missingAssetJson) }
        }
        val checker = UpdateChecker(
            updateRepository = repo,
            installedVersionProvider = { UpdateConfig.InstalledVersion("1.0.0", 1L) }
        )

        val result = checker.checkForUpdate(manual = true)
        assertTrue(result is UpdateCheckResult.Error)
    }

    @Test(expected = IllegalArgumentException::class)
    fun untrustedApkDownloadUrlIsRejected() {
        val untrustedJson = sampleGitHubReleaseJson(
            assetUrl = "https://github.com/someone-else/FAKE/releases/download/v1.0.1/app-release.apk"
        )
        GitHubReleaseParser.parseRelease(untrustedJson)
    }

    @Test
    fun scenario5_networkErrorIsHandledGracefullyAndCanRetry() = runBlocking {
        var failNext = true
        val remote = GitHubReleaseParser.parseRelease(
            sampleGitHubReleaseJson(
                tagName = "v1.0.1",
                body = "Version: 1.0.1\nVersion Code: 2\nMinimum Supported Version Code: 1\nForce Update: false",
                assetUrl = "${UpdateConfig.EXPECTED_RELEASE_DOWNLOAD_PREFIX}v1.0.1/app-release.apk"
            )
        )
        val flakyRepo = object : UpdateRepository {
            override suspend fun fetchLatestRelease(): Result<UpdateInfo> =
                if (failNext) Result.failure(IOException("Network offline")) else Result.success(remote)
        }
        val checker = UpdateChecker(
            updateRepository = flakyRepo,
            installedVersionProvider = { UpdateConfig.InstalledVersion("1.0.0", 1L) }
        )

        assertTrue(checker.checkForUpdate(manual = true) is UpdateCheckResult.Error)
        failNext = false
        assertTrue(checker.checkForUpdate(manual = true) is UpdateCheckResult.UpdateAvailable)
    }

    @Test
    fun securityHelpersValidateHostsAndDigests() {
        assertTrue(
            UpdateSecurityValidator.isExpectedRepositoryAssetUrl(
                "${UpdateConfig.EXPECTED_RELEASE_DOWNLOAD_PREFIX}v1.0.0/app-release.apk"
            )
        )
        assertFalse(
            UpdateSecurityValidator.isExpectedRepositoryAssetUrl(
                "http://github.com/arunkumarbanaji6116-arch/AKONVERT/releases/download/v1.0.0/app-release.apk"
            )
        )
        assertEquals(
            "0d1f8ff3757954f59edce9d77cd840cda0fb02e98e04a89b61e27a2b7519f706",
            UpdateSecurityValidator.normalizeSha256Digest(
                "sha256:0D1F8FF3757954F59EDCE9D77CD840CDA0FB02E98E04A89B61E27A2B7519F706"
            )
        )
        assertNull(UpdateSecurityValidator.normalizeSha256Digest("invalid-digest"))
    }

    @Test
    fun brandedApkAssetNamesAreSupportedAndUnsignedRejected() {
        val versionedJson = sampleGitHubReleaseJson(
            tagName = "v1.0.2",
            body = "Version: 1.0.2\nVersion Code: 3\nMinimum Supported Version Code: 1\nForce Update: false",
            assetName = "AKONVERT-v1.0.2.apk",
            assetUrl = "${UpdateConfig.EXPECTED_RELEASE_DOWNLOAD_PREFIX}v1.0.2/AKONVERT-v1.0.2.apk"
        )
        val versionedInfo = GitHubReleaseParser.parseRelease(versionedJson)
        assertTrue(versionedInfo.apkDownloadUrl.endsWith("/AKONVERT-v1.0.2.apk"))

        val genericBrandedJson = sampleGitHubReleaseJson(
            tagName = "v1.0.2",
            body = "Version: 1.0.2\nVersion Code: 3\nMinimum Supported Version Code: 1\nForce Update: false",
            assetName = "AKONVERT.apk",
            assetUrl = "${UpdateConfig.EXPECTED_RELEASE_DOWNLOAD_PREFIX}v1.0.2/AKONVERT.apk"
        )
        val genericInfo = GitHubReleaseParser.parseRelease(genericBrandedJson)
        assertTrue(genericInfo.apkDownloadUrl.endsWith("/AKONVERT.apk"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun unsignedReleaseAssetIsRejected() {
        val unsignedJson = sampleGitHubReleaseJson(
            tagName = "v1.0.2",
            body = "Version: 1.0.2\nVersion Code: 3\nMinimum Supported Version Code: 1\nForce Update: false",
            assetName = "AKONVERT-v1.0.2-unsigned.apk",
            assetUrl = "${UpdateConfig.EXPECTED_RELEASE_DOWNLOAD_PREFIX}v1.0.2/AKONVERT-v1.0.2-unsigned.apk"
        )
        GitHubReleaseParser.parseRelease(unsignedJson)
    }

    @Test
    fun v103ReleaseMetadataWithAppReleaseApkParsesCleanly() {
        val v103Json = sampleGitHubReleaseJson(
            tagName = "v1.0.3",
            body = "Version: 1.0.3\nVersion Code: 4\nMinimum Supported Version Code: 1\nForce Update: false",
            assetName = "app-release.apk",
            assetUrl = "${UpdateConfig.EXPECTED_RELEASE_DOWNLOAD_PREFIX}v1.0.3/app-release.apk"
        )
        val info = GitHubReleaseParser.parseRelease(v103Json)
        assertEquals("v1.0.3", info.tagName)
        assertEquals("1.0.3", info.latestVersion)
        assertEquals(4L, info.latestVersionCode)
        assertEquals(1L, info.minimumSupportedVersionCode)
        assertFalse(info.forceUpdate)
        assertTrue(info.apkDownloadUrl.endsWith("/v1.0.3/app-release.apk"))
    }

    private class FakeRepo(private val outcome: Result<UpdateInfo>) : UpdateRepository {
        override suspend fun fetchLatestRelease(): Result<UpdateInfo> = outcome
    }
}
