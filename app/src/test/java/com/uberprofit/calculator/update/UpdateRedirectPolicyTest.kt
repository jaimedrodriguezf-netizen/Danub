package com.uberprofit.calculator.update

import org.junit.Assert.*
import org.junit.Test

class UpdateRedirectPolicyTest {
    private val metaInitial = UpdateUrlPolicy.METADATA_URL
    private val metaPinned = "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0.2/update.json"
    private val apkPinned = "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0.2/danub-v1.0.2.apk"
    private val cdnSigned = "https://release-assets.githubusercontent.com/assets/asset.apk?X-Amz-Signature=abc123"

    @Test
    fun validatesInitialAndAllowedRedirectChains() {
        assertEquals(UrlValidationResult.Valid(metaInitial), UpdateRedirectPolicy.validateInitialUrl(metaInitial, UpdateTargetKind.METADATA))
        assertEquals(UrlValidationResult.Valid(apkPinned), UpdateRedirectPolicy.validateInitialUrl(apkPinned, UpdateTargetKind.APK))
        assertTrue(UpdateRedirectPolicy.validateInitialUrl(metaPinned, UpdateTargetKind.METADATA) is UrlValidationResult.Invalid)
        assertTrue(UpdateRedirectPolicy.validateInitialUrl(cdnSigned, UpdateTargetKind.APK) is UrlValidationResult.Invalid)
        assertEquals(UrlValidationResult.Valid(metaPinned), UpdateRedirectPolicy.validateRedirectTarget(metaInitial, "/jaimedrodriguezf-netizen/Danub/releases/download/v1.0.2/update.json", UpdateTargetKind.METADATA))
        assertEquals(UrlValidationResult.Valid(cdnSigned), UpdateRedirectPolicy.validateRedirectTarget(metaPinned, cdnSigned, UpdateTargetKind.METADATA))
        assertEquals(UrlValidationResult.Valid(cdnSigned), UpdateRedirectPolicy.validateRedirectTarget(apkPinned, cdnSigned, UpdateTargetKind.APK))
    }

    @Test
    fun rejectsUnsafeRedirectsAndOnlyPermitsQueryOnCdn() {
        listOf(
            null, "", " ", "http://release-assets.githubusercontent.com/a/b", "https://evil.com/danub.apk",
            "https://objects.githubusercontent.com/a/b", "https://release-assets.githubusercontent.com.evil.com/a/b",
            "//evil.com/danub.apk", "https://user:pass@release-assets.githubusercontent.com/a/b",
            "https://release-assets.githubusercontent.com:8443/a/b", "https://release-assets.githubusercontent.com:443/a/b",
            "https://release-assets.githubusercontent.com/a/b#frag", "https://release-assets.githubusercontent.com/../a/b",
            "https://release-assets.githubusercontent.com/%2e%2e/a/b",
            "https://github.com/other/Danub/releases/download/v1.0.2/danub.apk",
            "https://github.com/jaimedrodriguezf-netizen/Other/releases/download/v1.0.2/danub.apk",
            "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0.2/danub.apk?sig=1",
            "https://github.com/jaimedrodriguezf-netizen/Danub/releases/latest/download/danub.apk"
        ).forEach { assertTrue("Expected invalid: $it", UpdateRedirectPolicy.validateRedirectTarget(apkPinned, it, UpdateTargetKind.APK) is UrlValidationResult.Invalid) }
        assertTrue(UpdateRedirectPolicy.validateRedirectTarget(metaInitial, "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0.2/other.json", UpdateTargetKind.METADATA) is UrlValidationResult.Invalid)
        assertTrue(UpdateRedirectPolicy.validateRedirectTarget(metaInitial, "$metaPinned?q=1", UpdateTargetKind.METADATA) is UrlValidationResult.Invalid)
    }
}
