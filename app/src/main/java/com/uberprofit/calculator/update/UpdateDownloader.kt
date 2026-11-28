package com.uberprofit.calculator.update

import kotlinx.coroutines.*
import okhttp3.*
import java.io.*
import java.nio.file.*
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.*

sealed interface UpdateFetchResult {
    data class UpdateAvailable(val manifest: UpdateManifest) : UpdateFetchResult
    data class NoUpdate(val currentVersionCode: Long, val remoteVersionCode: Long) : UpdateFetchResult
    data class Unavailable(val reason: String) : UpdateFetchResult
    data class Invalid(val reason: String) : UpdateFetchResult
}

/**
 * Bounded HTTPS metadata/APK downloader on [ioDispatcher] (default [Dispatchers.IO]);
 * cancel via coroutine [Job.cancel] to abort requests/streams immediately. No install/signer bridge (T3b).
 */
class UpdateDownloader(
    client: OkHttpClient = defaultClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    internal val httpClient: OkHttpClient = client.newBuilder().followRedirects(false).followSslRedirects(false).build()

    suspend fun fetchManifest(currentVersionCode: Long): UpdateFetchResult {
        if (currentVersionCode < 0L) return UpdateFetchResult.Invalid("currentVersionCode must be non-negative")
        return withContext(ioDispatcher) {
            withCancellableResponse(UpdateUrlPolicy.METADATA_URL, UpdateTargetKind.METADATA) { resp ->
                if (resp.code == 404) return@withCancellableResponse UpdateFetchResult.Unavailable("No update metadata published (HTTP 404)")
                if (resp.code != 200) throw IOException("Unexpected HTTP ${resp.code} fetching metadata")
                val body = resp.body ?: throw IOException("Empty metadata response")
                if (body.contentLength() > UpdateManifest.MAX_METADATA_BYTES) throw IOException("Metadata exceeds ${UpdateManifest.MAX_METADATA_BYTES} bytes")
                when (val parsed = UpdateManifest.fromJson(readBoundedMetadata(body.byteStream()), currentVersionCode)) {
                    is UpdateManifestResult.UpdateAvailable -> UpdateFetchResult.UpdateAvailable(parsed.manifest)
                    is UpdateManifestResult.NoUpdate -> UpdateFetchResult.NoUpdate(parsed.currentVersionCode, parsed.remoteVersionCode)
                    is UpdateManifestResult.Invalid -> UpdateFetchResult.Invalid(parsed.reason)
                }
            }
        }
    }

    suspend fun download(manifest: UpdateManifest, updateDirectory: File, onProgress: (Long, Long) -> Unit = { _, _ -> }): File {
        val initialUrl = validateManifestForDownload(manifest)
        val expectedSha = manifest.sha256.lowercase(); val expectedBytes = manifest.sizeBytes
        return withContext(ioDispatcher) {
            if (!updateDirectory.exists() && !updateDirectory.mkdirs()) throw IOException("Failed to create update directory")
            if (!updateDirectory.isDirectory) throw IOException("Update path is not a directory")
            withCancellableResponse(initialUrl, UpdateTargetKind.APK) { resp ->
                if (resp.code != 200) throw IOException("Unexpected HTTP ${resp.code} downloading APK")
                val body = resp.body ?: throw IOException("Empty APK response")
                val len = body.contentLength()
                if (len > UpdateManifest.MAX_APK_SIZE_BYTES || (len >= 0L && len != expectedBytes)) {
                    throw IOException("APK Content-Length $len mismatches expected $expectedBytes bytes")
                }
                streamAndVerifyApk(body.byteStream(), updateDirectory, manifest.versionCode, expectedBytes, expectedSha, onProgress)
            }
        }
    }

    private suspend fun <T> withCancellableResponse(initialUrl: String, kind: UpdateTargetKind, block: suspend (Response) -> T): T = coroutineScope {
        val (call, response) = executeWithRedirects(initialUrl, kind)
        response.use { resp ->
            val outcome = AtomicReference<Result<T>?>(null)
            val readerJob = launch(ioDispatcher) {
                outcome.set(try {
                    coroutineContext.ensureActive()
                    Result.success(block(resp))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    if (!coroutineContext.isActive) throw CancellationException("Request cancelled", e)
                    Result.failure(e)
                } catch (t: Throwable) {
                    Result.failure(t)
                })
            }
            try {
                suspendCancellableCoroutine { cont ->
                    cont.invokeOnCancellation {
                        call.cancel()
                        runCatching { resp.close() }
                        readerJob.cancel()
                    }
                    readerJob.invokeOnCompletion { cause ->
                        if (cont.isActive) {
                            val res = outcome.get()
                            when {
                                cause != null -> cont.resumeWithException(cause)
                                res != null -> cont.resumeWith(res)
                                else -> cont.resumeWithException(CancellationException("Request cancelled"))
                            }
                        }
                    }
                }
            } finally {
                if (readerJob.isActive) {
                    call.cancel()
                    runCatching { resp.close() }
                    readerJob.cancel()
                }
            }
        }
    }

    private suspend fun executeWithRedirects(initialUrl: String, kind: UpdateTargetKind): Pair<Call, Response> {
        var currentUrl = (UpdateRedirectPolicy.validateInitialUrl(initialUrl, kind) as? UrlValidationResult.Valid)?.normalizedUrl
            ?: throw IOException("Rejected initial URL")
        val visited = mutableSetOf(currentUrl)
        for (hop in 0..UpdateRedirectPolicy.MAX_REDIRECTS) {
            coroutineContext.ensureActive()
            val call = httpClient.newCall(Request.Builder().url(currentUrl).get().build())
            val pendingResp = AtomicReference<Response?>(null)
            val response = suspendCancellableCoroutine<Response> { cont ->
                cont.invokeOnCancellation {
                    call.cancel()
                    pendingResp.getAndSet(null)?.let { runCatching { it.close() } }
                }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) { if (cont.isActive) cont.resumeWithException(e) }
                    override fun onResponse(call: Call, response: Response) {
                        pendingResp.set(response)
                        if (cont.isActive) {
                            cont.resume(response)
                            if (cont.isCancelled) pendingResp.getAndSet(null)?.let { runCatching { it.close() } }
                        } else {
                            pendingResp.getAndSet(null)?.let { runCatching { it.close() } }
                        }
                    }
                })
            }
            pendingResp.set(null)
            try {
                if (!response.isRedirect) return call to response
                val location = response.header("Location")
                response.close()
                if (hop == UpdateRedirectPolicy.MAX_REDIRECTS) throw IOException("Too many redirects (max ${UpdateRedirectPolicy.MAX_REDIRECTS})")
                val nextUrl = when (val res = UpdateRedirectPolicy.validateRedirectTarget(currentUrl, location, kind)) {
                    is UrlValidationResult.Valid -> res.normalizedUrl
                    is UrlValidationResult.Invalid -> throw IOException("Rejected redirect: ${res.reason}")
                }
                if (!visited.add(nextUrl)) throw IOException("Redirect loop detected")
                currentUrl = nextUrl
            } catch (t: Throwable) {
                runCatching { response.close() }
                throw t
            }
        }
        throw IOException("Too many redirects")
    }

    private suspend fun readBoundedMetadata(input: InputStream): String {
        val out = ByteArrayOutputStream(); val buf = ByteArray(8192); var total = 0
        input.use { stream ->
            while (true) {
                coroutineContext.ensureActive()
                val read = stream.read(buf, 0, minOf(buf.size, (UpdateManifest.MAX_METADATA_BYTES + 1) - total))
                if (read == -1) break
                total += read
                if (total > UpdateManifest.MAX_METADATA_BYTES) throw IOException("Metadata exceeds ${UpdateManifest.MAX_METADATA_BYTES} bytes")
                out.write(buf, 0, read)
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private suspend fun streamAndVerifyApk(
        input: InputStream, updateDirectory: File, versionCode: Long, expectedBytes: Long, expectedSha: String, onProgress: (Long, Long) -> Unit
    ): File {
        val partFile = File(updateDirectory, "danub-v$versionCode-${UUID.randomUUID()}.apk.part")
        val finalFile = File(updateDirectory, "danub-v$versionCode-${expectedSha.take(12)}.apk")
        var moved = false
        try {
            val digest = MessageDigest.getInstance("SHA-256"); var totalRead = 0L; val buf = ByteArray(16 * 1024)
            input.use { stream -> FileOutputStream(partFile).use { output ->
                while (true) {
                    coroutineContext.ensureActive()
                    val read = stream.read(buf); if (read == -1) break
                    val nextTotal = totalRead + read
                    if (nextTotal > expectedBytes) throw IOException("APK stream exceeds expected size $expectedBytes bytes")
                    digest.update(buf, 0, read); output.write(buf, 0, read); totalRead = nextTotal; onProgress(totalRead, expectedBytes)
                }
            } }
            coroutineContext.ensureActive()
            if (totalRead != expectedBytes) throw IOException("APK size mismatch: expected $expectedBytes, got $totalRead")
            if (digest.digest().joinToString("") { "%02x".format(it) } != expectedSha) throw IOException("APK SHA-256 mismatch")
            try { Files.move(partFile.toPath(), finalFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
            catch (_: AtomicMoveNotSupportedException) { Files.move(partFile.toPath(), finalFile.toPath(), StandardCopyOption.REPLACE_EXISTING) }
            moved = true; return finalFile
        } finally { if (!moved) partFile.delete() }
    }

    private fun validateManifestForDownload(manifest: UpdateManifest): String {
        require(manifest.versionCode > 0L) { "versionCode must be positive" }
        require(manifest.versionName.trim().isNotEmpty() && manifest.versionName.none { it.code < 0x20 || it.code == 0x7F }) { "Invalid versionName" }
        val urlRes = UpdateRedirectPolicy.validateInitialUrl(manifest.apkUrl, UpdateTargetKind.APK)
        require(urlRes is UrlValidationResult.Valid) { "Unsafe apkUrl" }
        require(SHA256_REGEX.matches(manifest.sha256)) { "Invalid sha256" }
        require(manifest.sizeBytes in 1L..UpdateManifest.MAX_APK_SIZE_BYTES) { "Invalid sizeBytes" }
        require(manifest.releaseNotes.none { (it.code < 0x20 && it != '\n' && it != '\r' && it != '\t') || it.code == 0x7F }) { "Unsafe releaseNotes" }
        return urlRes.normalizedUrl
    }

    companion object {
        private val SHA256_REGEX = Regex("^[0-9a-fA-F]{64}$")
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).callTimeout(300, TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false).build()
    }
}
