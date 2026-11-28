package com.uberprofit.calculator.update

import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class UpdateDownloaderTest {
    @get:Rule val tempFolder = TemporaryFolder()
    private val apkUrl = "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0.2/danub-v1.0.2.apk"
    private val cdnApkUrl = "https://release-assets.githubusercontent.com/assets/danub.apk?X-Amz-Signature=sig1"
    private val metaPinned = "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0.2/update.json"
    private val cdnMetaUrl = "https://release-assets.githubusercontent.com/assets/update.json?X-Amz-Signature=sig2"

    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun manifestFor(b: ByteArray, sha: String = sha256(b)) = UpdateManifest(12L, "1.0.2", apkUrl, sha, b.size.toLong(), "Notes")
    private fun manifestJson(b: ByteArray) = """{"versionCode":12,"versionName":"1.0.2","apkUrl":"$apkUrl","sha256":"${sha256(b)}","sizeBytes":${b.size},"releaseNotes":"Notes"}"""
    private fun client(h: (Interceptor.Chain) -> Response) = OkHttpClient.Builder().addInterceptor(h).build()
    private fun resp(c: Interceptor.Chain, code: Int, body: ResponseBody? = "".toResponseBody(), loc: String? = null) =
        Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).code(code).message("HTTP $code").apply { if (loc != null) header("Location", loc) }.body(body).build()
    private fun unknownLenBody(bytes: ByteArray) = object : ResponseBody() {
        override fun contentType() = null; override fun contentLength() = -1L; override fun source() = Buffer().write(bytes)
    }
    private fun blockingBody(len: Long, enteredRead: CountDownLatch, closedLatch: CountDownLatch) = object : ResponseBody() {
        override fun contentType() = null; override fun contentLength() = len
        override fun source() = object : ForwardingSource(Buffer()) {
            override fun read(sink: Buffer, byteCount: Long): Long {
                enteredRead.countDown()
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12)
                while (closedLatch.count > 0L) {
                    val left = deadline - System.nanoTime(); if (left <= 0L) break
                    try { closedLatch.await(left, TimeUnit.NANOSECONDS) } catch (_: InterruptedException) {}
                }
                throw IOException("closed")
            }
            override fun close() { closedLatch.countDown(); super.close() }
        }.buffer()
    }

    @Test fun disablesAutoRedirectsAndValidatesRedirectBeforeRequest() = runBlocking {
        val seen = mutableListOf<String>()
        val d = UpdateDownloader(client { c -> seen += c.request().url.toString(); resp(c, 302, loc = "https://evil.com/evil.apk") })
        assertFalse(d.httpClient.followRedirects); assertFalse(d.httpClient.followSslRedirects)
        val dir = tempFolder.newFolder("u1").apply { resolve("keep.txt").writeText("keep") }
        assertTrue(runCatching { d.download(manifestFor("abc".toByteArray()), dir) }.exceptionOrNull() is IOException)
        assertTrue(runCatching { UpdateDownloader(client { resp(it, 302) }).fetchManifest(1L) }.exceptionOrNull() is IOException)
        assertEquals(listOf(apkUrl), seen); assertEquals(listOf("keep.txt"), dir.list()?.toList())
    }

    @Test fun fetchesManifestThroughRedirectsHandlesNoUpdate404AndHttpErrors() = runBlocking {
        val apkBytes = "valid-apk".toByteArray(); val seen = mutableListOf<String>()
        val d = UpdateDownloader(client { c ->
            val u = c.request().url.toString(); seen += u; assertNull(c.request().header("Authorization"))
            when (u) {
                UpdateUrlPolicy.METADATA_URL -> resp(c, 302, loc = metaPinned)
                metaPinned -> resp(c, 302, loc = cdnMetaUrl)
                cdnMetaUrl -> resp(c, 200, manifestJson(apkBytes).toResponseBody("application/json".toMediaType()))
                else -> error("Unexpected $u")
            }
        })
        assertTrue(d.fetchManifest(10L) is UpdateFetchResult.UpdateAvailable); assertTrue(d.fetchManifest(12L) is UpdateFetchResult.NoUpdate)
        assertEquals(listOf(UpdateUrlPolicy.METADATA_URL, metaPinned, cdnMetaUrl), seen.take(3))
        assertTrue(UpdateDownloader(client { resp(it, 404) }).fetchManifest(10L) is UpdateFetchResult.Unavailable)
        assertTrue(runCatching { UpdateDownloader(client { resp(it, 500) }).fetchManifest(10L) }.exceptionOrNull() is IOException)
    }

    @Test fun abortsUnknownLengthMetadataOverflowLoopsAndMaxHops() = runBlocking {
        assertTrue(runCatching { UpdateDownloader(client { resp(it, 200, unknownLenBody(ByteArray(UpdateManifest.MAX_METADATA_BYTES + 10) { 97 })) }).fetchManifest(1L) }.exceptionOrNull() is IOException)
        var hops = 0
        assertTrue(runCatching { UpdateDownloader(client { hops++; resp(it, 302, loc = if (hops % 2 == 1) metaPinned else UpdateUrlPolicy.METADATA_URL) }).fetchManifest(1L) }.exceptionOrNull() is IOException)
        assertEquals(2, hops)
        var count = 0
        assertTrue(runCatching { UpdateDownloader(client { count++; resp(it, 302, loc = "https://github.com/jaimedrodriguezf-netizen/Danub/releases/download/v1.0.$count/update.json") }).fetchManifest(1L) }.exceptionOrNull() is IOException)
        assertEquals(6, count)
    }

    @Test fun downloadsValidApkWithProgressAndSupportsConcurrentDownloads() = runBlocking {
        val payload = ByteArray(32 * 1024) { (it % 251).toByte() }
        val d = UpdateDownloader(client { c ->
            when (c.request().url.toString()) {
                apkUrl -> resp(c, 302, loc = cdnApkUrl)
                cdnApkUrl -> resp(c, 200, payload.toResponseBody("application/octet-stream".toMediaType()))
                else -> error("Unexpected")
            }
        })
        val dir = tempFolder.newFolder("u2"); val progress = mutableListOf<Pair<Long, Long>>()
        val d1 = async { d.download(manifestFor(payload), dir) { r, t -> synchronized(progress) { progress += r to t } } }
        val d2 = async { d.download(manifestFor(payload), dir) }
        val f1 = d1.await(); val f2 = d2.await()
        assertFalse(f1.name.endsWith(".part")); assertArrayEquals(payload, f1.readBytes()); assertArrayEquals(payload, f2.readBytes())
        assertEquals(payload.size.toLong() to payload.size.toLong(), progress.last())
        assertTrue(dir.listFiles()?.none { it.name.endsWith(".part") } == true)
    }

    @Test fun rejectsUnsafeManifestAndIntegrityMismatchesPreservingExistingFiles() = runBlocking {
        var reqs = 0; val payload = "correct-apk".toByteArray()
        val dir = tempFolder.newFolder("u3").apply { resolve("existing.apk").writeText("keep") }
        val bad = UpdateManifest(12L, "1.0.2", "https://evil.com/x.apk", sha256(payload), payload.size.toLong(), "ok")
        assertTrue(runCatching { UpdateDownloader(client { reqs++; resp(it, 200) }).download(bad, dir) }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(0, reqs)
        assertTrue(runCatching { UpdateDownloader(client { resp(it, 200, payload.toResponseBody()) }).download(manifestFor(payload, "b".repeat(64)), dir) }.exceptionOrNull() is IOException)
        assertTrue(runCatching { UpdateDownloader(client { resp(it, 200, unknownLenBody(ByteArray(payload.size + 50) { 1 })) }).download(manifestFor(payload), dir) }.exceptionOrNull() is IOException)
        assertTrue(runCatching { UpdateDownloader(client { resp(it, 200, "short".toByteArray().toResponseBody()) }).download(manifestFor(payload), dir) }.exceptionOrNull() is IOException)
        assertEquals("keep", dir.resolve("existing.apk").readText()); assertEquals(listOf("existing.apk"), dir.list()?.toList())
    }

    @Test fun cancelsBlockingApkAndMetadataStreamsAndCleansOwnPartFile() = runBlocking {
        val dir = tempFolder.newFolder("u4").apply { resolve("keep.txt").writeText("keep") }
        val payload = ByteArray(1024) { 7 }
        val apkEntered = CountDownLatch(1); val apkClosed = CountDownLatch(1)
        val apkJob = launch(Dispatchers.Default) { UpdateDownloader(client { resp(it, 200, blockingBody(payload.size.toLong(), apkEntered, apkClosed)) }).download(manifestFor(payload), dir) }
        assertTrue(apkEntered.await(3, TimeUnit.SECONDS)); delay(100)
        val apkT0 = System.nanoTime(); apkJob.cancelAndJoin()
        val apkMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - apkT0)
        assertTrue("APK cancel took ${apkMs}ms", apkMs < 2000L)
        assertEquals(0L, apkClosed.count); assertTrue(apkJob.isCancelled); assertEquals(listOf("keep.txt"), dir.list()?.toList())

        val metaEntered = CountDownLatch(1); val metaClosed = CountDownLatch(1)
        val metaJob = launch(Dispatchers.Default) { UpdateDownloader(client { resp(it, 200, blockingBody(-1L, metaEntered, metaClosed)) }).fetchManifest(1L) }
        assertTrue(metaEntered.await(3, TimeUnit.SECONDS)); delay(100)
        val metaT0 = System.nanoTime(); metaJob.cancelAndJoin()
        val metaMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - metaT0)
        assertTrue("Metadata cancel took ${metaMs}ms", metaMs < 2000L)
        assertEquals(0L, metaClosed.count); assertTrue(metaJob.isCancelled)
        println("APK_CANCEL_MS=$apkMs META_CANCEL_MS=$metaMs")
    }
}
