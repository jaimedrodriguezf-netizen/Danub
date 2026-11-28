package com.uberprofit.calculator.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

class UpdateApkPolicyTest {
    @get:Rule val tempFolder = TemporaryFolder()
    private val pkg = "com.uberprofit.calculator"
    private val apkUrl = "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0.2/danub-v1.0.2.apk"
    private val certA = "cert-identity-a".toByteArray()
    private val certB = "cert-identity-b".toByteArray()
    private val shaA = sha256(certA)
    private val shaB = sha256(certB)

    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun manifest(code: Long = 12L, name: String = "1.0.2", url: String = apkUrl, sha: String = "a".repeat(64)) =
        UpdateManifest(code, name, url, sha, 64L, "Release notes")
    private fun installed(pkgName: String = pkg, code: Long = 10L, signers: Set<String> = setOf(shaA)) =
        InstalledAppMetadata(pkgName, code, signers)
    private fun downloaded(pkgName: String? = pkg, code: Long = 12L, name: String? = "1.0.2", signers: Set<String> = setOf(shaA)) =
        DownloadedApkMetadata(pkgName, code, name, signers)

    @Test
    fun allowsPersonalSingleSignerAndExactMultiSignerUpdate() {
        assertEquals(ApkPolicyResult.Allowed, UpdateApkPolicy.evaluateMetadata(pkg, manifest(), installed(), downloaded()))
        assertEquals(
            ApkPolicyResult.Allowed,
            UpdateApkPolicy.evaluateMetadata(pkg, manifest(), installed(signers = setOf(shaA, shaB)), downloaded(signers = setOf(shaB, shaA)))
        )
    }

    @Test
    fun rejectsMissingArchiveEmptySignersMismatchedPackageAndVersionRules() {
        val cases = listOf(
            "missing archive" to UpdateApkPolicy.evaluateMetadata(pkg, manifest(), installed(), null),
            "empty installed signers" to UpdateApkPolicy.evaluateMetadata(pkg, manifest(), installed(signers = emptySet()), downloaded()),
            "empty downloaded signers" to UpdateApkPolicy.evaluateMetadata(pkg, manifest(), installed(), downloaded(signers = emptySet())),
            "invalid digest hex" to UpdateApkPolicy.evaluateMetadata(pkg, manifest(), installed(), downloaded(signers = setOf("not-hex"))),
            "wrong installed pkg" to UpdateApkPolicy.evaluateMetadata(pkg, manifest(), installed(pkgName = "com.other"), downloaded()),
            "wrong archive pkg" to UpdateApkPolicy.evaluateMetadata(pkg, manifest(), installed(), downloaded(pkgName = "com.other")),
            "null archive pkg" to UpdateApkPolicy.evaluateMetadata(pkg, manifest(), installed(), downloaded(pkgName = null)),
            "manifest code mismatch" to UpdateApkPolicy.evaluateMetadata(pkg, manifest(code = 13L), installed(), downloaded(code = 12L)),
            "manifest name mismatch" to UpdateApkPolicy.evaluateMetadata(pkg, manifest(name = "1.0.3"), installed(), downloaded(name = "1.0.2")),
            "null archive name" to UpdateApkPolicy.evaluateMetadata(pkg, manifest(), installed(), downloaded(name = null)),
            "same versionCode" to UpdateApkPolicy.evaluateMetadata(pkg, manifest(code = 10L), installed(code = 10L), downloaded(code = 10L)),
            "downgrade versionCode" to UpdateApkPolicy.evaluateMetadata(pkg, manifest(code = 9L), installed(code = 10L), downloaded(code = 9L)),
            "unsafe manifest url" to UpdateApkPolicy.evaluateMetadata(pkg, manifest(url = "https://evil.com/a.apk"), installed(), downloaded())
        )
        cases.forEach { (label, result) -> assertTrue("Expected Rejected for $label: $result", result is ApkPolicyResult.Rejected) }
    }

    @Test
    fun rejectsDifferentSignerSetsIntersectionAndApi28RotatedOldKey() {
        assertTrue(UpdateApkPolicy.evaluateMetadata(pkg, manifest(), installed(signers = setOf(shaA)), downloaded(signers = setOf(shaA, shaB))) is ApkPolicyResult.Rejected)
        assertTrue(UpdateApkPolicy.evaluateMetadata(pkg, manifest(), installed(signers = setOf(shaA, shaB)), downloaded(signers = setOf(shaA))) is ApkPolicyResult.Rejected)
        assertTrue(UpdateApkPolicy.evaluateMetadata(pkg, manifest(), installed(signers = setOf(shaA)), downloaded(signers = setOf(shaB))) is ApkPolicyResult.Rejected)

        val rotatedCurrent = UpdateApkPolicy.selectCurrentSignersApi28(false, listOf(certB), listOf(certA, certB))
        assertEquals(setOf(shaB), rotatedCurrent)
        assertTrue(UpdateApkPolicy.evaluateMetadata(pkg, manifest(), installed(signers = setOf(shaA)), downloaded(signers = rotatedCurrent)) is ApkPolicyResult.Rejected)
        assertEquals(setOf(shaA, shaB), UpdateApkPolicy.selectCurrentSignersApi28(true, listOf(certA, certB), null))
        assertTrue(UpdateApkPolicy.selectCurrentSignersApi28(false, listOf(certA, null), null).isEmpty())
    }

    @Test
    fun validatesRegularApkInUpdatesDirAndRejectsEscapesSymlinksAndDigestMismatch() {
        val cacheDir = tempFolder.newFolder("cache")
        val updatesDir = File(cacheDir, UpdateApkPolicy.UPDATES_DIR_NAME).apply { mkdirs() }
        val payload = "danub-apk-bytes".toByteArray()
        val digest = sha256(payload)
        val goodApk = File(updatesDir, "danub-v12.apk").apply { writeBytes(payload) }

        assertEquals(ApkPolicyResult.Allowed, UpdateApkPolicy.validateApkFileLocation(goodApk, updatesDir))
        assertEquals(ApkPolicyResult.Allowed, UpdateApkPolicy.verifyApkBytesAndSha256(goodApk, payload.size.toLong(), digest))

        val wrongExt = File(updatesDir, "danub-v12.part").apply { writeBytes(payload) }
        val escaped = File(cacheDir, "evil.apk").apply { writeBytes(payload) }
        val dotDotEscape = File(updatesDir, "../evil.apk")
        val siblingApk = File(cacheDir, "updates_evil/evil.apk").apply { parentFile?.mkdirs(); writeBytes(payload) }
        val symlinkApk = File(updatesDir, "link.apk").also { Files.createSymbolicLink(it.toPath(), goodApk.toPath()) }

        listOf(wrongExt, escaped, dotDotEscape, siblingApk, symlinkApk, updatesDir).forEach {
            assertTrue("Expected Rejected path: $it", UpdateApkPolicy.validateApkFileLocation(it, updatesDir) is ApkPolicyResult.Rejected)
        }
        assertTrue(UpdateApkPolicy.verifyApkBytesAndSha256(goodApk, payload.size.toLong() + 1L, digest) is ApkPolicyResult.Rejected)
        assertTrue(UpdateApkPolicy.verifyApkBytesAndSha256(goodApk, payload.size.toLong(), "b".repeat(64)) is ApkPolicyResult.Rejected)
    }
}
