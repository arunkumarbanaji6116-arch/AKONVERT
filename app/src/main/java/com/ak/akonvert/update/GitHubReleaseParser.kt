package com.ak.akonvert.update

import com.ak.akonvert.update.model.GitHubReleaseAsset
import com.ak.akonvert.update.model.GitHubReleasePayload
import com.ak.akonvert.update.model.UpdateInfo
import java.net.URI
import java.util.Locale

object UpdateSecurityValidator {

    /**
     * Ensures [url] uses HTTPS, has no embedded userinfo, and targets a host in [trustedHosts].
     */
    fun isTrustedHttpsUrl(url: String, trustedHosts: Set<String>): Boolean {
        if (url.isBlank() || trustedHosts.isEmpty()) return false
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (!uri.userInfo.isNullOrBlank()) return false
        val host = uri.host?.lowercase(Locale.US) ?: return false
        return trustedHosts.any { allowed ->
            allowed.isNotBlank() && host == allowed.lowercase(Locale.US)
        }
    }

    /**
     * Validates that the initial release asset URL belongs strictly to the expected AKONVERT repository.
     */
    fun isExpectedRepositoryAssetUrl(
        url: String,
        expectedPrefix: String = UpdateConfig.EXPECTED_RELEASE_DOWNLOAD_PREFIX
    ): Boolean {
        if (!isTrustedHttpsUrl(url, UpdateConfig.TRUSTED_DOWNLOAD_HOSTS)) return false
        return url.trim().startsWith(expectedPrefix, ignoreCase = false)
    }

    /**
     * Normalizes an optional GitHub digest string (e.g. "sha256:abcd...") to lowercase 64-hex, or null.
     */
    fun normalizeSha256Digest(rawDigest: String?): String? {
        if (rawDigest.isNullOrBlank()) return null
        val trimmed = rawDigest.trim().lowercase(Locale.US)
        val hex = if (trimmed.startsWith("sha256:")) {
            trimmed.removePrefix("sha256:")
        } else {
            trimmed
        }
        return if (hex.length == 64 && hex.all { it in '0'..'9' || it in 'a'..'f' }) hex else null
    }
}

object GitHubReleaseParser {

    /**
     * Parses a GitHub Releases API JSON response and extracts strict Android release metadata
     * from the release notes body and expected APK asset.
     */
    fun parseRelease(
        jsonText: String,
        expectedAssetName: String = UpdateConfig.EXPECTED_ASSET_NAME,
        expectedDownloadPrefix: String = UpdateConfig.EXPECTED_RELEASE_DOWNLOAD_PREFIX
    ): UpdateInfo {
        val payload = parsePayload(jsonText)

        require(!payload.isDraft) { "Latest GitHub release is still a draft." }
        require(!payload.isPrerelease) { "Latest GitHub release is a prerelease." }

        val metadata = parseReleaseNotesMetadata(payload.body, payload.tagName)
        val apkAsset = selectApkAsset(
            assets = payload.assets,
            expectedVersion = metadata.version,
            fallbackAssetName = expectedAssetName
        )

        require(
            UpdateSecurityValidator.isExpectedRepositoryAssetUrl(
                apkAsset.browserDownloadUrl,
                expectedDownloadPrefix
            )
        ) {
            "APK download URL is not a trusted AKONVERT GitHub release asset."
        }

        return UpdateInfo(
            tagName = payload.tagName,
            releaseTitle = payload.name.ifBlank { payload.tagName },
            latestVersion = metadata.version,
            latestVersionCode = metadata.versionCode,
            apkDownloadUrl = apkAsset.browserDownloadUrl,
            assetSizeBytes = apkAsset.sizeBytes,
            assetSha256Digest = apkAsset.sha256Digest,
            htmlUrl = payload.htmlUrl,
            releaseNotes = cleanDisplayNotes(payload.body, payload.name),
            minimumSupportedVersionCode = metadata.minimumSupportedVersionCode,
            forceUpdate = metadata.forceUpdate
        )
    }

    private fun selectApkAsset(
        assets: List<GitHubReleaseAsset>,
        expectedVersion: String,
        fallbackAssetName: String
    ): GitHubReleaseAsset {
        if (fallbackAssetName != UpdateConfig.EXPECTED_ASSET_NAME) {
            return assets.firstOrNull { it.name == fallbackAssetName }
                ?: throw IllegalArgumentException("Release does not contain expected asset '$fallbackAssetName'.")
        }

        val signedApks = assets.filter { asset ->
            asset.name.endsWith(".apk", ignoreCase = true) &&
                !asset.name.contains("-unsigned", ignoreCase = true)
        }

        val versionedName = "${UpdateConfig.PREFERRED_ASSET_PREFIX}-v$expectedVersion.apk"
        val defaultBrandedName = "${UpdateConfig.PREFERRED_ASSET_PREFIX}.apk"

        return signedApks.firstOrNull { it.name.equals(versionedName, ignoreCase = true) }
            ?: signedApks.firstOrNull { it.name.equals(defaultBrandedName, ignoreCase = true) }
            ?: signedApks.firstOrNull {
                it.name.startsWith(UpdateConfig.PREFERRED_ASSET_PREFIX, ignoreCase = true)
            }
            ?: signedApks.firstOrNull { it.name == fallbackAssetName }
            ?: throw IllegalArgumentException(
                "Release does not contain expected APK asset ('$versionedName', '$defaultBrandedName', or '$fallbackAssetName')."
            )
    }

    internal data class ReleaseNotesMetadata(
        val version: String,
        val versionCode: Long,
        val minimumSupportedVersionCode: Long,
        val forceUpdate: Boolean
    )

    internal fun parseReleaseNotesMetadata(body: String, tagName: String): ReleaseNotesMetadata {
        val values = linkedMapOf<String, String>()
        body.replace("\r\n", "\n").lines().forEach { rawLine ->
            val line = rawLine.trim()
                .removePrefix("- ")
                .removePrefix("* ")
                .trim()
            val colonIdx = line.indexOf(':')
            if (colonIdx > 0) {
                val key = line.substring(0, colonIdx).trim().lowercase(Locale.US)
                val value = line.substring(colonIdx + 1).trim()
                if (value.isNotEmpty() && key !in values) {
                    values[key] = value
                }
            }
        }

        val version = values["version"]
            ?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("Release notes missing 'Version' metadata.")

        // Ensure tagName (if present) is consistent or non-empty
        require(tagName.isNotBlank()) { "GitHub release missing tag_name." }

        val versionCode = values["version code"]?.toLongOrNull()
            ?: throw IllegalArgumentException("Release notes missing valid 'Version Code' metadata.")
        require(versionCode > 0L) { "Release 'Version Code' must be positive." }

        val minSupported = values["minimum supported version code"]?.toLongOrNull()
            ?: throw IllegalArgumentException(
                "Release notes missing valid 'Minimum Supported Version Code' metadata."
            )
        require(minSupported > 0L) { "Release 'Minimum Supported Version Code' must be positive." }

        val forceRaw = values["force update"]?.lowercase(Locale.US)
            ?: throw IllegalArgumentException("Release notes missing 'Force Update' metadata.")
        val forceUpdate = when (forceRaw) {
            "true" -> true
            "false" -> false
            else -> throw IllegalArgumentException("Release 'Force Update' must be true or false.")
        }

        return ReleaseNotesMetadata(
            version = version,
            versionCode = versionCode,
            minimumSupportedVersionCode = minSupported,
            forceUpdate = forceUpdate
        )
    }

    private fun cleanDisplayNotes(body: String, fallbackName: String): String {
        val trimmed = body.trim()
        return trimmed.ifEmpty {
            fallbackName.ifBlank { "New AKONVERT release available on GitHub." }
        }
    }

    @Suppress("UNCHECKED_CAST")
    internal fun parsePayload(jsonText: String): GitHubReleasePayload {
        val root = SimpleJsonParser.parseObject(jsonText)
        val tagName = (root["tag_name"] as? String)?.trim().orEmpty()
        val name = (root["name"] as? String)?.trim().orEmpty()
        val body = (root["body"] as? String).orEmpty()
        val htmlUrl = (root["html_url"] as? String)?.trim().orEmpty()
        val isDraft = (root["draft"] as? Boolean) ?: false
        val isPrerelease = (root["prerelease"] as? Boolean) ?: false

        val rawAssets = (root["assets"] as? List<*>) ?: emptyList<Any?>()
        val assets = rawAssets.mapNotNull { item ->
            val obj = item as? Map<String, Any?> ?: return@mapNotNull null
            val assetName = (obj["name"] as? String)?.trim().orEmpty()
            val url = (obj["browser_download_url"] as? String)?.trim().orEmpty()
            val size = (obj["size"] as? Number)?.toLong() ?: -1L
            val digest = UpdateSecurityValidator.normalizeSha256Digest(obj["digest"] as? String)
            if (assetName.isEmpty() || url.isEmpty()) return@mapNotNull null
            GitHubReleaseAsset(
                name = assetName,
                browserDownloadUrl = url,
                sizeBytes = size,
                sha256Digest = digest
            )
        }

        return GitHubReleasePayload(
            tagName = tagName,
            name = name,
            body = body,
            htmlUrl = htmlUrl,
            isDraft = isDraft,
            isPrerelease = isPrerelease,
            assets = assets
        )
    }

    private class SimpleJsonParser(private val s: String) {
        private var pos = 0

        fun isAtEnd(): Boolean = pos >= s.length

        fun skipWhitespace() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        fun parseObject(): Map<String, Any?> {
            skipWhitespace()
            expect('{')
            val map = linkedMapOf<String, Any?>()
            skipWhitespace()
            if (peek() == '}') {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expect(':')
                skipWhitespace()
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Invalid JSON syntax near position $pos.")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            val list = mutableListOf<Any?>()
            skipWhitespace()
            if (peek() == ']') {
                pos++
                return list
            }
            while (true) {
                skipWhitespace()
                list += parseValue()
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Invalid JSON array syntax near position $pos.")
                }
            }
        }

        private fun parseValue(): Any? {
            skipWhitespace()
            return when (val ch = peek()) {
                '"' -> parseString()
                '{' -> parseObject()
                '[' -> parseArray()
                't' -> {
                    expectLiteral("true")
                    true
                }
                'f' -> {
                    expectLiteral("false")
                    false
                }
                'n' -> {
                    expectLiteral("null")
                    null
                }
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected character '$ch' in JSON.")
            }
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < s.length) {
                val ch = s[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= s.length) throw IllegalArgumentException("Unterminated escape in JSON string.")
                        when (val esc = s[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                require(pos + 4 <= s.length) { "Invalid unicode escape in JSON string." }
                                val code = s.substring(pos, pos + 4).toInt(16)
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("Invalid escape '\\$esc' in JSON string.")
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated string in JSON.")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (peek() == '-') pos++
            while (pos < s.length && s[pos].isDigit()) pos++
            var isFloat = false
            if (pos < s.length && s[pos] == '.') {
                isFloat = true
                pos++
                while (pos < s.length && s[pos].isDigit()) pos++
            }
            if (pos < s.length && (s[pos] == 'e' || s[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < s.length && (s[pos] == '+' || s[pos] == '-')) pos++
                while (pos < s.length && s[pos].isDigit()) pos++
            }
            val token = s.substring(start, pos)
            return if (isFloat) {
                token.toDoubleOrNull() ?: throw IllegalArgumentException("Invalid number '$token'.")
            } else {
                token.toLongOrNull() ?: throw IllegalArgumentException("Invalid integer '$token'.")
            }
        }

        private fun expect(expected: Char) {
            if (pos >= s.length || s[pos] != expected) {
                throw IllegalArgumentException("Expected '$expected' in JSON at position $pos.")
            }
            pos++
        }

        private fun expectLiteral(literal: String) {
            if (!s.regionMatches(pos, literal, 0, literal.length)) {
                throw IllegalArgumentException("Expected '$literal' in JSON at position $pos.")
            }
            pos += literal.length
        }

        private fun peek(): Char =
            if (pos < s.length) s[pos] else throw IllegalArgumentException("Unexpected end of JSON.")

        companion object {
            fun parseObject(input: String): Map<String, Any?> {
                val parser = SimpleJsonParser(input)
                val result = parser.parseObject()
                parser.skipWhitespace()
                require(parser.isAtEnd()) { "Unexpected trailing characters in JSON." }
                return result
            }
        }
    }
}
