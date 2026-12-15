package com.uberprofit.calculator.update

import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URISyntaxException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

sealed interface UrlValidationResult {
    data class Valid(val normalizedUrl: String) : UrlValidationResult
    data class Invalid(val reason: String) : UrlValidationResult
}

object UpdateUrlPolicy {
    const val ALLOWED_HOST = "github.com"
    const val ALLOWED_OWNER = "jaimedrodriguezf-netizen"
    const val ALLOWED_REPO = "Danub"

    /**
     * Dedicated prerelease release tag that only hosts the rolling update.json asset. Keeping
     * the metadata on a fixed tag lets both stable and test builds discover the newest version,
     * while /releases/latest keeps pointing at the newest stable release.
     */
    const val METADATA_RELEASE_TAG = "update-latest"
    const val METADATA_URL = "https://$ALLOWED_HOST/$ALLOWED_OWNER/$ALLOWED_REPO/releases/download/$METADATA_RELEASE_TAG/update.json"

    fun validateApkUrl(rawUrl: String): UrlValidationResult {
        val (uri, rawPath) = parseTrustedBase(rawUrl) ?: return UrlValidationResult.Invalid("Invalid HTTPS Danub GitHub URL")
        val segments = rawPath.substring(1).split('/')
        if (segments.size != 6 || segments[0] != ALLOWED_OWNER || segments[1] != ALLOWED_REPO ||
            segments[2] != "releases" || segments[3] != "download"
        ) {
            return UrlValidationResult.Invalid("Unexpected APK release path")
        }
        val tag = decodeSegmentStrict(segments[4]) ?: return UrlValidationResult.Invalid("Invalid tag segment")
        val asset = decodeSegmentStrict(segments[5]) ?: return UrlValidationResult.Invalid("Invalid asset segment")
        if (tag.isEmpty() || tag == "." || tag == ".." || tag.contains("..")) {
            return UrlValidationResult.Invalid("Invalid release tag")
        }
        if (asset.isEmpty() || asset == "." || asset == ".." || asset.contains("..") ||
            asset.startsWith(".") || !asset.endsWith(".apk") || asset.length <= 4
        ) {
            return UrlValidationResult.Invalid("Invalid APK asset filename")
        }
        return UrlValidationResult.Valid("https://${uri.host.lowercase()}$rawPath")
    }

    fun validateMetadataUrl(rawUrl: String): UrlValidationResult {
        val (uri, rawPath) = parseTrustedBase(rawUrl) ?: return UrlValidationResult.Invalid("Invalid HTTPS Danub metadata URL")
        val expectedPath = "/$ALLOWED_OWNER/$ALLOWED_REPO/releases/download/$METADATA_RELEASE_TAG/update.json"
        return if (rawPath == expectedPath) UrlValidationResult.Valid("https://${uri.host.lowercase()}$rawPath")
        else UrlValidationResult.Invalid("Metadata URL path must match $expectedPath")
    }

    private fun parseTrustedBase(rawUrl: String): Pair<URI, String>? {
        if (rawUrl.isEmpty() || rawUrl.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7F || it == '\\' }) return null
        val uri = try { URI(rawUrl) } catch (_: URISyntaxException) { return null }
        if (!uri.isAbsolute || uri.isOpaque || !uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.rawUserInfo != null || uri.userInfo != null || uri.port != -1) return null
        if (!uri.host.equals(ALLOWED_HOST, ignoreCase = true) || !uri.rawAuthority.equals(ALLOWED_HOST, ignoreCase = true)) return null
        if (uri.rawQuery != null || uri.rawFragment != null) return null
        val rawPath = uri.rawPath ?: return null
        return if (rawPath.startsWith("/") && !rawPath.endsWith("/") && !rawPath.contains("//")) uri to rawPath else null
    }

    private fun decodeSegmentStrict(raw: String): String? {
        if (raw.isEmpty()) return null
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '%') {
                val hi = raw.getOrNull(i + 1)?.digitToIntOrNull(16) ?: return null
                val lo = raw.getOrNull(i + 2)?.digitToIntOrNull(16) ?: return null
                val b = (hi shl 4) or lo
                if (b == 0x00 || b == 0x2F || b == 0x5C || b < 0x20 || b == 0x7F) return null
                out.write(b)
                i += 3
            } else {
                if (ch == '/' || ch == '\\' || ch.code < 0x20 || ch.code == 0x7F) return null
                val bytes = ch.toString().toByteArray(Charsets.UTF_8)
                out.write(bytes, 0, bytes.size)
                i += 1
            }
        }
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(out.toByteArray())).toString()
        } catch (_: CharacterCodingException) { null }
    }
}
