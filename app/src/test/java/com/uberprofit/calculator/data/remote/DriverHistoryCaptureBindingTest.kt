package com.uberprofit.calculator.data.remote

import com.uberprofit.calculator.data.remote.DriverHistoryCaptureKind.COMPLETED_TRIP
import com.uberprofit.calculator.data.remote.DriverHistoryCaptureKind.OFFER
import com.uberprofit.calculator.domain.CalculationMetrics
import com.uberprofit.calculator.domain.Category
import com.uberprofit.calculator.domain.CompletedTripRecord
import com.uberprofit.calculator.domain.OfferData
import com.uberprofit.calculator.domain.TripEvaluation
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

/**
 * Behaviour tests for the owner-bound capture wiring (spec S2, S5; task T2).
 *
 * The point of these tests is attribution: the owner that was signed in when an
 * offer card opened the trip flow stays the owner of both the offer and the
 * completed trip, even when the account changed or the flow was signed out
 * before the durable write ran. Everything goes through the public
 * [DriverHistoryCaptureBinding] API on top of the real durable queue, so the
 * assertions read the record the app would upload after a restart.
 */
class DriverHistoryCaptureBindingTest {

    private lateinit var root: File
    private val store = TestSessionStore()
    private val transport = TestTransport()
    private val ids = AtomicInteger()
    private val client: DriverHistoryClient by lazy {
        DriverHistoryClient(
            SupabaseConfig(TEST_PROJECT_URL, TEST_ANON_KEY),
            OkHttpClient.Builder().addInterceptor(transport.interceptor).build()
        )
    }
    private val sessions: DriverHistorySessionController by lazy {
        DriverHistorySessionController(client, store) { NOW_EPOCH_SECONDS }
    }
    private val queue: DriverHistoryCaptureQueue by lazy { DriverHistoryCaptureQueue(root) }
    private val binding: DriverHistoryCaptureBinding by lazy { bindingFor(queue) }

    @Before
    fun setUp() {
        root = Files.createTempDirectory("driver-history-binding").toFile()
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun bindingFor(queue: DriverHistoryCaptureQueue) = DriverHistoryCaptureBinding(
        sessions = sessions,
        queue = queue,
        appVersion = "v1.0.198 (Build 199)",
        deviceInfo = "Test Phone (Android 14)",
        nowEpochMillis = { NOW_EPOCH_MILLIS },
        newClientEventId = { "evt-${ids.incrementAndGet()}" }
    )

    private fun signIn(userId: String) = runBlocking {
        transport.replyUserId = userId
        sessions.signIn("$userId@example.com", "secret-password").getOrThrow()
        sessions
    }

    private fun pending(ownerId: String, kind: DriverHistoryCaptureKind) =
        DriverHistoryCaptureQueue(root).pending(TEST_PROJECT_URL, ownerId, kind).getOrThrow()

    private fun offer(clientEventId: String, fare: Double = 12.5) = DriverOfferWrite(
        clientEventId = clientEventId,
        timestamp = NOW_EPOCH_MILLIS,
        fare = fare,
        totalDistanceKm = 9.6,
        totalDurationMin = 24,
        operatingCost = 4.1,
        netProfit = 8.4,
        marginPercentage = 67.2,
        netRatePerKm = 0.875,
        hourlyRate = 21.0,
        category = "GOOD",
        isProfitable = true
    )

    private fun trip(clientEventId: String) = DriverCompletedTripWrite(
        clientEventId = clientEventId,
        estimatedPay = 11.0,
        actualPay = 12.5,
        estimatedDistanceKm = 9.0,
        estimatedDurationMin = 22,
        actualDurationMin = 26,
        profitCategory = "GOOD",
        startedAt = "2023-11-14T21:47:20Z",
        completedAt = "2023-11-14T22:13:20Z",
        driverVerdict = "OK",
        driverNotes = "aceptado",
        offerRawText = "UberX 12.50",
        appVersion = "v1.0.198 (Build 199)",
        deviceInfo = "Test Phone (Android 14)"
    )

    // ------------------------------------------------------------------
    // Origin attribution
    // ------------------------------------------------------------------

    @Test
    fun `a new offer flow pins the signed-in driver as the trip origin`() {
        signIn("user-a")

        val origin = binding.beginNewOfferFlow()

        assertNotNull("a signed-in driver must open a capture flow", origin)
        assertEquals(TEST_PROJECT_URL, origin?.endpoint)
        assertEquals("user-a", origin?.ownerId)
        assertEquals(origin, binding.pinnedOrigin)
    }

    @Test
    fun `the offer capture uses the origin snapshot even when the account already switched`() = runBlocking {
        signIn("user-a")
        val origin = binding.beginNewOfferFlow()!!

        // A different driver signs in before the durable write runs. The offer
        // must stay with the owner that was signed in when the card appeared.
        signIn("user-b")

        val captured = binding.captureOffer(evaluation(), origin).getOrThrow()

        assertEquals("user-a", captured.ownerId)
        assertEquals(TEST_PROJECT_URL, captured.endpoint)
        assertEquals(OFFER, captured.kind)
        assertEquals(listOf(captured.clientEventId), pending("user-a", OFFER).map { it.clientEventId })
        assertTrue("another account must never see the capture", pending("user-b", OFFER).isEmpty())
    }

    @Test
    fun `the completed trip keeps the origin owner after the account switched`() = runBlocking {
        signIn("user-a")
        val offerOrigin = binding.beginNewOfferFlow()!!
        binding.captureOffer(evaluation(), offerOrigin).getOrThrow()

        signIn("user-b")
        val tripOrigin = binding.completeTripFlow()

        assertEquals("user-a", tripOrigin?.ownerId)
        val captured = binding.captureCompletedTrip(completedTrip(), tripOrigin!!, "trip-1").getOrThrow()

        assertEquals("user-a", captured.ownerId)
        assertEquals(COMPLETED_TRIP, captured.kind)
        assertEquals("trip-1", captured.clientEventId)
        assertEquals(
            listOf(captured.clientEventId),
            pending("user-a", COMPLETED_TRIP).map { it.clientEventId }
        )
        assertTrue("a later account must never receive the trip", pending("user-b", COMPLETED_TRIP).isEmpty())
        assertNull("the origin must not be reused by a later trip", binding.completeTripFlow())
    }

    @Test
    fun `a guest flow is never assigned to the account that signs in later`() = runBlocking {
        // Guest: no capture owner, so there is no origin to pin.
        assertNull(binding.beginNewOfferFlow())
        assertNull(binding.completeTripFlow())

        signIn("user-b")

        assertNull("a guest origin must not be adopted by a later account", binding.completeTripFlow())
        assertTrue(pending("user-b", OFFER).isEmpty())
        assertTrue(pending("user-b", COMPLETED_TRIP).isEmpty())
    }

    @Test
    fun `a deliberate sign-out drops the pinned origin before the trip completes`() = runBlocking {
        signIn("user-a")
        val origin = binding.beginNewOfferFlow()!!
        binding.captureOffer(evaluation(), origin).getOrThrow()

        sessions.signOut().getOrThrow()

        assertNull("a new offer after sign-out has no owner", binding.beginNewOfferFlow())
        assertNull("the signed-out trip must not be attributed to the previous owner", binding.completeTripFlow())
        assertTrue("nothing may be queued after the sign-out", pending("user-a", COMPLETED_TRIP).isEmpty())
    }

    @Test
    fun `a second completed trip without a new offer does not repeat the previous one`() = runBlocking {
        signIn("user-a")
        val origin = binding.beginNewOfferFlow()!!
        binding.captureCompletedTrip(completedTrip(), binding.completeTripFlow()!!, "trip-1").getOrThrow()

        assertNull(binding.completeTripFlow())
        assertEquals(1, pending("user-a", COMPLETED_TRIP).size)
    }

    // ------------------------------------------------------------------
    // Payload mapping
    // ------------------------------------------------------------------

    @Test
    fun `the offer capture persists every evaluation field with a stable event id`() = runBlocking {
        signIn("user-a")
        val origin = binding.beginNewOfferFlow()!!
        val evaluation = evaluation()

        val captured = binding.captureOffer(evaluation, origin).getOrThrow()
        val write = (captured.event as DriverHistoryCaptureEvent.Offer).write

        assertEquals("evt-1", write.clientEventId)
        assertEquals(NOW_EPOCH_MILLIS, write.timestamp)
        assertEquals(12.5, write.fare, 0.0)
        assertEquals(9.6, write.totalDistanceKm, 0.0)
        assertEquals(24, write.totalDurationMin)
        assertEquals(4.1, write.operatingCost, 0.0)
        assertEquals(8.4, write.netProfit, 0.0)
        assertEquals(67.2, write.marginPercentage, 0.0)
        assertEquals(0.875, write.netRatePerKm, 0.0)
        assertEquals(21.0, write.hourlyRate, 0.0)
        assertEquals(Category.GOOD.name, write.category)
        assertEquals(true, write.isProfitable)
        assertEquals(1.2, write.pickupDistanceKm)
        assertEquals(3, write.pickupDurationMin)
        assertEquals(8.4, write.tripDistanceKm)
        assertEquals(21, write.tripDurationMin)
        assertEquals("UberX 12.50", write.rawText)

        // The identity the queue persisted is the same one the DTO carries, so a
        // retry of this capture can never duplicate the row.
        assertEquals("evt-1", captured.clientEventId)
    }

    @Test
    fun `the completed trip capture persists every record field with ISO timestamps`() = runBlocking {
        signIn("user-a")
        binding.beginNewOfferFlow()
        val origin = binding.completeTripFlow()!!

        val captured = binding.captureCompletedTrip(completedTrip(), origin, "trip-1").getOrThrow()
        val write = (captured.event as DriverHistoryCaptureEvent.CompletedTrip).write

        assertEquals("trip-1", write.clientEventId)
        assertEquals("trip-1", captured.clientEventId)
        assertEquals(12.5, write.estimatedPay, 0.0)
        assertEquals(13.0, write.actualPay, 0.0)
        assertEquals(9.6, write.estimatedDistanceKm, 0.0)
        assertEquals(24, write.estimatedDurationMin)
        assertEquals(26, write.actualDurationMin)
        assertEquals("GOOD", write.profitCategory)
        assertEquals("2023-11-14T21:47:20Z", write.startedAt)
        assertEquals("2023-11-14T22:13:20Z", write.completedAt)
        assertEquals("OK", write.driverVerdict)
        assertEquals("nota del conductor", write.driverNotes)
        assertEquals("UberX 12.50", write.offerRawText)
        assertEquals("v1.0.198 (Build 199)", write.appVersion)
        assertEquals("Test Phone (Android 14)", write.deviceInfo)
    }

    // ------------------------------------------------------------------
    // Durable / failure behaviour
    // ------------------------------------------------------------------

    @Test
    fun `captured events are durable for a restarted process`() = runBlocking {
        signIn("user-a")
        val origin = binding.beginNewOfferFlow()!!
        binding.captureOffer(evaluation(), origin).getOrThrow()
        binding.captureCompletedTrip(completedTrip(), binding.completeTripFlow()!!, "trip-1").getOrThrow()

        val reopened = DriverHistoryCaptureQueue(root)
        assertEquals(
            listOf("evt-1"),
            reopened.pending(TEST_PROJECT_URL, "user-a", OFFER).getOrThrow().map { it.clientEventId }
        )
        assertEquals(
            listOf("trip-1"),
            reopened.pending(TEST_PROJECT_URL, "user-a", COMPLETED_TRIP).getOrThrow().map { it.clientEventId }
        )
    }

    @Test
    fun `a failed durable write is reported and keeps the origin pinned`() = runBlocking {
        signIn("user-a")
        // A regular file where the queue directory should be makes every write fail.
        val brokenRoot = File(root, "broken-root").apply { writeText("not a directory") }
        val brokenBinding = bindingFor(DriverHistoryCaptureQueue(brokenRoot))
        val origin = brokenBinding.beginNewOfferFlow()!!

        val failure = brokenBinding.captureOffer(evaluation(), origin).exceptionOrNull()

        assertTrue("expected an IO failure, was $failure", failure is IOException)
        assertEquals(origin, brokenBinding.pinnedOrigin)
        assertNotNull(brokenBinding.completeTripFlow())
    }

    private fun evaluation() = TripEvaluation(
        offer = OfferData(
            pay = 12.5,
            pickupDistanceKm = 1.2,
            pickupDurationMinutes = 3,
            tripDistanceKm = 8.4,
            tripDurationMinutes = 21,
            distanceKm = 9.6,
            estimatedDurationMinutes = 24,
            rawText = "UberX 12.50"
        ),
        metrics = CalculationMetrics(
            pay = 12.5,
            totalDistanceKm = 9.6,
            totalDurationMinutes = 24,
            operatingCost = 4.1,
            netProfit = 8.4,
            profitMarginPercentage = 67.2,
            grossRatePerKm = 1.30,
            netRatePerKm = 0.875,
            effectiveHourlyRate = 21.0,
            pickupDistanceKm = 1.2,
            pickupDurationMinutes = 3
        ),
        category = Category.GOOD
    )

    private fun completedTrip() = CompletedTripRecord(
        startedAt = NOW_EPOCH_MILLIS - 1_560_000L,
        completedAt = NOW_EPOCH_MILLIS,
        estimatedPay = 12.5,
        actualPay = 13.0,
        estimatedDistanceKm = 9.6,
        estimatedDurationMin = 24,
        actualDurationMin = 26,
        profitCategory = "GOOD",
        driverVerdict = "OK",
        driverNotes = "nota del conductor",
        offerRawText = "UberX 12.50"
    )
}

internal const val TEST_PROJECT_URL = "https://project-ref.supabase.co"
internal const val TEST_ANON_KEY = "anon-key-for-tests"
internal const val NOW_EPOCH_MILLIS = 1_700_000_000_000L
internal const val NOW_EPOCH_SECONDS = NOW_EPOCH_MILLIS / 1_000L

internal fun testSession(
    userId: String,
    endpoint: String = TEST_PROJECT_URL,
    email: String = "$userId@example.com",
    expiresAtEpochSeconds: Long = NOW_EPOCH_SECONDS + 3_600L
) = DriverHistorySession(
    endpoint = endpoint,
    userId = userId,
    email = email,
    accessToken = "access-token-$userId",
    refreshToken = "refresh-token-$userId",
    expiresAtEpochSeconds = expiresAtEpochSeconds
)

/** In-memory session store: durable state without the Android keystore. */
internal class TestSessionStore(var persisted: DriverHistorySession? = null) : DriverHistorySessionStore {

    var loads = 0
    var saves = 0
    var invalidated = false
    var loadFailure: Exception? = null

    override suspend fun load(): Result<DriverHistorySession?> {
        loads++
        loadFailure?.let { return Result.failure(it) }
        return Result.success(if (invalidated) null else persisted)
    }

    override suspend fun save(session: DriverHistorySession): Result<Unit> {
        saves++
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
        invalidated = false
        return Result.success(Unit)
    }
}

/**
 * In-process Supabase stand-in: auth calls return a session for
 * [replyUserId] and REST calls answer [restStatus] without opening a socket.
 */
internal class TestTransport {

    class Recorded(val method: String, val url: String, val body: String)

    val recorded = mutableListOf<Recorded>()

    @Volatile
    var replyUserId: String = "user-1"

    @Volatile
    var restStatus: Int = 201

    val interceptor = Interceptor { chain ->
        val request = chain.request()
        val body = request.body?.let { requestBody ->
            val buffer = okio.Buffer()
            requestBody.writeTo(buffer)
            buffer.readUtf8()
        } ?: ""
        synchronized(recorded) { recorded += Recorded(request.method, request.url.toString(), body) }

        val path = request.url.encodedPath
        val (code, payload) = when {
            path.startsWith("/auth/v1/") -> 200 to """
                {
                  "access_token":"access-token-${replyUserId}",
                  "refresh_token":"refresh-token-${replyUserId}",
                  "token_type":"bearer",
                  "expires_in":3600,
                  "user":{"id":"$replyUserId","email":"$replyUserId@example.com"}
                }
            """.trimIndent()
            else -> restStatus to ""
        }
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code < 300) "OK" else "Error")
            .body(payload.toResponseBody("application/json".toMediaType()))
            .build()
    }

    fun restPosts(): List<Recorded> = synchronized(recorded) {
        recorded.filter { it.method == "POST" && it.url.contains("/rest/v1/") }
    }
}
