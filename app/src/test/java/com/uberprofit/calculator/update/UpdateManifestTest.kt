package com.uberprofit.calculator.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateManifestTest {

    private val validUrl = "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0.2/danub-v1.0.2.apk"
    private val validSha = "A".repeat(64)

    private fun manifestJson(
        versionCode: Any? = 12,
        versionName: Any? = "1.0.2",
        apkUrl: Any? = validUrl,
        sha256: Any? = validSha,
        sizeBytes: Any? = 1024,
        releaseNotes: Any? = "Bug fixes & speed < 2x faster"
    ): String {
        val entries = listOfNotNull(
            versionCode?.let { "\"versionCode\": $it" },
            versionName?.let { "\"versionName\": ${if (it is String) "\"$it\"" else it}" },
            apkUrl?.let { "\"apkUrl\": ${if (it is String) "\"$it\"" else it}" },
            sha256?.let { "\"sha256\": ${if (it is String) "\"$it\"" else it}" },
            sizeBytes?.let { "\"sizeBytes\": $it" },
            releaseNotes?.let { "\"releaseNotes\": ${if (it is String) "\"$it\"" else it}" }
        )
        return "{${entries.joinToString(",")}}"
    }

    @Test
    fun returnsUpdateAvailableAtValidBoundariesAndNormalizesSha() {
        val maxSize = UpdateManifest.MAX_APK_SIZE_BYTES
        val resMax = UpdateManifest.fromJson(manifestJson(sizeBytes = maxSize), currentVersionCode = 11L)
        assertTrue(resMax is UpdateManifestResult.UpdateAvailable)
        val manifest = (resMax as UpdateManifestResult.UpdateAvailable).manifest
        assertEquals(12L, manifest.versionCode)
        assertEquals("1.0.2", manifest.versionName)
        assertEquals(validUrl, manifest.apkUrl)
        assertEquals("a".repeat(64), manifest.sha256)
        assertEquals(maxSize, manifest.sizeBytes)

        assertTrue(UpdateManifest.fromJson(manifestJson(sizeBytes = 1), 11L) is UpdateManifestResult.UpdateAvailable)
    }

    @Test
    fun returnsNoUpdateForSameOrOlderValidManifest() {
        assertEquals(
            UpdateManifestResult.NoUpdate(12L, 12L),
            UpdateManifest.fromJson(manifestJson(versionCode = 12), currentVersionCode = 12L)
        )
        assertEquals(
            UpdateManifestResult.NoUpdate(15L, 12L),
            UpdateManifest.fromJson(manifestJson(versionCode = 12), currentVersionCode = 15L)
        )
    }

    @Test
    fun rejectsDecimalOrWrongTypeVersionCodeAndSizeBytesWithoutTruncation() {
        val badCases = listOf(
            manifestJson(versionCode = 12.9),
            manifestJson(versionCode = 12.0),
            manifestJson(versionCode = "\"12\""),
            manifestJson(versionCode = 0),
            manifestJson(versionCode = -1),
            manifestJson(sizeBytes = 1024.5),
            manifestJson(sizeBytes = "\"1024\""),
            manifestJson(sizeBytes = 0),
            manifestJson(sizeBytes = -5),
            manifestJson(sizeBytes = UpdateManifest.MAX_APK_SIZE_BYTES + 1L)
        )
        badCases.forEach { assertTrue("Expected invalid: $it", UpdateManifest.fromJson(it, 1L) is UpdateManifestResult.Invalid) }
    }

    @Test
    fun rejectsMissingFieldsMalformedJsonOversizedAndUnsafeControlChars() {
        val oversized = manifestJson(releaseNotes = "x".repeat(UpdateManifest.MAX_METADATA_BYTES + 1))
        val badCases = listOf(
            "",
            "not json",
            "${manifestJson()} trailing",
            oversized,
            manifestJson(versionCode = null),
            manifestJson(versionName = "   "),
            manifestJson(sha256 = "a".repeat(63)),
            manifestJson(sha256 = "g".repeat(64)),
            manifestJson(apkUrl = "https://evil.com/danub.apk"),
            manifestJson(releaseNotes = "bad\\u0000note"),
            manifestJson(releaseNotes = "bad\\u0007note")
        )
        badCases.forEach { assertTrue("Expected invalid: $it", UpdateManifest.fromJson(it, 1L) is UpdateManifestResult.Invalid) }
        assertTrue(UpdateManifest.fromJson(manifestJson(versionCode = 1, sha256 = "bad"), 99L) is UpdateManifestResult.Invalid)
    }

    @Test
    fun rejectsDuplicateTopLevelFieldsRegardlessOfOrdering() {
        val baseTail = "\"versionName\":\"1.0.2\",\"sha256\":\"$validSha\",\"sizeBytes\":1024,\"releaseNotes\":\"ok\""
        val dupCases = listOf(
            "{\"versionCode\":10,\"versionCode\":20,\"apkUrl\":\"$validUrl\",$baseTail}",
            "{\"versionCode\":20,\"versionCode\":10,\"apkUrl\":\"$validUrl\",$baseTail}",
            "{\"versionCode\":20,\"apkUrl\":\"https://evil.com/x.apk\",\"apkUrl\":\"$validUrl\",$baseTail}",
            "{\"versionCode\":20,\"apkUrl\":\"$validUrl\",\"apkUrl\":\"https://evil.com/x.apk\",$baseTail}",
            "{\"versionCode\":20,\"apkUrl\":\"$validUrl\",\"sha256\":\"${"b".repeat(64)}\",$baseTail}",
            "{\"versionCode\":20,\"apkUrl\":\"$validUrl\",\"sizeBytes\":2048,$baseTail}"
        )
        dupCases.forEach {
            assertTrue("Expected duplicate-key rejection: $it", UpdateManifest.fromJson(it, 15L) is UpdateManifestResult.Invalid)
        }
    }

    @Test
    fun acceptsLiteralReleaseNotesIncludingAngleBracketsAndMarkupStrings() {
        val literalCases = listOf(
            "Fixed List<String> crash in parser" to "Fixed List<String> crash in parser",
            "Press <Enter> to continue" to "Press <Enter> to continue",
            "Compare x<y and y>z" to "Compare x<y and y>z",
            "a<b\\nmore\\nc>d" to "a<b\nmore\nc>d",
            "Contact: <Jaime Rodriguez>" to "Contact: <Jaime Rodriguez>",
            "<script>alert(1)</script>" to "<script>alert(1)</script>",
            "javascript:alert(1)" to "javascript:alert(1)"
        )
        literalCases.forEach { (jsonNotes, expected) ->
            val res = UpdateManifest.fromJson(manifestJson(releaseNotes = jsonNotes), 1L)
            assertTrue("Expected valid literal notes: $jsonNotes", res is UpdateManifestResult.UpdateAvailable)
            assertEquals(expected, (res as UpdateManifestResult.UpdateAvailable).manifest.releaseNotes)
        }
    }
}
