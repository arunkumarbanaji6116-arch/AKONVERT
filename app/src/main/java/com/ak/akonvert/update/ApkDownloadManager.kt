package com.ak.akonvert.update

import android.content.Context
import android.os.StatFs
import com.ak.akonvert.filemanager.CacheOwnershipCoordinator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection

sealed interface ApkDownloadResult {
    data class Success(val apkFile: File) : ApkDownloadResult
    data class Failure(val errorMessage: String) : ApkDownloadResult
}

/**
 * Downloads verified AKONVERT release APKs into app-private cache storage over HTTPS
 * with strict GitHub host/redirect validation, duplicate-download guard, storage check,
 * live byte progress, and cancellation cleanup.
 */
class ApkDownloadManager(
    private val context: Context,
    private val expectedDownloadPrefix: String = UpdateConfig.EXPECTED_RELEASE_DOWNLOAD_PREFIX,
    private val trustedDownloadHosts: Set<String> = UpdateConfig.TRUSTED_DOWNLOAD_HOSTS,
    private val cacheOwnership: CacheOwnershipCoordinator? = null
) {
    private val downloadInProgress = AtomicBoolean(false)

    private val updatesDir: File
        get() = File(context.cacheDir, UPDATES_DIR).apply {
            if (!exists()) mkdirs()
        }

    suspend fun downloadApk(
        downloadUrl: String,
        expectedAssetSizeBytes: Long = -1L,
        expectedVersionCode: Long = -1L,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): ApkDownloadResult = withContext(Dispatchers.IO) {
        if (!UpdateSecurityValidator.isExpectedRepositoryAssetUrl(downloadUrl, expectedDownloadPrefix)) {
            return@withContext ApkDownloadResult.Failure(
                "Blocked APK download: URL is not an expected AKONVERT GitHub release asset."
            )
        }

        if (!downloadInProgress.compareAndSet(false, true)) {
            return@withContext ApkDownloadResult.Failure("An update download is already in progress.")
        }

        val partFile = File(updatesDir, PART_APK_NAME)
        val finalFile = File(updatesDir, FINAL_APK_NAME)
        cacheOwnership?.beginUpdateDownload(partFile)
        if (partFile.exists()) partFile.delete()

        var connection: HttpsURLConnection? = null
        var completedApk: File? = null
        try {
            connection = openValidatedConnection(downloadUrl)
            val totalBytes = connection.contentLengthLong.takeIf { it > 0L } ?: expectedAssetSizeBytes

            val availableBytes = StatFs(updatesDir.absolutePath).availableBytes
            val requiredBytes = if (totalBytes > 0L) {
                totalBytes + STORAGE_SAFETY_BUFFER_BYTES
            } else {
                MIN_UNKNOWN_SIZE_STORAGE_BYTES
            }
            if (availableBytes < requiredBytes) {
                return@withContext ApkDownloadResult.Failure(
                    "Insufficient storage space to download update."
                )
            }

            var downloaded = 0L
            val buffer = ByteArray(16 * 1024)
            BufferedInputStream(connection.inputStream).use { input ->
                FileOutputStream(partFile).use { output ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        onProgress(downloaded, totalBytes)
                    }
                    output.flush()
                }
            }

            if (downloaded <= 0L) {
                partFile.delete()
                return@withContext ApkDownloadResult.Failure("Downloaded APK file was empty.")
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }

            completedApk = finalFile
            ApkDownloadResult.Success(finalFile)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            if (partFile.exists()) partFile.delete()
            throw ce
        } catch (t: Throwable) {
            if (partFile.exists()) partFile.delete()
            ApkDownloadResult.Failure(t.message ?: "APK download interrupted.")
        } finally {
            connection?.disconnect()
            cacheOwnership?.finishUpdateDownload(partFile, completedApk, expectedVersionCode)
            downloadInProgress.set(false)
        }
    }

    fun reconcilePendingUpdate(installedVersionCode: Long) {
        cacheOwnership?.reconcilePendingUpdate(installedVersionCode)
    }

    fun clearPendingUpdate() {
        cacheOwnership?.clearPendingUpdate()
    }

    fun clearCachedApks() {
        if (cacheOwnership?.isUpdateDownloadActive == true) return
        updatesDir.listFiles()?.forEach { file ->
            file.delete()
        }
        cacheOwnership?.clearProtectedUpdateFiles()
    }

    private fun openValidatedConnection(startUrl: String): HttpsURLConnection {
        var currentUrl = startUrl
        var redirects = 0

        while (true) {
            val conn = (URL(currentUrl).openConnection() as? HttpsURLConnection)
                ?: throw IOException("HTTPS connection is required for APK download.")
            conn.instanceFollowRedirects = false
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.requestMethod = "GET"
            conn.setRequestProperty("User-Agent", "AKONVERT-Android")

            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IOException("Redirect response missing Location header.")
                }
                val resolved = URL(URL(currentUrl), location).toString()
                if (!UpdateSecurityValidator.isTrustedHttpsUrl(resolved, trustedDownloadHosts)) {
                    throw SecurityException("Blocked redirect to untrusted APK download host.")
                }
                if (++redirects > MAX_REDIRECTS) {
                    throw IOException("Too many redirects during APK download.")
                }
                currentUrl = resolved
                continue
            }

            if (code != HttpURLConnection.HTTP_OK) {
                conn.disconnect()
                throw IOException("APK download failed with HTTP $code.")
            }
            return conn
        }
    }

    companion object {
        private const val UPDATES_DIR = "updates"
        private const val PART_APK_NAME = "AKONVERT-update.apk.part"
        private const val FINAL_APK_NAME = "AKONVERT-update.apk"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val MAX_REDIRECTS = 5
        private const val STORAGE_SAFETY_BUFFER_BYTES = 10L * 1024L * 1024L
        private const val MIN_UNKNOWN_SIZE_STORAGE_BYTES = 40L * 1024L * 1024L
    }
}
