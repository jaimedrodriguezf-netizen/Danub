package com.uberprofit.calculator.update

import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.stream.MalformedJsonException
import java.io.IOException
import java.io.StringReader

sealed interface UpdateManifestResult {
    data class UpdateAvailable(val manifest: UpdateManifest) : UpdateManifestResult
    data class NoUpdate(val currentVersionCode: Long, val remoteVersionCode: Long) : UpdateManifestResult
    data class Invalid(val reason: String) : UpdateManifestResult
}

data class UpdateManifest(
    val versionCode: Long,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val sizeBytes: Long,
    val releaseNotes: String
) {
    private sealed interface JsonVal {
        data class Str(val value: String) : JsonVal
        data class Num(val raw: String) : JsonVal
        object Other : JsonVal
    }

    companion object {
        const val MAX_APK_SIZE_BYTES: Long = 150L * 1024L * 1024L
        const val MAX_METADATA_BYTES: Int = 64 * 1024
        private val SHA256_REGEX = Regex("^[0-9a-fA-F]{64}$")

        fun fromJson(json: String, currentVersionCode: Long): UpdateManifestResult {
            if (currentVersionCode < 0L) return UpdateManifestResult.Invalid("currentVersionCode must be non-negative")
            if (json.isBlank()) return UpdateManifestResult.Invalid("Manifest JSON is blank")
            if (json.toByteArray(Charsets.UTF_8).size > MAX_METADATA_BYTES) {
                return UpdateManifestResult.Invalid("Manifest JSON exceeds $MAX_METADATA_BYTES bytes")
            }
            val fields = parseObjectStrict(json)
                ?: return UpdateManifestResult.Invalid("Malformed or duplicate-key manifest JSON")

            val versionCode = (fields["versionCode"] as? JsonVal.Num)?.raw?.toLongOrNull()?.takeIf { it > 0L }
                ?: return UpdateManifestResult.Invalid("versionCode must be a positive integer")
            val versionName = (fields["versionName"] as? JsonVal.Str)?.value?.trim()
                ?.takeIf { it.isNotEmpty() && it.none { c -> c.code < 0x20 || c.code == 0x7F } }
                ?: return UpdateManifestResult.Invalid("versionName must be non-empty plain text")
            val rawApkUrl = (fields["apkUrl"] as? JsonVal.Str)?.value
                ?: return UpdateManifestResult.Invalid("apkUrl must be a string")
            val apkUrl = when (val urlRes = UpdateUrlPolicy.validateApkUrl(rawApkUrl)) {
                is UrlValidationResult.Valid -> urlRes.normalizedUrl
                is UrlValidationResult.Invalid -> return UpdateManifestResult.Invalid("Invalid apkUrl: ${urlRes.reason}")
            }
            val sha256 = (fields["sha256"] as? JsonVal.Str)?.value?.takeIf { SHA256_REGEX.matches(it) }?.lowercase()
                ?: return UpdateManifestResult.Invalid("sha256 must be 64 hex characters")
            val sizeBytes = (fields["sizeBytes"] as? JsonVal.Num)?.raw?.toLongOrNull()?.takeIf { it in 1L..MAX_APK_SIZE_BYTES }
                ?: return UpdateManifestResult.Invalid("sizeBytes must be between 1 and $MAX_APK_SIZE_BYTES")
            val releaseNotes = (fields["releaseNotes"] as? JsonVal.Str)?.value?.takeIf(::isSafeLiteralText)
                ?: return UpdateManifestResult.Invalid("releaseNotes must be a string without unsafe control characters")

            val manifest = UpdateManifest(versionCode, versionName, apkUrl, sha256, sizeBytes, releaseNotes)
            return if (versionCode <= currentVersionCode) {
                UpdateManifestResult.NoUpdate(currentVersionCode, versionCode)
            } else {
                UpdateManifestResult.UpdateAvailable(manifest)
            }
        }

        private fun parseObjectStrict(json: String): Map<String, JsonVal>? {
            return try {
                val reader = JsonReader(StringReader(json)).apply { isLenient = false }
                if (reader.peek() != JsonToken.BEGIN_OBJECT) return null
                reader.beginObject()
                val fields = LinkedHashMap<String, JsonVal>()
                while (reader.hasNext()) {
                    val name = reader.nextName()
                    if (fields.containsKey(name)) return null
                    fields[name] = when (reader.peek()) {
                        JsonToken.STRING -> JsonVal.Str(reader.nextString())
                        JsonToken.NUMBER -> JsonVal.Num(reader.nextString())
                        JsonToken.BOOLEAN -> { reader.nextBoolean(); JsonVal.Other }
                        JsonToken.NULL -> { reader.nextNull(); JsonVal.Other }
                        JsonToken.BEGIN_OBJECT, JsonToken.BEGIN_ARRAY -> { reader.skipValue(); JsonVal.Other }
                        else -> return null
                    }
                }
                reader.endObject()
                if (reader.peek() != JsonToken.END_DOCUMENT) null else fields
            } catch (_: MalformedJsonException) { null }
            catch (_: IllegalStateException) { null }
            catch (_: NumberFormatException) { null }
            catch (_: IOException) { null }
        }

        private fun isSafeLiteralText(text: String): Boolean =
            text.none { (it.code < 0x20 && it != '\n' && it != '\r' && it != '\t') || it.code == 0x7F }
    }
}
