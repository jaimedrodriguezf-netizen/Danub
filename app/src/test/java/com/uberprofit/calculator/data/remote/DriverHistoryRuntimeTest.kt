package com.uberprofit.calculator.data.remote

import com.uberprofit.calculator.data.remote.DriverHistoryCaptureKind.COMPLETED_TRIP
import com.uberprofit.calculator.data.remote.DriverHistoryCaptureKind.OFFER
import com.uberprofit.calculator.domain.CalculationMetrics
import com.uberprofit.calculator.domain.Category
import com.uberprofit.calculator.domain.CompletedTripRecord
import com.uberprofit.calculator.domain.OfferData
import com.uberprofit.calculator.domain.TripEvaluation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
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
 * Behaviour tests for the Android runtime that drives the private history
 * capture (spec S2, S5; task T2).
 *
 * The runtime is the seam between the OCR service and the durable queue: it
 * snapshots the capture owner synchronously, pins it for the completed trip,
 * and kicks the drain after a capture or a resume/network signal without ever
 * stranding queued records behind an already running pass.
 */
class DriverHistoryRuntimeTest {

    private lateinit var root: File
    private lateinit var scope: CoroutineScope
    private val store = TestSessionStore()
    private val transport = TestTransport()
    private val ids = AtomicInteger()
    private val drainBehavior = DrainBehavior()
    private val failures = mutableListOf<String>()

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
    private val runtime: DriverHistoryRuntime by lazy { runtimeFor(queue, drainBehavior::drain) }

    @Before
    fun setUp() {
        root = Files.createTempDirectory("driver-history-runtime").toFile()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        scope.cancel()
        root.deleteRecursively()
    }

    private fun runtimeFor(
        queue: DriverHistoryCaptureQueue,
        drain: suspend () -> Result<DriverHistoryDrainResult>
    ) = DriverHistoryRuntime(
        sessions = sessions,
        queue = queue,
        scope = scope,
        drain = drain,
        ioContext = Dispatchers.Default,
        appVersion = "v1.0.198 (Build 199)",
        deviceInfo = "Test Phone (Android 14)",
        drainRetryDelayMillis = 0L,
        drainMaxAttempts = 3,
        nowEpochMillis = { NOW_EPOCH_MILLIS },
        newClientEventId = { "evt-${ids.incrementAndGet()}" },
        reportFailure = { reason -> synchronized(failures) { failures += reason } }
    )

    private fun signIn(userId: String) = runBlocking {
        transport.replyUserId = userId
        sessions.signIn("$userId@example.com", "secret-password").getOrThrow()
        sessions
    }

    private fun pending(ownerId: String, kind: DriverHistoryCaptureKind) =
        DriverHistoryCaptureQueue(root).pending(TEST_PROJECT_URL, ownerId, kind).getOrThrow()

    // ------------------------------------------------------------------
    // Session restore
    // ------------------------------------------------------------------

    @Test
    fun `initialize restores the persisted session exactly once`() = runBlocking {
        store.persisted = testSession("user-a")

        val first = async { runtime.initialize() }
        val second = async { runtime.initialize() }

        assertEquals("user-a", first.await().getOrThrow().owner?.userId)
        assertEquals("user-a", second.await().getOrThrow().owner?.userId)
        assertEquals("restore must run only once", 1, store.loads)
    }

    @Test
    fun `initialize retries after a failed restore instead of sealing the runtime`() = runBlocking {
        store.persisted = testSession("user-a")
        store.loadFailure = IOException("keystore unavailable")

        assertTrue(runtime.initialize().isFailure)

        store.loadFailure = null
        assertEquals("user-a", runtime.initialize().getOrThrow().owner?.userId)
        assertEquals(2, store.loads)
    }

    @Test
    fun `an expired restored session still attributes captures while offline`() = runBlocking {
        // Offline or expired must not drop a capture: attribution comes from the
        // persisted identity, not from a live token.
        store.persisted = testSession("user-a", expiresAtEpochSeconds = NOW_EPOCH_SECONDS - 60L)
        runtime.initialize().getOrThrow()

        val offerJob = runtime.onOfferPublished(evaluation(), isUpgrade = false)!!
        val tripJob = runtime.onTripCompleted(completedTrip()) {}!!
        withTimeout(10_000) {
            offerJob.join()
            tripJob!!.join()
        }

        // Event ids are allocated in dispatch order, so only the destination and the
        // count are contractual here.
        assertEquals(1, pending("user-a", OFFER).size)
        assertEquals(1, pending("user-a", COMPLETED_TRIP).size)
    }

    @Test
    fun `the runtime exposes the account seam for the later in-app screen`() = runBlocking {
        assertTrue(runtime.initialize().getOrThrow().isSignedIn.not())
        signIn("user-a")

        assertEquals("user-a", runtime.sessions.state().owner?.userId)
        assertTrue(runtime.sessions.state().isSignedIn)
    }

    // ------------------------------------------------------------------
    // Offer capture
    // ------------------------------------------------------------------

    @Test
    fun `a new offer card is captured once and drained after it was persisted`() = runBlocking {
        signIn("user-a")
        val observedByDrain = mutableListOf<List<String>>()
        drainBehavior.beforeDrain = {
            observedByDrain += pending("user-a", OFFER).map { it.clientEventId }
        }

        val job = runtime.onOfferPublished(evaluation(), isUpgrade = false)
        assertNotNull("a signed-in driver must capture the offer", job)
        withTimeout(10_000) { job!!.join() }

        assertEquals(
            "the drain must run after the capture is durable, not before",
            listOf(listOf("evt-1")),
            observedByDrain
        )
        assertEquals(1, drainBehavior.calls.get())
        assertEquals(listOf("evt-1"), pending("user-a", OFFER).map { it.clientEventId })
    }

    @Test
    fun `an upgrade frame of the same card captures nothing and does not drain`() = runBlocking {
        signIn("user-a")

        assertNull(runtime.onOfferPublished(evaluation(13.0), isUpgrade = true))

        assertTrue(pending("user-a", OFFER).isEmpty())
        assertEquals(0, drainBehavior.calls.get())
    }

    @Test
    fun `a guest offer captures nothing and never reaches the transport`() = runBlocking {
        assertNull(runtime.onOfferPublished(evaluation(), isUpgrade = false))
        assertNull(runtime.onTripCompleted(completedTrip()) {})

        assertEquals(0, drainBehavior.calls.get())
        assertTrue(transport.recorded.isEmpty())
    }

    // ------------------------------------------------------------------
    // Completed trip attribution
    // ------------------------------------------------------------------

    @Test
    fun `the completed trip is captured for the origin owner after the account switched`() = runBlocking {
        signIn("user-a")
        val offerJob = runtime.onOfferPublished(evaluation(), isUpgrade = false)!!

        // The account changes while the offer write and/or the trip are still in
        // flight; the trip must stay with the owner pinned at the offer.
        signIn("user-b")
        val tripJob = runtime.onTripCompleted(completedTrip()) {}
        assertNotNull("the pinned origin must capture the trip", tripJob)

        withTimeout(10_000) {
            offerJob.join()
            tripJob!!.join()
        }

        // Event ids are allocated in dispatch order, so only the destination and the
        // count are contractual here.
        assertEquals(1, pending("user-a", OFFER).size)
        assertEquals(1, pending("user-a", COMPLETED_TRIP).size)
        assertTrue("another account must never receive them", pending("user-b", OFFER).isEmpty())
        assertTrue("another account must never receive them", pending("user-b", COMPLETED_TRIP).isEmpty())
    }

    @Test
    fun `capture ordering is decided when the card appears, not when the write runs`() = runBlocking {
        signIn("user-a")
        // The offer write is submitted but not awaited, exactly like the OCR
        // publish path: the origin snapshot must already be pinned.
        runtime.onOfferPublished(evaluation(), isUpgrade = false)

        signIn("user-b")

        val tripOrigin = runtime.onTripCompleted(completedTrip()) {}
        assertNotNull(tripOrigin)
        withTimeout(10_000) { tripOrigin!!.join() }

        assertEquals(1, pending("user-a", COMPLETED_TRIP).size)
        assertTrue(pending("user-b", COMPLETED_TRIP).isEmpty())
    }

    @Test
    fun `a deliberate sign-out ends ownership for the next trip`() = runBlocking {
        signIn("user-a")
        runtime.onOfferPublished(evaluation(), isUpgrade = false)!!
        sessions.signOut().getOrThrow()

        assertNull(runtime.onOfferPublished(evaluation(), isUpgrade = false))
        assertNull(runtime.onTripCompleted(completedTrip()) {})

        assertTrue(pending("user-a", COMPLETED_TRIP).isEmpty())
    }

    @Test
    fun `a bound completion goes only to the private queue, never to the public analytics`() = runBlocking {
        signIn("user-a")
        runtime.onOfferPublished(evaluation(), isUpgrade = false)!!.join()
        val legacyWrites = AtomicInteger()

        val job = runtime.onTripCompleted(completedTrip()) { legacyWrites.incrementAndGet() }

        assertNotNull("a private-origin completion must be captured privately", job)
        withTimeout(10_000) { job!!.join() }
        assertEquals(
            "the private cutover must not dual-write the public analytics",
            0,
            legacyWrites.get()
        )
        assertEquals(1, pending("user-a", COMPLETED_TRIP).size)
        assertTrue("no public table may be written", transport.restPosts().isEmpty())
    }

    @Test
    fun `a guest completion keeps the pre-existing public analytics write`() = runBlocking {
        val legacyWrites = AtomicInteger()

        assertNull(runtime.onTripCompleted(completedTrip()) { legacyWrites.incrementAndGet() })

        assertEquals("a guest completion has no private owner", 1, legacyWrites.get())
        assertTrue(pending("user-a", COMPLETED_TRIP).isEmpty())
    }

    @Test
    fun `the destination is claimed before dispatch and never downgraded after an account switch`() = runBlocking {
        signIn("user-a")
        runtime.onOfferPublished(evaluation(), isUpgrade = false)!!.join()
        signIn("user-b")

        val route = runtime.claimCompletedTrip(completedTrip())

        assertEquals(
            DriverHistoryTripRoute.Private(
                DriverHistoryCaptureOrigin(TEST_PROJECT_URL, "user-a")
            ),
            route
        )
        val legacyWrites = AtomicInteger()
        withTimeout(10_000) {
            runtime.onTripCompleted(completedTrip()) { legacyWrites.incrementAndGet() }!!.join()
        }
        assertEquals("the claimed route cannot be re-decided", 0, legacyWrites.get())
        assertEquals(1, pending("user-a", COMPLETED_TRIP).size)
        assertTrue(pending("user-b", COMPLETED_TRIP).isEmpty())
    }

    @Test
    fun `an enqueue failure never falls back to the public analytics write`() = runBlocking {
        signIn("user-a")
        val brokenRoot = File(root, "broken-trip-root").apply { writeText("not a directory") }
        val broken = runtimeFor(DriverHistoryCaptureQueue(brokenRoot), drainBehavior::drain)
        assertNotNull(broken.onOfferPublished(evaluation(), isUpgrade = false))
        val legacyWrites = AtomicInteger()

        val job = broken.onTripCompleted(completedTrip()) { legacyWrites.incrementAndGet() }

        assertNotNull(job)
        withTimeout(10_000) { job!!.join() }
        assertEquals(
            "a failed private write must not downgrade to the public table",
            0,
            legacyWrites.get()
        )
        assertTrue(
            synchronized(failures) { failures.any { it.contains("completed trip") } }
        )
    }

    @Test
    fun `a repeated completion callback keeps the private route and stays idempotent`() = runBlocking {
        signIn("user-a")
        runtime.onOfferPublished(evaluation(), isUpgrade = false)!!.join()
        val legacyWrites = AtomicInteger()

        withTimeout(10_000) {
            runtime.onTripCompleted(completedTrip()) { legacyWrites.incrementAndGet() }!!.join()
            runtime.onTripCompleted(completedTrip()) { legacyWrites.incrementAndGet() }!!.join()
        }

        assertEquals("a repeated callback must not downgrade the route", 0, legacyWrites.get())
        assertEquals(
            "the same trip must not be captured twice",
            1,
            pending("user-a", COMPLETED_TRIP).size
        )
    }

    @Test
    fun `a later completion without a private origin keeps the legacy public path`() = runBlocking {
        signIn("user-a")
        runtime.onOfferPublished(evaluation(), isUpgrade = false)!!.join()
        withTimeout(10_000) { runtime.onTripCompleted(completedTrip()) {}!!.join() }
        val legacyWrites = AtomicInteger()

        val laterTrip = completedTrip().copy(
            startedAt = NOW_EPOCH_MILLIS + 60_000L,
            completedAt = NOW_EPOCH_MILLIS + 3_600_000L
        )

        assertNull(runtime.onTripCompleted(laterTrip) { legacyWrites.incrementAndGet() })

        assertEquals("an unbound completion is genuinely legacy", 1, legacyWrites.get())
        assertEquals(1, pending("user-a", COMPLETED_TRIP).size)
    }

    // ------------------------------------------------------------------
    // Drain scheduling
    // ------------------------------------------------------------------

    @Test
    fun `an already running drain is retried so new captures are not stranded`() = runBlocking {
        drainBehavior.results += Result.success(
            DriverHistoryDrainResult.AlreadyRunning(TEST_PROJECT_URL, "user-a")
        )
        drainBehavior.results += Result.success(
            DriverHistoryDrainResult.AlreadyRunning(TEST_PROJECT_URL, "user-a")
        )
        drainBehavior.results += Result.success(
            DriverHistoryDrainResult.Completed(TEST_PROJECT_URL, "user-a", uploaded = 1, pending = 0)
        )

        val result = runtime.drainNow().getOrThrow()

        assertEquals(DriverHistoryDrainResult.Completed(TEST_PROJECT_URL, "user-a", 1, 0), result)
        assertEquals("the pass must be retried until it can run", 3, drainBehavior.calls.get())
    }

    @Test
    fun `an endless already running drain is bounded and leaves the captures queued`() = runBlocking {
        repeat(5) {
            drainBehavior.results += Result.success(
                DriverHistoryDrainResult.AlreadyRunning(TEST_PROJECT_URL, "user-a")
            )
        }

        val result = runtime.drainNow().getOrThrow()

        assertTrue("expected AlreadyRunning, was $result", result is DriverHistoryDrainResult.AlreadyRunning)
        assertEquals(3, drainBehavior.calls.get())
    }

    @Test
    fun `a resume or reconnect kick drains queued captures`() = runBlocking {
        signIn("user-a")
        runtime.onOfferPublished(evaluation(), isUpgrade = false)!!.join()
        drainBehavior.calls.set(0)

        runtime.requestDrain().join()

        assertEquals(1, drainBehavior.calls.get())
    }

    @Test
    fun `a failed capture is reported without crashing the runtime scope`() = runBlocking {
        signIn("user-a")
        val brokenRoot = File(root, "broken-root").apply { writeText("not a directory") }
        val broken = runtimeFor(DriverHistoryCaptureQueue(brokenRoot), drainBehavior::drain)

        val job = broken.onOfferPublished(evaluation(), isUpgrade = false)
        assertNotNull(job)
        withTimeout(10_000) { job!!.join() }

        assertEquals(0, drainBehavior.calls.get())
        assertEquals(1, synchronized(failures) { failures.size })
    }

    // ------------------------------------------------------------------
    // Narrow integration: real sync uploads the captured records
    // ------------------------------------------------------------------

    @Test
    fun `captured offers and trips are uploaded only to the private tables`() = runBlocking {
        signIn("user-a")
        val sync = DriverHistorySync(sessions, queue, client)
        val integrated = runtimeFor(queue, sync::drain)

        val offerJob = integrated.onOfferPublished(evaluation(), isUpgrade = false)!!
        withTimeout(10_000) { offerJob.join() }
        val tripJob = integrated.onTripCompleted(completedTrip()) {}!!
        withTimeout(10_000) { tripJob.join() }

        val posts = transport.restPosts()
        assertEquals(2, posts.size)
        assertTrue(
            posts.toString(),
            posts[0].url.startsWith("$TEST_PROJECT_URL/rest/v1/driver_offers")
        )
        assertTrue(
            posts.toString(),
            posts[1].url.startsWith("$TEST_PROJECT_URL/rest/v1/driver_completed_trips")
        )
        assertTrue(
            "the private path must never write the legacy public tables",
            posts.none { it.url.contains("/rest/v1/completed_trips") }
        )
        assertTrue(pending("user-a", OFFER).isEmpty())
        assertTrue(pending("user-a", COMPLETED_TRIP).isEmpty())
        assertTrue(synchronized(failures) { failures.isEmpty() })
    }

    private fun evaluation(fare: Double = 12.5) = TripEvaluation(
        offer = OfferData(
            pay = fare,
            pickupDistanceKm = 1.2,
            pickupDurationMinutes = 3,
            tripDistanceKm = 8.4,
            tripDurationMinutes = 21,
            distanceKm = 9.6,
            estimatedDurationMinutes = 24,
            rawText = "UberX 12.50"
        ),
        metrics = CalculationMetrics(
            pay = fare,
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

    /** Scripted drain seam: counts passes, records the queue state and can be told to fail. */
    private class DrainBehavior {
        val calls = AtomicInteger()
        val results: ArrayDeque<Result<DriverHistoryDrainResult>> = ArrayDeque()
        var beforeDrain: (() -> Unit)? = null

        suspend fun drain(): Result<DriverHistoryDrainResult> {
            calls.incrementAndGet()
            beforeDrain?.invoke()
            if (results.isNotEmpty()) return results.removeFirst()
            return Result.success(
                DriverHistoryDrainResult.Completed(TEST_PROJECT_URL, "user-a", uploaded = 0, pending = 0)
            )
        }
    }
}
