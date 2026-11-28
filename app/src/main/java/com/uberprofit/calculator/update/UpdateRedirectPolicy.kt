package com.uberprofit.calculator.update

import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URISyntaxException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

enum class UpdateTargetKind { METADATA, APK }

/**
 * Separates strict initial github.com Danub URLs from redirect-hop policy.
 * CDN hostname alone never authenticates payload integrity; size, SHA-256, and T3b checks apply.
 */
object UpdateRedirectPolicy {
    const val MAX_REDIRECTS = 5
    const val CDN_HOST = "release-assets.githubusercontent.com"

    fun validateInitialUrl(rawUrl: String, kind: UpdateTargetKind): UrlValidationResult =
        if (kind == UpdateTargetKind.METADATA) UpdateUrlPolicy.validateMetadataUrl(rawUrl)
        else UpdateUrlPolicy.validateApkUrl(rawUrl)

    fun validateRedirectTarget(currentUrl: String, locationHeader: String?, kind: UpdateTargetKind): UrlValidationResult {
        if (locationHeader.isNullOrEmpty() || hasUnsafe(locationHeader)) return UrlValidationResult.Invalid("Missing or unsafe Location")
        val candidate = if (locationHeader.startsWith("/")) {
            if (locationHeader.startsWith("//")) return UrlValidationResult.Invalid("Protocol-relative redirect disallowed")
            val cur = try { URI(currentUrl) } catch (_: URISyntaxException) { return UrlValidationResult.Invalid("Invalid current URL") }
            val h = cur.host?.takeIf { cur.scheme.equals("https", true) } ?: return UrlValidationResult.Invalid("Invalid current host")
            "https://${h.lowercase()}$locationHeader"
        } else locationHeader
        if (hasUnsafe(candidate)) return UrlValidationResult.Invalid("Unsafe redirect URL")

        val uri = try { URI(candidate) } catch (_: URISyntaxException) { return UrlValidationResult.Invalid("Malformed redirect URI") }
        if (!uri.isAbsolute || uri.isOpaque || !uri.scheme.equals("https", true)) return UrlValidationResult.Invalid("HTTPS required")
        if (uri.rawUserInfo != null || uri.userInfo != null || uri.port != -1 || uri.rawFragment != null) {
            return UrlValidationResult.Invalid("Credentials, explicit ports, and fragments disallowed")
        }
        val host = uri.host?.lowercase() ?: return UrlValidationResult.Invalid("Missing host")
        if (!uri.rawAuthority.equals(host, true)) return UrlValidationResult.Invalid("Disallowed authority")
        val path = uri.rawPath?.takeIf { it.startsWith("/") && !it.endsWith("/") && it.length > 1 && !it.contains("//") }
            ?: return UrlValidationResult.Invalid("Invalid path")

        return when (host) {
            UpdateUrlPolicy.ALLOWED_HOST -> {
                if (uri.rawQuery != null) return UrlValidationResult.Invalid("Query disallowed on github.com")
                if (kind == UpdateTargetKind.APK) return UpdateUrlPolicy.validateApkUrl(candidate)
                UpdateUrlPolicy.validateMetadataUrl(candidate).takeIf { it is UrlValidationResult.Valid } ?: run {
                    val s = path.substring(1).split('/')
                    if (s.size == 6 && s[0] == UpdateUrlPolicy.ALLOWED_OWNER && s[1] == UpdateUrlPolicy.ALLOWED_REPO &&
                        s[2] == "releases" && s[3] == "download" && s[5] == "update.json" && isSafeSeg(s[4])
                    ) UrlValidationResult.Valid("https://$host$path")
                    else UrlValidationResult.Invalid("Disallowed github.com metadata path")
                }
            }
            CDN_HOST -> if (path.substring(1).split('/').all(::isSafeSeg)) {
                UrlValidationResult.Valid("https://$CDN_HOST$path${uri.rawQuery?.let { "?$it" } ?: ""}")
            } else UrlValidationResult.Invalid("Disallowed CDN path segment")
            else -> UrlValidationResult.Invalid("Foreign host disallowed: $host")
        }
    }

    private fun hasUnsafe(v: String) = v.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7F || it == '\\' }

    private fun isSafeSeg(raw: String): Boolean {
        if (raw.isEmpty()) return false
        val out = ByteArrayOutputStream(); var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '%') {
                val b = raw.substring(i + 1, minOf(i + 3, raw.length)).takeIf { it.length == 2 }?.toIntOrNull(16) ?: return false
                if (b == 0x00 || b == 0x2F || b == 0x5C || b < 0x20 || b == 0x7F) return false
                out.write(b); i += 3
            } else {
                if (ch == '/' || ch == '\\' || ch.code < 0x20 || ch.code == 0x7F) return false
                out.write(ch.toString().toByteArray(Charsets.UTF_8)); i += 1
            }
        }
        val dec = runCatching {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(out.toByteArray())).toString()
        }.getOrNull() ?: return false
        return dec.isNotEmpty() && dec != "." && dec != ".." && !dec.contains("..")
    }
}
