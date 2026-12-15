package com.uberprofit.calculator.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateUrlPolicyTest {

    @Test
    fun acceptsValidDanubReleaseApkAndMetadataUrls() {
        val url = "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0.2/danub-v1.0.2+debug.apk"
        val result = UpdateUrlPolicy.validateApkUrl(url)
        assertEquals(UrlValidationResult.Valid(url), result)
        assertEquals(
            UrlValidationResult.Valid(UpdateUrlPolicy.METADATA_URL),
            UpdateUrlPolicy.validateMetadataUrl(UpdateUrlPolicy.METADATA_URL)
        )
    }

    @Test
    fun metadataUsesTheStableUpdateLatestChannelInsteadOfLatestStableRelease() {
        assertTrue(
            "Metadata must come from the dedicated update-latest channel so prerelease builds can update too",
            UpdateUrlPolicy.METADATA_URL.endsWith("/releases/download/update-latest/update.json")
        )
        assertTrue(
            "The /releases/latest route is reserved for the latest stable release and is not the metadata channel",
            UpdateUrlPolicy.validateMetadataUrl(
                "https://github.com/jaimedrodriguezf-netizen/Danub/releases/latest/download/update.json"
            ) is UrlValidationResult.Invalid
        )
    }

    @Test
    fun rejectsNonHttpsAndForeignHostsOwnersRepos() {
        val badUrls = listOf(
            "http://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0/danub.apk",
            "https://evil.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0/danub.apk",
            "https://github.com.evil.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0/danub.apk",
            "https://raw.githubusercontent.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0/danub.apk",
            "https://github.com/other-owner/Danub/releases/download/v1.0/danub.apk",
            "https://github.com/jaimedrodriguezf-netizen/OtherRepo/releases/download/v1.0/danub.apk",
            "https://github.com/jaimedrodriguezf-netizen/Danub/releases/latest/download/danub.apk",
            "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0/danub.zip"
        )
        badUrls.forEach { assertTrue("Expected invalid: $it", UpdateUrlPolicy.validateApkUrl(it) is UrlValidationResult.Invalid) }
    }

    @Test
    fun rejectsCredentialsPortsQueryAndFragment() {
        val badUrls = listOf(
            "https://user:pass@github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0/danub.apk",
            "https://github.com@evil.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0/danub.apk",
            "https://github.com:8443/jaimedrodriguezf-netizen/Danub/releases/download/v1.0/danub.apk",
            "https://github.com:443/jaimedrodriguezf-netizen/Danub/releases/download/v1.0/danub.apk",
            "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0/danub.apk?token=1",
            "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0/danub.apk?",
            "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0/danub.apk#frag",
            "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0/danub.apk#"
        )
        badUrls.forEach { assertTrue("Expected invalid: $it", UpdateUrlPolicy.validateApkUrl(it) is UrlValidationResult.Invalid) }
    }

    @Test
    fun rejectsTraversalDotSegmentsAndMalformedPaths() {
        val badUrls = listOf(
            "",
            " https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0/danub.apk",
            "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/../download/v1.0/danub.apk",
            "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/%2e%2e/danub.apk",
            "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/.%2e/danub.apk",
            "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0/%2e%2e%2fdanub.apk",
            "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0/..apk",
            "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0/.apk",
            "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0\\danub.apk",
            "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0/%5cdanub.apk",
            "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0/extra/danub.apk"
        )
        badUrls.forEach { assertTrue("Expected invalid: $it", UpdateUrlPolicy.validateApkUrl(it) is UrlValidationResult.Invalid) }
    }
}
