package com.uberprofit.calculator.update

import java.io.File
import java.io.FileInputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest

data class InstalledAppMetadata(val packageName: String, val versionCode: Long, val signerSha256Set: Set<String>)
data class DownloadedApkMetadata(
    val packageName: String?, val versionCode: Long, val versionName: String?, val signerSha256Set: Set<String>
)
sealed interface ApkPolicyResult {
    data object Allowed : ApkPolicyResult
    data class Rejected(val reason: String) : ApkPolicyResult
}

/**
 * Pure APK metadata, signer-set, file-containment, and byte/SHA-256 verification policy.
 * Pre-checks do NOT prove cryptographic APK validity alone; Android's system installer performs final verification.
 */
object UpdateApkPolicy {
    const val UPDATES_DIR_NAME = "updates"
    private val SHA256_ANY_CASE = Regex("^[0-9a-fA-F]{64}$")

    fun validateManifestForInstall(manifest: UpdateManifest): String? {
        if (manifest.versionCode <= 0L) return "manifest versionCode must be positive"
        if (manifest.versionName.trim().isEmpty() || manifest.versionName.any { it.code < 0x20 || it.code == 0x7F }) {
            return "Invalid manifest versionName"
        }
        if (UpdateUrlPolicy.validateApkUrl(manifest.apkUrl) !is UrlValidationResult.Valid) return "Untrusted manifest apkUrl"
        if (!SHA256_ANY_CASE.matches(manifest.sha256)) return "Invalid manifest sha256"
        if (manifest.sizeBytes !in 1L..UpdateManifest.MAX_APK_SIZE_BYTES) return "Invalid manifest sizeBytes"
        val safeNotes = manifest.releaseNotes.none { (it.code < 0x20 && it != '\n' && it != '\r' && it != '\t') || it.code == 0x7F }
        return if (safeNotes) null else "Unsafe manifest releaseNotes"
    }

    fun sha256Hex(bytes: ByteArray): String? =
        if (bytes.isEmpty()) null else MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun normalizeCertDigests(rawCerts: List<ByteArray?>?): Set<String> {
        if (rawCerts.isNullOrEmpty()) return emptySet()
        val digests = LinkedHashSet<String>(rawCerts.size)
        for (cert in rawCerts) {
            digests.add(cert?.let(::sha256Hex) ?: return emptySet())
        }
        return digests
    }

    fun selectCurrentSignersApi28(
        hasMultipleSigners: Boolean, apkContentsCerts: List<ByteArray?>?, signingHistoryCerts: List<ByteArray?>?
    ): Set<String> {
        if (hasMultipleSigners) return normalizeCertDigests(apkContentsCerts)
        if (!signingHistoryCerts.isNullOrEmpty()) {
            if (normalizeCertDigests(signingHistoryCerts).isEmpty()) return emptySet()
            val current = sha256Hex(signingHistoryCerts.last()!!) ?: return emptySet()
            if (!apkContentsCerts.isNullOrEmpty() &&
                (apkContentsCerts.size != 1 || normalizeCertDigests(apkContentsCerts) != setOf(current))
            ) return emptySet()
            return setOf(current)
        }
        return if (apkContentsCerts != null && apkContentsCerts.size == 1) normalizeCertDigests(apkContentsCerts) else emptySet()
    }

    fun evaluateMetadata(
        expectedPackageName: String, manifest: UpdateManifest, installed: InstalledAppMetadata, downloaded: DownloadedApkMetadata?
    ): ApkPolicyResult {
        validateManifestForInstall(manifest)?.let { return ApkPolicyResult.Rejected(it) }
        if (expectedPackageName.isBlank()) return ApkPolicyResult.Rejected("Missing expected package name")
        if (installed.packageName != expectedPackageName) return ApkPolicyResult.Rejected("Installed package name mismatch")
        if (installed.versionCode < 0L) return ApkPolicyResult.Rejected("Invalid installed versionCode")
        val installedSigners = normalizeHexSet(installed.signerSha256Set)
            ?: return ApkPolicyResult.Rejected("Missing or invalid installed signing certificates")

        if (downloaded == null) return ApkPolicyResult.Rejected("Missing downloaded APK metadata")
        if (downloaded.packageName.isNullOrBlank() || downloaded.packageName != installed.packageName) {
            return ApkPolicyResult.Rejected("Downloaded APK packageName mismatch")
        }
        if (downloaded.versionCode <= 0L || downloaded.versionCode != manifest.versionCode) {
            return ApkPolicyResult.Rejected("Downloaded APK versionCode mismatches manifest")
        }
        if (downloaded.versionCode <= installed.versionCode) {
            return ApkPolicyResult.Rejected("Downloaded APK is not newer than installed version")
        }
        if (downloaded.versionName.isNullOrBlank() || downloaded.versionName != manifest.versionName.trim()) {
            return ApkPolicyResult.Rejected("Downloaded APK versionName mismatches manifest")
        }
        val downloadedSigners = normalizeHexSet(downloaded.signerSha256Set)
            ?: return ApkPolicyResult.Rejected("Missing or invalid downloaded APK signing certificates")
        if (downloadedSigners != installedSigners) {
            return ApkPolicyResult.Rejected("Downloaded APK signing certificates do not match installed identity")
        }
        return ApkPolicyResult.Allowed
    }

    fun validateApkFileLocation(apkFile: File, updatesDirectory: File): ApkPolicyResult {
        if (!apkFile.name.endsWith(".apk") || apkFile.name.length <= 4) {
            return ApkPolicyResult.Rejected("Update file must have a .apk extension")
        }
        val dirPath = updatesDirectory.toPath()
        if (!updatesDirectory.exists() || Files.isSymbolicLink(dirPath) || !Files.isDirectory(dirPath, LinkOption.NOFOLLOW_LINKS)) {
            return ApkPolicyResult.Rejected("Updates cache directory is missing or invalid")
        }
        val filePath = apkFile.toPath()
        if (!apkFile.exists() || Files.isSymbolicLink(filePath) || !Files.isRegularFile(filePath, LinkOption.NOFOLLOW_LINKS)) {
            return ApkPolicyResult.Rejected("Update APK must be an existing regular file")
        }
        val canonicalDir = updatesDirectory.canonicalFile.toPath()
        val canonicalFile = apkFile.canonicalFile.toPath()
        if (!canonicalFile.startsWith(canonicalDir) || canonicalFile == canonicalDir) {
            return ApkPolicyResult.Rejected("Update APK path escapes cacheDir/updates")
        }
        return ApkPolicyResult.Allowed
    }

    fun verifyApkBytesAndSha256(
        apkFile: File, expectedSizeBytes: Long, expectedSha256: String, checkActive: () -> Unit = {}
    ): ApkPolicyResult {
        if (expectedSizeBytes !in 1L..UpdateManifest.MAX_APK_SIZE_BYTES) return ApkPolicyResult.Rejected("Invalid expected APK size")
        if (!SHA256_ANY_CASE.matches(expectedSha256)) return ApkPolicyResult.Rejected("Invalid expected SHA-256")
        if (apkFile.length() != expectedSizeBytes) {
            return ApkPolicyResult.Rejected("APK size mismatch: expected $expectedSizeBytes, got ${apkFile.length()}")
        }
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16 * 1024)
        var total = 0L
        FileInputStream(apkFile).use { stream ->
            while (true) {
                checkActive()
                val read = stream.read(buf)
                if (read == -1) break
                total += read
                if (total > expectedSizeBytes) return ApkPolicyResult.Rejected("APK exceeds expected size $expectedSizeBytes")
                digest.update(buf, 0, read)
            }
        }
        if (total != expectedSizeBytes) return ApkPolicyResult.Rejected("APK size mismatch after read")
        val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
        return if (actualSha == expectedSha256.lowercase()) ApkPolicyResult.Allowed
        else ApkPolicyResult.Rejected("APK SHA-256 mismatch")
    }

    private fun normalizeHexSet(digests: Set<String>): Set<String>? {
        if (digests.isEmpty()) return null
        val out = LinkedHashSet<String>(digests.size)
        for (item in digests) {
            if (!SHA256_ANY_CASE.matches(item)) return null
            out.add(item.lowercase())
        }
        return out
    }
}
