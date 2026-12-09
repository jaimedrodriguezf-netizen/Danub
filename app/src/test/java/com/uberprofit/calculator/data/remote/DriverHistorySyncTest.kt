package com.uberprofit.calculator.data.remote

import com.uberprofit.calculator.data.remote.DriverHistoryCaptureKind.COMPLETED_TRIP
import com.uberprofit.calculator.data.remote.DriverHistoryCaptureKind.OFFER
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Behaviour tests for the capture/upload sync seam (spec S2, S5; task T2).
 *
 * Everything runs through the public [DriverHistorySync] API on top of the real
 * session controller, the real durable capture queue and the real
 * [DriverHistoryClient] with an in-process interceptor, so no socket is ever
 * opened. The queue lives in a scratch directory outside the worktree.
 */
class DriverHistorySyncTest {

    private lateinit var root: File
    private val transport = FakeTransport()
    private val store = FakeSessionStore()
    private var nowEpochSeconds = 1_000L

    private val client: DriverHistoryClient by lazy {
        DriverHistoryClient(
            SupabaseConfig(supabaseUrl = PROJECT_URL, supabaseAnonKey = ANON_KEY),
            OkHttpClient.Builder().addInterceptor(transport.interceptor).build()
        )
    }

    @Before
    fun setUp() {
        root = Files.createTempDirectory("driver-history-sync").toFile()
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun controller() =
        DriverHistorySessionController(client, store) { nowEpochSeconds }

    private fun sync(
        controller: DriverHistorySessionController = controller(),
        queue: DriverHistoryCaptureQueue = DriverHistoryCaptureQueue(root)
    ) = DriverHistorySync(controller, queue, client)

    private fun sessionJson(
        access: String = ACCESS_TOKEN,
        refresh: String = REFRESH_TOKEN,
        userId: String = "user-1",
        email: String = EMAIL
    ) = """
        {
          "access_token":"$access",
          "refresh_token":"$refresh",
          "token_type":"bearer",
          "expires_in":3600,
          "user":{"id":"$userId","email":"$email"}
        }
    """.trimIndent()

    private fun offerWrite(clientEventId: String, fare: Double = 12.5) = DriverOfferWrite(
        clientEventId = clientEventId,
        timestamp = 1_700_000_000_000L,
        fare = fare,
        totalDistanceKm = 9.6,
        totalDurationMin = 24,
        operatingCost = 4.1,
        netProfit = 8.4,
        marginPercentage = 67.2,
        netRatePerKm = 0.86,
        hourlyRate = 21.0,
        category = "BUENA",
        isProfitable = true,
        pickupDistanceKm = 1.2,
        pickupDurationMin = 3,
        tripDistanceKm = 8.4,
        tripDurationMin = 21,
        rawText = "UberX 12.50",
        localId = 7L,
        createdAt = "2026-12-04T09:30:00.000Z"
    )

    private fun completedTripWrite(clientEventId: String) = DriverCompletedTripWrite(
        clientEventId = clientEventId,
        estimatedPay = 11.0,
        actualPay = 12.5,
        estimatedDistanceKm = 9.0,
        estimatedDurationMin = 22,
        actualDurationMin = 26,
        profitCategory = "BUENA",
        startedAt = "2026-12-04T09:00:00.000Z",
        completedAt = "2026-12-04T09:26:00.000Z",
        driverVerdict = "OK",
        driverNotes = "aceptado",
        offerRawText = "UberX 12.50",
        appVersion = "1.0.197",
        deviceInfo = "test-device"
    )

    private fun restWrites(): List<FakeTransport.Recorded> =
        transport.recorded.filter { it.method == "POST" && it.url.encodedPath.startsWith("/rest/v1/") }

    private fun restWrites(table: String): List<FakeTransport.Recorded> =
        restWrites().filter { it.url.encodedPath.endsWith("/$table") }

    private fun pendingOffers(ownerId: String = "user-1") =
        DriverHistoryCaptureQueue(root).pending(PROJECT_URL, ownerId, OFFER).getOrThrow()

    private fun pendingTrips(ownerId: String = "user-1") =
        DriverHistoryCaptureQueue(root).pending(PROJECT_URL, ownerId, COMPLETED_TRIP).getOrThrow()

    private fun signIn(userId: String = "user-1", email: String = EMAIL) = runBlocking {
        transport.reply = { FakeTransport.Reply(200, sessionJson(userId = userId, email = email)) }
        val controller = controller()
        controller.signIn(email, PASSWORD).getOrThrow()
        controller
    }

    private fun acceptRestWrites() {
        transport.reply = { FakeTransport.Reply(201, "") }
    }

    // ---------------------------------------------------------------
    // Capture: durable owner snapshot before any upload
    // ---------------------------------------------------------------

    @Test
    fun `capture queues both kinds under the origin owner before any upload`() = runBlocking {
        val controller = signIn()
        val sync = sync(controller)
        val requestsAfterSignIn = transport.recorded.size

        val offer = sync.captureOffer(offerWrite("evt-offer-1")).getOrThrow()
        val trip = sync.captureCompletedTrip(completedTripWrite("evt-trip-1")).getOrThrow()

        assertEquals("capture must not perform a network upload", requestsAfterSignIn, transport.recorded.size)
        assertTrue(restWrites().isEmpty())
        assertEquals("evt-offer-1", offer.clientEventId)
        assertEquals(OFFER, offer.kind)
        assertEquals(PROJECT_URL, offer.endpoint)
        assertEquals("user-1", offer.ownerId)
        assertEquals("evt-trip-1", trip.clientEventId)
        assertEquals(COMPLETED_TRIP, trip.kind)
        assertEquals(PROJECT_URL, trip.endpoint)
        assertEquals("user-1", trip.ownerId)

        // The captures are already durable for a fresh queue instance.
        val reopened = DriverHistoryCaptureQueue(root)
        assertEquals(
            listOf("evt-offer-1"),
            reopened.pending(PROJECT_URL, "user-1", OFFER).getOrThrow().map { it.clientEventId }
        )
        assertEquals(
            listOf("evt-trip-1"),
            reopened.pending(PROJECT_URL, "user-1", COMPLETED_TRIP).getOrThrow().map { it.clientEventId }
        )
        assertTrue(reopened.pending(PROJECT_URL, "user-1", OFFER).getOrThrow().single().queuedAtEpochMillis > 0L)
    }

    @Test
    fun `guest captures are rejected without being queued or uploaded`() = runBlocking {
        val sync = sync(controller())

        val offerFailure = sync.captureOffer(offerWrite("evt-offer-guest")).exceptionOrNull()
        val tripFailure = sync.captureCompletedTrip(completedTripWrite("evt-trip-guest")).exceptionOrNull()

        val failures: List<Throwable?> = listOf(offerFailure, tripFailure)
        failures.forEach { failure ->
            assertTrue("expected DriverHistorySyncException, was $failure", failure is DriverHistorySyncException)
            assertEquals(
                DriverHistorySyncException.Reason.NOT_SIGNED_IN,
                (failure as DriverHistorySyncException).reason
            )
        }
        assertTrue(pendingOffers().isEmpty())
        assertTrue(pendingTrips().isEmpty())
        assertTrue("a guest capture must never reach the transport", transport.recorded.isEmpty())
    }

    // ---------------------------------------------------------------
    // Restart retry of both queued types
    // ---------------------------------------------------------------

    @Test
    fun `queued captures are retried after restart and acknowledged per write`() = runBlocking {
        val first = signIn()
        sync(first).captureOffer(offerWrite("evt-offer-1")).getOrThrow()
        sync(first).captureCompletedTrip(completedTripWrite("evt-trip-1")).getOrThrow()
        acceptRestWrites()

        // Process restart: new controller, new queue instance, same durable store.
        val restarted = controller()
        restarted.restore().getOrThrow()
        val result = sync(restarted, DriverHistoryCaptureQueue(root)).drain().getOrThrow()

        assertTrue("expected Completed, was $result", result is DriverHistoryDrainResult.Completed)
        result as DriverHistoryDrainResult.Completed
        assertEquals(PROJECT_URL, result.endpoint)
        assertEquals("user-1", result.ownerId)
        assertEquals(2, result.uploaded)
        assertEquals(0, result.pending)

        val offers = restWrites("driver_offers")
        val trips = restWrites("driver_completed_trips")
        assertEquals(1, offers.size)
        assertEquals(1, trips.size)
        assertEquals("Bearer $ACCESS_TOKEN", offers.single().headers["Authorization"])
        assertEquals("Bearer $ACCESS_TOKEN", trips.single().headers["Authorization"])
        assertTrue(offers.single().body.contains("evt-offer-1"))
        assertTrue(trips.single().body.contains("evt-trip-1"))
        assertFalse("the server assigns the owner", offers.single().body.contains("owner_id"))
        assertFalse("the server assigns the owner", trips.single().body.contains("owner_id"))
        assertTrue(DriverHistoryCaptureQueue(root).pending(PROJECT_URL, "user-1", OFFER).getOrThrow().isEmpty())
        assertTrue(
            DriverHistoryCaptureQueue(root).pending(PROJECT_URL, "user-1", COMPLETED_TRIP).getOrThrow().isEmpty()
        )
    }

    // ---------------------------------------------------------------
    // Owner switch: no reassignment, no cross-account upload
    // ---------------------------------------------------------------

    @Test
    fun `a different account never uploads or reassigns the previous owners queue`() = runBlocking {
        val first = signIn()
        sync(first).captureOffer(offerWrite("evt-offer-1")).getOrThrow()
        assertTrue(first.signOut().isSuccess)

        transport.reply = {
            FakeTransport.Reply(200, sessionJson(userId = "user-2", email = "other@example.com"))
        }
        val second = controller()
        second.signIn("other@example.com", PASSWORD).getOrThrow()
        acceptRestWrites()

        val switched = sync(second).drain().getOrThrow()
        assertTrue("expected Completed, was $switched", switched is DriverHistoryDrainResult.Completed)
        switched as DriverHistoryDrainResult.Completed
        assertEquals("user-2", switched.ownerId)
        assertEquals(0, switched.uploaded)
        assertEquals(0, switched.pending)
        assertTrue("the previous owner's queue must never be uploaded", restWrites().isEmpty())
        assertEquals(listOf("evt-offer-1"), pendingOffers("user-1").map { it.clientEventId })
        assertTrue(pendingOffers("user-2").isEmpty())

        // Signing back in as the original owner can upload exactly the old capture.
        transport.reply = { FakeTransport.Reply(200, sessionJson()) }
        val restoredOwner = controller()
        restoredOwner.signIn(EMAIL, PASSWORD).getOrThrow()
        acceptRestWrites()

        val drained = sync(restoredOwner).drain().getOrThrow() as DriverHistoryDrainResult.Completed

        assertEquals(1, drained.uploaded)
        assertEquals(0, drained.pending)
        assertEquals(1, restWrites().size)
        assertTrue(pendingOffers("user-1").isEmpty())
        assertTrue(pendingTrips("user-1").isEmpty())
    }

    @Test
    fun `drain rechecks the active owner before sending each successive record`() = runBlocking {
        val controller = signIn()
        val sync = sync(controller)
        sync.captureOffer(offerWrite("evt-a")).getOrThrow()
        sync.captureOffer(offerWrite("evt-b")).getOrThrow()
        val offerWrites = AtomicInteger()
        transport.reply = { record ->
            if (record.method == "POST" && record.url.encodedPath.endsWith("/driver_offers")) {
                if (offerWrites.incrementAndGet() == 1) {
                    // The account ends its session after the first write succeeded.
                    runBlocking { controller.signOut() }.getOrThrow()
                }
            }
            FakeTransport.Reply(201, "")
        }

        val failure = sync.drain().exceptionOrNull()

        assertTrue("expected DriverHistorySyncException, was $failure", failure is DriverHistorySyncException)
        assertEquals(
            DriverHistorySyncException.Reason.NOT_SIGNED_IN,
            (failure as DriverHistorySyncException).reason
        )
        assertEquals("only the first record may be sent", 1, offerWrites.get())
        assertEquals(listOf("evt-b"), pendingOffers().map { it.clientEventId })
        assertNull(store.persisted)
    }

    // ---------------------------------------------------------------
    // Failures keep unsent captures; single-flight per partition
    // ---------------------------------------------------------------

    @Test
    fun `a failed upload keeps its event and the retry uploads only that event`() = runBlocking {
        val controller = signIn()
        val sync = sync(controller)
        sync.captureOffer(offerWrite("evt-a")).getOrThrow()
        sync.captureOffer(offerWrite("evt-b")).getOrThrow()
        val attempts = mutableListOf<String>()
        transport.reply = { record ->
            if (record.method == "POST" && record.url.encodedPath.endsWith("/driver_offers")) {
                attempts += record.body
                if (attempts.size == 2) FakeTransport.Reply(500, "{}") else FakeTransport.Reply(201, "")
            } else {
                FakeTransport.Reply(201, "")
            }
        }

        val failure = sync.drain().exceptionOrNull()

        assertTrue("expected IOException, was $failure", failure is IOException)
        assertEquals(2, attempts.size)
        assertTrue(attempts[0].contains("evt-a"))
        assertTrue(attempts[1].contains("evt-b"))
        assertEquals("the acknowledged event must not be resent", listOf("evt-b"), pendingOffers().map { it.clientEventId })

        acceptRestWrites()
        val retried = sync.drain().getOrThrow() as DriverHistoryDrainResult.Completed

        assertEquals(1, retried.uploaded)
        assertEquals(0, retried.pending)
        assertEquals("only the unsent event is retried", 3, restWrites().size)
        assertTrue(restWrites().last().body.contains("evt-b"))
        assertTrue(pendingOffers().isEmpty())
    }

    @Test
    fun `a corrupt queue fails the drain instead of reporting nothing pending`() = runBlocking {
        val controller = signIn()
        sync(controller).captureOffer(offerWrite("evt-a")).getOrThrow()
        acceptRestWrites()
        val stored = root.walkTopDown().filter { it.isFile && it.name.endsWith(".json") }.single()
        stored.writeText("{ truncated")

        val failure = sync(controller).drain().exceptionOrNull()

        assertTrue("expected IOException, was $failure", failure is IOException)
        assertTrue("message must name the corruption: ${failure?.message}", failure?.message?.contains("corrupt") == true)
        assertTrue(restWrites().isEmpty())
    }

    @Test
    fun `concurrent drains for one partition are single flight`() = runBlocking {
        val controller = signIn()
        val sync = sync(controller)
        sync.captureOffer(offerWrite("evt-a")).getOrThrow()
        sync.captureOffer(offerWrite("evt-b")).getOrThrow()
        val firstWriteEntered = CountDownLatch(1)
        val releaseFirstWrite = CountDownLatch(1)
        val writes = AtomicInteger()
        transport.reply = { record ->
            if (record.method == "POST" && record.url.encodedPath.endsWith("/driver_offers")) {
                writes.incrementAndGet()
                firstWriteEntered.countDown()
                assertTrue("first write was never released", releaseFirstWrite.await(10, TimeUnit.SECONDS))
            }
            FakeTransport.Reply(201, "")
        }

        withTimeout(30_000) {
            val running = async(Dispatchers.IO) { sync.drain() }
            assertTrue("drain never started", firstWriteEntered.await(10, TimeUnit.SECONDS))
            try {
                val second = sync.drain().getOrThrow()
                assertTrue("expected AlreadyRunning, was $second", second is DriverHistoryDrainResult.AlreadyRunning)
                assertEquals(PROJECT_URL, (second as DriverHistoryDrainResult.AlreadyRunning).endpoint)
                assertEquals("user-1", second.ownerId)
            } finally {
                releaseFirstWrite.countDown()
            }

            val completed = running.await().getOrThrow() as DriverHistoryDrainResult.Completed
            assertEquals(2, completed.uploaded)
            assertEquals(0, completed.pending)
            assertEquals("the overlapping drain must not duplicate writes", 2, writes.get())
            assertTrue(pendingOffers().isEmpty())
        }
    }

    // ---------------------------------------------------------------
    // Fakes
    // ---------------------------------------------------------------

    private class FakeSessionStore : DriverHistorySessionStore {
        var persisted: DriverHistorySession? = null
        var invalidated = false
        var saveFailure: Exception? = null
        var clearFailure: Exception? = null
        var invalidateFailure: Exception? = null

        override suspend fun load(): Result<DriverHistorySession?> =
            Result.success(if (invalidated) null else persisted)

        override suspend fun save(session: DriverHistorySession): Result<Unit> {
            saveFailure?.let { return Result.failure(it) }
            persisted = session
            invalidated = false
            return Result.success(Unit)
        }

        override suspend fun invalidate(): Result<Unit> {
            invalidateFailure?.let { return Result.failure(it) }
            invalidated = true
            return Result.success(Unit)
        }

        override suspend fun clear(): Result<Unit> {
            clearFailure?.let { return Result.failure(it) }
            persisted = null
            return Result.success(Unit)
        }
    }

    private class FakeTransport {
        class Recorded(
            val method: String,
            val url: HttpUrl,
            val headers: Map<String, String>,
            val body: String
        )

        class Reply(
            val code: Int,
            val body: String,
            val contentType: String = "application/json"
        )

        val recorded = mutableListOf<Recorded>()
        var reply: (Recorded) -> Reply = { Reply(200, "{}") }

        val interceptor = Interceptor { chain ->
            val request = chain.request()
            val requestBody = request.body?.let { body ->
                Buffer().also { body.writeTo(it) }.readUtf8()
            }.orEmpty()
            val record = Recorded(
                method = request.method,
                url = request.url,
                headers = request.headers.names().associateWith { name -> request.headers[name].orEmpty() },
                body = requestBody
            )
            recorded.add(record)

            val canned = reply(record)
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(canned.code)
                .message("fake")
                .body(canned.body.toResponseBody(canned.contentType.toMediaType()))
                .build()
        }
    }

    private companion object {
        const val PROJECT_URL = "https://demo-project.supabase.co"
        const val ANON_KEY = "anon-key"
        const val EMAIL = "driver@example.com"
        const val PASSWORD = "s3cret-password"
        const val ACCESS_TOKEN = "access-token-abc"
        const val REFRESH_TOKEN = "refresh-token-xyz"
    }
}
