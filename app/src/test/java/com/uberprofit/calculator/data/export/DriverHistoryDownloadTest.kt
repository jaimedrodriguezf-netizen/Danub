package com.uberprofit.calculator.data.export

import com.uberprofit.calculator.data.remote.DriverHistoryClient
import com.uberprofit.calculator.data.remote.DriverHistoryDrainResult
import com.uberprofit.calculator.data.remote.DriverHistoryFailureClass
import com.uberprofit.calculator.data.remote.DriverHistoryOperation
import com.uberprofit.calculator.data.remote.DriverHistoryPostgrestCode
import com.uberprofit.calculator.data.remote.DriverHistorySession
import com.uberprofit.calculator.data.remote.DriverHistorySessionController
import com.uberprofit.calculator.data.remote.DriverHistorySessionStore
import com.uberprofit.calculator.data.remote.SupabaseConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.UnknownHostException
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipInputStream

/**
 * Deterministic, network-free tests for the in-app XLSX download seam (spec S1-S4, task T3).
 *
 * The seam always runs through the real session controller, the real private transport
 * (in-process interceptor, no socket) and the real workbook writer. Only the drain pass and the
 * user-picked destination are supplied by the caller, because the picker belongs to Android.
 */
class DriverHistoryDownloadTest {

    private val server = FakeRestServer()
    private val store = FakeSessionStore()
    private var cacheRoot: File? = null
    private var drainCalls = 0

    private val client: DriverHistoryClient by lazy {
        DriverHistoryClient(
            SupabaseConfig(supabaseUrl = PROJECT_URL, supabaseAnonKey = ANON_KEY),
            OkHttpClient.Builder().addInterceptor(server.interceptor).build()
        )
    }

    private val sessions: DriverHistorySessionController by lazy {
        DriverHistorySessionController(client, store)
    }

    private var drain: suspend () -> Result<DriverHistoryDrainResult> = {
        Result.success(DriverHistoryDrainResult.Completed(PROJECT_URL, "user-1", uploaded = 0, pending = 0))
    }

    @Before
    fun setUp() {
        cacheRoot = Files.createTempDirectory("driver-history-download").toFile()
    }

    @After
    fun tearDown() {
        cacheRoot?.deleteRecursively()
    }

    // ------------------------------------------------------------------
    // prepare
    // ------------------------------------------------------------------

    @Test
    fun `prepare writes the complete workbook into a private file and suggests an Excel name`() = runBlocking {
        signIn()
        server.offerRows += offerJson("o-01")
        server.completedRows += completedTripJson("c-01")

        val prepared = download().prepare().getOrElse { throw AssertionError(it) }

        assertEquals(PROJECT_URL, prepared.endpoint)
        assertEquals("user-1", prepared.ownerId)
        assertEquals(DriverHistoryExportSummary(offerCount = 1, completedTripCount = 1), prepared.summary)
        assertEquals(0, prepared.pendingUploads)
        assertTrue("private workbook is missing", prepared.file.isFile)
        assertTrue("private workbook is empty", prepared.file.length() > 0L)
        assertEquals(cacheRoot!!.resolve("exports"), prepared.file.parentFile)
        assertTrue(
            prepared.suggestedFileName,
            Regex("""Danub-Historial-\d{4}-\d{2}-\d{2}\.xlsx""").matches(prepared.suggestedFileName)
        )
        assertTrue(
            "workbook has no Excel parts: ${prepared.file.name}",
            workbookEntryNames(prepared.file.readBytes()).contains("xl/workbook.xml")
        )
    }

    @Test
    fun `prepare refuses when nobody is signed in and creates no workbook`() = runBlocking {
        val result = download().prepare()

        assertEquals(
            DriverHistoryDownloadException.Reason.NOT_SIGNED_IN,
            (result.exceptionOrNull() as DriverHistoryDownloadException).reason
        )
        assertEquals("no drain may run for a guest", 0, drainCalls)
        assertEquals(emptyList<HttpUrl>(), server.requests)
        assertTrue(preparedFiles().isEmpty())
    }

    @Test
    fun `prepare reports how many queued captures the flush could not upload`() = runBlocking {
        signIn()
        server.offerRows += offerJson("o-01")
        drain = {
            Result.success(DriverHistoryDrainResult.Completed(PROJECT_URL, "user-1", uploaded = 2, pending = 3))
        }

        val prepared = download().prepare().getOrElse { throw AssertionError(it) }

        assertEquals(3, prepared.pendingUploads)
        assertEquals(1, drainCalls)
    }

    @Test
    fun `prepare exports but marks pending uploads unconfirmed when the flush fails`() = runBlocking {
        signIn()
        server.offerRows += offerJson("o-01")
        drain = { Result.failure(IOException("offline")) }

        val prepared = download().prepare().getOrElse { throw AssertionError(it) }

        assertNull("an unconfirmed flush must not claim everything was uploaded", prepared.pendingUploads)
        assertTrue(prepared.file.isFile)
    }

    @Test
    fun `prepare treats a drain that is still running as unconfirmed pending uploads`() = runBlocking {
        signIn()
        server.offerRows += offerJson("o-01")
        drain = {
            Result.success(DriverHistoryDrainResult.AlreadyRunning(PROJECT_URL, "user-1"))
        }

        val prepared = download().prepare().getOrElse { throw AssertionError(it) }

        assertNull(prepared.pendingUploads)
    }

    @Test
    fun `prepare leaves no workbook behind when the private read fails`() = runBlocking {
        signIn()
        server.offerRows += offerJson("o-01")
        server.failOffersPage = true

        val result = download().prepare()

        assertEquals(
            DriverHistoryDownloadException.Reason.EXPORT_FAILED,
            (result.exceptionOrNull() as DriverHistoryDownloadException).reason
        )
        assertTrue("a failed export must not leave a workbook", preparedFiles().isEmpty())
    }

    @Test
    fun `prepare never echoes credentials or workbook content in its failure`() = runBlocking {
        signIn()
        server.offerRows += offerJson("o-01")
        server.failOffersPage = true

        val failure = download().prepare().exceptionOrNull()!!.stackTraceToString()

        assertFalse(failure, failure.contains(PASSWORD))
        assertFalse(failure, failure.contains(ACCESS_TOKEN))
    }

    // ------------------------------------------------------------------
    // deliver
    // ------------------------------------------------------------------

    @Test
    fun `deliver writes the prepared workbook into the picked destination once and cleans the cache`() = runBlocking {
        signIn()
        server.offerRows += offerJson("o-01")
        val prepared = download().prepare().getOrThrow()
        val writes = AtomicInteger()
        var deliveredBytes: ByteArray? = null

        val result = download().deliver(prepared) { file ->
            writes.incrementAndGet()
            deliveredBytes = file.readBytes()
            Result.success(Unit)
        }

        val summary = result.getOrElse { throw AssertionError(it) }
        assertEquals(DriverHistoryExportSummary(offerCount = 1, completedTripCount = 0), summary)
        assertEquals(1, writes.get())
        assertTrue(workbookEntryNames(deliveredBytes!!).contains("xl/workbook.xml"))
        assertTrue("private file must not survive a successful save", !prepared.file.exists())
        assertTrue(preparedFiles().isEmpty())
    }

    @Test
    fun `deliver refuses another account's workbook after an account switch`() = runBlocking {
        signIn()
        server.offerRows += offerJson("o-01")
        val prepared = download().prepare().getOrThrow()

        sessions.signOut().getOrThrow()
        signIn(userId = "user-2", email = "other@example.com")
        val writes = AtomicInteger()

        val result = download().deliver(prepared) {
            writes.incrementAndGet()
            Result.success(Unit)
        }

        assertEquals(
            DriverHistoryDownloadException.Reason.OWNER_CHANGED,
            (result.exceptionOrNull() as DriverHistoryDownloadException).reason
        )
        assertEquals("another account must never receive the previous workbook", 0, writes.get())
        assertFalse(prepared.file.exists())
        assertTrue(preparedFiles().isEmpty())
    }

    @Test
    fun `deliver refuses the prepared workbook after the driver signs out`() = runBlocking {
        signIn()
        server.offerRows += offerJson("o-01")
        val prepared = download().prepare().getOrThrow()
        sessions.signOut().getOrThrow()
        val writes = AtomicInteger()

        val result = download().deliver(prepared) {
            writes.incrementAndGet()
            Result.success(Unit)
        }

        assertEquals(
            DriverHistoryDownloadException.Reason.NOT_SIGNED_IN,
            (result.exceptionOrNull() as DriverHistoryDownloadException).reason
        )
        assertEquals(0, writes.get())
        assertFalse(prepared.file.exists())
    }

    @Test
    fun `deliver reports a destination write failure honestly and cleans the private file`() = runBlocking {
        signIn()
        server.offerRows += offerJson("o-01")
        val prepared = download().prepare().getOrThrow()

        val result = download().deliver(prepared) { Result.failure(IOException("disk full")) }

        assertEquals(
            DriverHistoryDownloadException.Reason.DESTINATION_FAILED,
            (result.exceptionOrNull() as DriverHistoryDownloadException).reason
        )
        assertTrue("a failed destination write must not be reported as a saved file", result.isFailure)
        assertEquals("disk full", result.exceptionOrNull()?.cause?.message)
        assertFalse(prepared.file.exists())
        assertTrue(preparedFiles().isEmpty())
    }

    @Test
    fun `discard removes the prepared workbook and is idempotent`() = runBlocking {
        signIn()
        server.offerRows += offerJson("o-01")
        val download = download()
        val prepared = download.prepare().getOrThrow()

        assertTrue(download.discard(prepared))
        assertFalse(prepared.file.exists())
        assertFalse("a second discard reports nothing left to delete", download.discard(prepared))
    }

    @Test
    fun `cache cleanup removes workbooks left by an interrupted attempt`() {
        val cache = cacheRoot!!.resolve("exports").also { it.mkdirs() }
        val stale = File(cache, DriverHistoryDownload.FILE_PREFIX + "stale" + DriverHistoryDownload.FILE_SUFFIX)
        assertTrue(stale.createNewFile())

        val removed = download(cacheDir = cache).cleanCache()

        assertEquals(1, removed)
        assertFalse(stale.exists())
    }

    @Test
    fun `overlapping downloads are refused instead of starting a second export`() = runBlocking {
        signIn()
        server.offerRows += offerJson("o-01")
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        drain = {
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
            Result.success(DriverHistoryDrainResult.Completed(PROJECT_URL, "user-1", uploaded = 0, pending = 0))
        }
        val download = download()

        val first = async(Dispatchers.IO) { download.prepare() }
        assertTrue("first prepare never reached the flush", entered.await(5, TimeUnit.SECONDS))
        val second = download.prepare()
        release.countDown()

        assertEquals(
            DriverHistoryDownloadException.Reason.BUSY,
            (second.exceptionOrNull() as DriverHistoryDownloadException).reason
        )
        assertNull(first.await().exceptionOrNull())
        assertEquals(1, drainCalls)
        assertTrue(preparedFiles().isNotEmpty())
    }

    // ------------------------------------------------------------------
    // Export diagnostics (spec S7, task T5)
    // ------------------------------------------------------------------

    @Test
    fun `a missing private table records the allowlisted schema cache diagnostic`() = runBlocking {
        signIn()
        server.offerRows += offerJson("o-01")
        server.offersError = 404 to MISSING_TABLE_BODY
        val download = download()

        val result = download.prepare()

        assertEquals(
            DriverHistoryDownloadException.Reason.EXPORT_FAILED,
            (result.exceptionOrNull() as DriverHistoryDownloadException).reason
        )
        val diagnostic = download.latestDiagnostic()!!
        assertEquals(DriverHistoryExportDiagnostic.Stage.EXPORT, diagnostic.stage)
        assertEquals(DriverHistoryOperation.OFFERS_HEAD, diagnostic.operation)
        assertEquals(DriverHistoryFailureClass.SERVER, diagnostic.failureClass)
        assertEquals(404, diagnostic.httpStatus)
        assertEquals(
            DriverHistoryPostgrestCode.MISSING_TABLE_OR_SCHEMA_CACHE,
            diagnostic.postgrestCode
        )

        val text = diagnostic.render(appVersion = APP_VERSION, appBuild = APP_BUILD)
        assertTrue(text, text.contains(APP_VERSION))
        assertTrue(text, text.contains(APP_BUILD))
        assertTrue(text, text.contains("PGRST205"))
        assertTrue(text, text.contains("tabla o caché de esquema"))
        assertFalse(text, text.contains("public.driver_offers"))
        assertFalse(text, text.contains(PROJECT_URL))
        assertFalse(text, text.contains("project.supabase.co"))
        assertFalse(text, text.contains(EMAIL))
        assertFalse(text, text.contains(ACCESS_TOKEN))
        assertFalse(text, text.contains(PASSWORD))
        assertTrue("a failed export must not leave a workbook", preparedFiles().isEmpty())
    }

    @Test
    fun `a permission failure records the allowlisted forbidden code`() = runBlocking {
        signIn()
        server.offerRows += offerJson("o-01")
        server.offersError = 403 to PERMISSION_BODY

        val download = download()
        download.prepare()

        val diagnostic = download.latestDiagnostic()!!
        assertEquals(403, diagnostic.httpStatus)
        assertEquals(DriverHistoryPostgrestCode.PERMISSION_DENIED, diagnostic.postgrestCode)
        val text = diagnostic.render(appVersion = APP_VERSION, appBuild = APP_BUILD)
        assertTrue(text, text.contains("permiso denegado"))
        assertFalse(text, text.contains("permission denied for table"))
        assertFalse(text, text.contains(EMAIL))
    }

    @Test
    fun `an offline export records an offline diagnostic and leaves no workbook`() = runBlocking {
        signIn()
        server.offerRows += offerJson("o-01")
        server.transportFailure = UnknownHostException(PROJECT_URL)

        val download = download()
        val result = download.prepare()

        assertEquals(
            DriverHistoryDownloadException.Reason.EXPORT_FAILED,
            (result.exceptionOrNull() as DriverHistoryDownloadException).reason
        )
        val diagnostic = download.latestDiagnostic()!!
        assertEquals(DriverHistoryExportDiagnostic.Stage.EXPORT, diagnostic.stage)
        assertEquals(DriverHistoryFailureClass.OFFLINE, diagnostic.failureClass)
        assertNull(diagnostic.httpStatus)
        assertNull(diagnostic.postgrestCode)
        val text = diagnostic.render(appVersion = APP_VERSION, appBuild = APP_BUILD)
        assertTrue(text, text.contains("sin conexión"))
        assertFalse(text, text.contains("project.supabase.co"))
        assertFalse(text, text.contains(ACCESS_TOKEN))
        assertTrue("a failed export must not leave a workbook", preparedFiles().isEmpty())
    }

    @Test
    fun `an unrecognised failure keeps a generic diagnostic without hostile details`() = runBlocking {
        signIn()
        // A live server answer that the export refuses: no transport failure to classify, so the
        // diagnostic must stay generic instead of copying the offending row.
        server.offerRows += offerJson("o-01", ownerId = "user-2", rawText = HOSTILE_ROW_TEXT)

        val download = download()
        val result = download.prepare()

        assertEquals(
            DriverHistoryDownloadException.Reason.EXPORT_FAILED,
            (result.exceptionOrNull() as DriverHistoryDownloadException).reason
        )
        val diagnostic = download.latestDiagnostic()!!
        assertEquals(DriverHistoryExportDiagnostic.Stage.EXPORT, diagnostic.stage)
        assertEquals(DriverHistoryFailureClass.UNKNOWN, diagnostic.failureClass)
        assertNull(diagnostic.operation)
        val text = diagnostic.render(appVersion = APP_VERSION, appBuild = APP_BUILD)
        assertTrue(text, text.contains("desconocida"))
        assertFalse(text, text.contains("o-01"))
        assertFalse(text, text.contains(EMAIL))
        assertFalse(text, text.contains(ACCESS_TOKEN))
        assertFalse(text, text.contains("/sdcard/Download"))
        assertFalse(text, text.contains("not owned"))
    }

    @Test
    fun `a destination failure records a local diagnostic without the chosen path`() = runBlocking {
        signIn()
        server.offerRows += offerJson("o-01")
        val download = download()
        val prepared = download.prepare().getOrThrow()

        val result = download.deliver(prepared) {
            Result.failure(IOException("open failed for content://downloads/document/42"))
        }

        assertEquals(
            DriverHistoryDownloadException.Reason.DESTINATION_FAILED,
            (result.exceptionOrNull() as DriverHistoryDownloadException).reason
        )
        val diagnostic = download.latestDiagnostic()!!
        assertEquals(DriverHistoryExportDiagnostic.Stage.DESTINATION, diagnostic.stage)
        assertEquals(DriverHistoryFailureClass.LOCAL, diagnostic.failureClass)
        val text = diagnostic.render(appVersion = APP_VERSION, appBuild = APP_BUILD)
        assertFalse(text, text.contains("content://"))
        assertFalse(text, text.contains("document/42"))
        assertFalse(text, text.contains("open failed"))
    }

    @Test
    fun `the diagnostic is dropped when the next attempt starts`() = runBlocking {
        signIn()
        server.transportFailure = UnknownHostException(PROJECT_URL)
        val download = download()

        download.prepare()
        assertNotNull(download.latestDiagnostic())
        server.transportFailure = null
        server.offerRows += offerJson("o-01")

        val prepared = download.prepare().getOrThrow()

        assertNull("a successful attempt must not keep the previous failure", download.latestDiagnostic())
        assertEquals(1, prepared.summary.offerCount)
        assertTrue("private file must be cleaned", prepared.file.delete())
    }

    @Test
    fun `clearing the diagnostic after a sign out forgets the last attempt`() = runBlocking {
        signIn()
        server.transportFailure = UnknownHostException(PROJECT_URL)
        val download = download()
        download.prepare()
        assertNotNull(download.latestDiagnostic())

        sessions.signOut().getOrThrow()

        assertTrue(download.clearDiagnostic())
        assertNull(download.latestDiagnostic())
        assertFalse("a second clear reports nothing to forget", download.clearDiagnostic())
    }

    @Test
    fun `an empty history still exports a valid workbook and no diagnostic`() = runBlocking {
        signIn()
        val download = download()

        val prepared = download.prepare().getOrThrow()

        assertEquals(DriverHistoryExportSummary(offerCount = 0, completedTripCount = 0), prepared.summary)
        assertTrue("private workbook is empty", prepared.file.length() > 0L)
        assertTrue(workbookEntryNames(prepared.file.readBytes()).contains("xl/workbook.xml"))
        assertNull(download.latestDiagnostic())
        assertTrue("private file must be cleaned", prepared.file.delete())
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private fun download(cacheDir: File = cacheRoot!!.resolve("exports")) = DriverHistoryDownload(
        sessions = sessions,
        client = client,
        drain = {
            drainCalls += 1
            drain()
        },
        cacheDir = cacheDir
    )

    private suspend fun signIn(userId: String = "user-1", email: String = EMAIL) {
        server.userId = userId
        server.email = email
        sessions.signIn(email, PASSWORD).getOrElse { throw AssertionError(it) }
    }

    private fun preparedFiles(): List<File> =
        cacheRoot?.resolve("exports")?.listFiles()?.toList().orEmpty()

    private fun workbookEntryNames(bytes: ByteArray): Set<String> {
        val names = linkedSetOf<String>()
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                names += entry.name
                zip.closeEntry()
            }
        }
        return names
    }

    private fun offerJson(
        id: String,
        ownerId: String = server.userId,
        rawText: String = "UberX 12.50"
    ) = """
        {
          "id":"$id",
          "owner_id":"$ownerId",
          "client_event_id":"event-$id",
          "local_id":7,
          "timestamp":1700000000000,
          "created_at":"2026-12-04T09:30:00.000Z",
          "raw_text":"$rawText",
          "fare":12.5,
          "total_distance_km":9.6,
          "total_duration_min":24,
          "net_profit":8.4,
          "category":"BUENA",
          "is_profitable":true
        }
    """.trimIndent()

    private fun completedTripJson(id: String) = """
        {
          "id":"$id",
          "owner_id":"${server.userId}",
          "client_event_id":"event-$id",
          "created_at":"2026-12-04T09:30:00.000Z",
          "estimated_pay":11.0,
          "actual_pay":12.5,
          "profit_category":"BUENA"
        }
    """.trimIndent()

    private class FakeSessionStore : DriverHistorySessionStore {
        var persisted: DriverHistorySession? = null
        private var invalidated = false

        override suspend fun load(): Result<DriverHistorySession?> =
            Result.success(if (invalidated) null else persisted)

        override suspend fun save(session: DriverHistorySession): Result<Unit> {
            persisted = session
            invalidated = false
            return Result.success(Unit)
        }

        override suspend fun invalidate(): Result<Unit> {
            invalidated = true
            return Result.success(Unit)
        }

        override suspend fun clear(): Result<Unit> {
            persisted = null
            return Result.success(Unit)
        }
    }

    /** Owner-scoped Supabase stand-in: auth, snapshot head and keyset pages, no socket. */
    private class FakeRestServer {
        var userId = "user-1"
        var email = EMAIL
        val offerRows = mutableListOf<String>()
        val completedRows = mutableListOf<String>()
        val requests = mutableListOf<HttpUrl>()
        var failOffersPage = false

        /** When set, every `driver_offers` request answers with this status and body. */
        var offersError: Pair<Int, String>? = null

        /** When set, the transport breaks before producing any response. */
        var transportFailure: IOException? = null

        val interceptor = Interceptor { chain ->
            val request = chain.request()
            val url = request.url
            requests += url
            transportFailure?.let { throw it }
            when {
                url.encodedPath.endsWith("/auth/v1/token") || url.encodedPath.endsWith("/auth/v1/signup") ->
                    respond(request, sessionJson())
                url.encodedPath.endsWith("/rest/v1/driver_offers") ->
                    when {
                        offersError != null -> respond(request, offersError!!.second, offersError!!.first)
                        url.queryParameter("select") == "id" -> respond(request, headJson(offerRows))
                        failOffersPage -> respond(request, "{\"message\":\"boom\"}", code = 500)
                        else -> respond(request, pageJson(url, offerRows))
                    }
                url.encodedPath.endsWith("/rest/v1/driver_completed_trips") ->
                    when {
                        url.queryParameter("select") == "id" -> respond(request, headJson(completedRows))
                        else -> respond(request, pageJson(url, completedRows))
                    }
                else -> respond(request, "{\"message\":\"unexpected path\"}", code = 404)
            }
        }

        private fun sessionJson(): String = """
            {
              "access_token":"$ACCESS_TOKEN",
              "refresh_token":"refresh-token",
              "token_type":"bearer",
              "expires_in":3600,
              "user":{"id":"$userId","email":"$email"}
            }
        """.trimIndent()

        private fun headJson(rows: List<String>): String {
            val head = rows.map { idOf(it) }.maxOrNull() ?: return "[]"
            return "[{\"id\":\"$head\"}]"
        }

        private fun pageJson(url: HttpUrl, rows: List<String>): String {
            val pairs = rows.map { idOf(it) to it }.sortedBy { it.first }
            val bounds = url.queryParameterValues("id").orEmpty().filterNotNull()
            val after = bounds.firstOrNull { it.startsWith("gt.") }?.removePrefix("gt.")
            val max = bounds.firstOrNull { it.startsWith("lte.") }?.removePrefix("lte.")
            val limit = url.queryParameter("limit")!!.toInt()
            return pairs
                .filter { max == null || it.first <= max }
                .filter { after == null || it.first > after }
                .take(limit)
                .joinToString(prefix = "[", postfix = "]", separator = ",") { it.second }
        }

        private fun idOf(row: String): String = Regex("\"id\"\\s*:\\s*\"([^\"]+)\"").find(row)!!.groupValues[1]

        private fun respond(request: Request, body: String, code: Int = 200): Response =
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code == 200) "OK" else "Error")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
    }

    private companion object {
        const val PROJECT_URL = "https://project.supabase.co"
        const val ANON_KEY = "anon-key"
        const val EMAIL = "driver@example.com"
        const val PASSWORD = "super-secret-pw"
        const val ACCESS_TOKEN = "secret-access-token"
        const val APP_VERSION = "1.0.199"
        const val APP_BUILD = "199"
        const val HOSTILE_ROW_TEXT = "driver@example.com token=secret-access-token /sdcard/Download/Danub-Historial.xlsx"

        /** PostgREST answer for a table that does not exist yet (migration not applied). */
        const val MISSING_TABLE_BODY = """
            {"code":"PGRST205","message":"Could not find the table 'public.driver_offers' in the schema cache","details":"https://project.supabase.co/rest/v1/driver_offers","hint":"driver@example.com"}
        """

        /** PostgREST answer for a session without insert/select permission on the table. */
        const val PERMISSION_BODY = """
            {"code":"42501","message":"permission denied for table driver_offers"}
        """
    }
}
