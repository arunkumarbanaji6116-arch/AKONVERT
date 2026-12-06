package com.ak.akonvert.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException

/**
 * Fetches public GitHub Releases API JSON with no embedded tokens or credentials.
 */
interface GitHubReleaseService {
    suspend fun fetchLatestReleaseJson(): String
}

class GitHubReleaseServiceImpl(
    private val releaseApiUrl: String = UpdateConfig.LATEST_RELEASE_API_URL,
    private val trustedApiHosts: Set<String> = UpdateConfig.TRUSTED_API_HOSTS
) : GitHubReleaseService {

    override suspend fun fetchLatestReleaseJson(): String = withContext(Dispatchers.IO) {
        try {
            fetchLatestReleaseJsonSync()
        } catch (e: UnknownHostException) {
            throw IOException("No internet connection or unable to reach api.github.com.", e)
        } catch (e: SocketTimeoutException) {
            throw IOException("Connection to GitHub Releases timed out. Please try again.", e)
        } catch (e: SSLException) {
            throw IOException("Secure HTTPS verification failed while contacting GitHub.", e)
        }
    }

    private fun fetchLatestReleaseJsonSync(): String {
        if (!UpdateSecurityValidator.isTrustedHttpsUrl(releaseApiUrl, trustedApiHosts)) {
            throw SecurityException("Release API URL must use HTTPS on api.github.com.")
        }

        var currentUrl = releaseApiUrl
        var redirects = 0

        while (true) {
            val connection = (URL(currentUrl).openConnection() as? HttpsURLConnection)
                ?: throw IOException("HTTPS connection is required.")
            connection.instanceFollowRedirects = false
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            connection.setRequestProperty("User-Agent", "AKONVERT-Android")

            try {
                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location")
                        ?: throw IOException("GitHub API redirect missing Location header.")
                    val resolved = URL(URL(currentUrl), location).toString()
                    if (!UpdateSecurityValidator.isTrustedHttpsUrl(resolved, trustedApiHosts)) {
                        throw SecurityException("Blocked redirect to untrusted API host.")
                    }
                    if (++redirects > MAX_REDIRECTS) {
                        throw IOException("Too many redirects from GitHub API.")
                    }
                    currentUrl = resolved
                    continue
                }

                if (code == 403 || code == 429) {
                    throw IOException("GitHub API rate limit reached. Please try again shortly.")
                }
                if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                    throw IOException("No published GitHub release found yet.")
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    throw IOException("GitHub API returned HTTP $code.")
                }

                return connection.inputStream.use { stream ->
                    val bytes = stream.readBytes()
                    if (bytes.size > MAX_RESPONSE_BYTES) {
                        throw IOException("GitHub release payload exceeds size limit.")
                    }
                    String(bytes, StandardCharsets.UTF_8)
                }
            } finally {
                connection.disconnect()
            }
        }
    }

    companion object {
        private const val TIMEOUT_MS = 10_000
        private const val MAX_REDIRECTS = 3
        private const val MAX_RESPONSE_BYTES = 512 * 1024
    }
}
