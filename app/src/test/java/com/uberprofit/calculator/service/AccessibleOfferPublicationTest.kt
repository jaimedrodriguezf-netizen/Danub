package com.uberprofit.calculator.service

import com.uberprofit.calculator.data.remote.DriverHistoryCaptureKind.COMPLETED_TRIP
import com.uberprofit.calculator.data.remote.DriverHistoryCaptureKind.OFFER
import com.uberprofit.calculator.data.remote.DriverHistoryCaptureOrigin
import com.uberprofit.calculator.data.remote.DriverHistoryCaptureQueue
import com.uberprofit.calculator.data.remote.DriverHistoryClient
import com.uberprofit.calculator.data.remote.DriverHistoryDrainResult
import com.uberprofit.calculator.data.remote.DriverHistoryRuntime
import com.uberprofit.calculator.data.remote.DriverHistorySessionController
import com.uberprofit.calculator.data.remote.DriverHistoryTripRoute
import com.uberprofit.calculator.data.remote.NOW_EPOCH_MILLIS
import com.uberprofit.calculator.data.remote.NOW_EPOCH_SECONDS
import com.uberprofit.calculator.data.remote.SupabaseConfig
import com.uberprofit.calculator.data.remote.TEST_ANON_KEY
import com.uberprofit.calculator.data.remote.TEST_PROJECT_URL
import com.uberprofit.calculator.data.remote.TestSessionStore
import com.uberprofit.calculator.data.remote.TestTransport
import com.uberprofit.calculator.domain.CalculationMetrics
import com.uberprofit.calculator.domain.Category
import com.uberprofit.calculator.domain.CompletedTripRecord
import com.uberprofit.calculator.domain.OfferData
import com.uberprofit.calculator.domain.TripEvaluation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

/**
 * Tests for cause 1 of odd/tasks/detection-misses.md (D1): the accessibility offer path must feed
 * the single trip state machine and the private history pin, and the same visible card must be
 * pinned and captured exactly once even when both the OCR and the accessibility path report it.
 *
 * The Android service classes cannot be instantiated on the JVM, so the behaviour is driven through
 * the public seams those paths use: [DriverHistoryRuntime.onOfferPublished] (both publish paths
 * call it with the same card reading) and [OcrScreenClassifier] (the precedence the accessibility
 * status update applies before it classifies an offer).
 */
class AccessibleOfferPublicationTest {

    private lateinit var root: File
    private lateinit var scope: CoroutineScope
    private val store = TestSessionStore()
    private val transport = TestTransport()
    private val ids = AtomicInteger()
    private val drainCalls = AtomicInteger()
    private val failures = mutableListOf<String>()
    private var clockMillis = NOW_EPOCH_MILLIS

    private val sessions: DriverHistorySessionController by lazy {
        DriverHistorySessionController(
            DriverHistoryClient(
                SupabaseConfig(TEST_PROJECT_URL, TEST_ANON_KEY),
                OkHttpClient.Builder().addInterceptor(transport.interceptor).build()
            ),
            store
        ) { NOW_EPOCH_SECONDS }
    }

    private val queue: DriverHistoryCaptureQueue by lazy { DriverHistoryCaptureQueue(root) }

    private val runtime: DriverHistoryRuntime by lazy {
        DriverHistoryRuntime(
            sessions = sessions,
            queue = queue,
            scope = scope,
            drain = {
                drainCalls.incrementAndGet()
                Result.success(
                    DriverHistoryDrainResult.Completed(TEST_PROJECT_URL, "user-a", uploaded = 0, pending = 0)
                )
            },
            ioContext = Dispatchers.Default,
            drainRetryDelayMillis = 0L,
            nowEpochMillis = { clockMillis },
            newClientEventId = { "evt-${ids.incrementAndGet()}" },
            reportFailure = { reason -> synchronized(failures) { failures += reason } }
        )
    }

    @Before
    fun setUp() {
        root = Files.createTempDirectory("accessible-offer-publication").toFile()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        scope.cancel()
        root.deleteRecursively()
    }

    private fun signIn(userId: String) = runBlocking {
        transport.replyUserId = userId
        sessions.signIn("$userId@example.com", "secret-password").getOrThrow()
    }

    private fun pending(ownerId: String, kind: com.uberprofit.calculator.data.remote.DriverHistoryCaptureKind) =
        DriverHistoryCaptureQueue(root).pending(TEST_PROJECT_URL, ownerId, kind).getOrThrow()

    // ------------------------------------------------------------------
    // D1: accessibility card feeds the trip flow exactly once
    // ------------------------------------------------------------------

    @Test
    fun testAccessibleCardIsPinnedOnceAndItsCompletionRoutesPrivately() = runBlocking {
        signIn("user-a")
        val card = evaluation()

        // The OCR path publishes the card first and pins its owner.
        val ocrJob = runtime.onOfferPublished(card, isUpgrade = false)
        assertNotNull("the OCR path must open the private flow", ocrJob)

        // The account changes while the card is still on screen, then the accessibility path
        // publishes the very same card.
        signIn("user-b")
        val accessibleJob = runtime.onOfferPublished(card, isUpgrade = false)
        assertNull("the same visible card must not be pinned a second time", accessibleJob)

        // The trip belongs to the owner pinned by the first publication.
        assertEquals(
            DriverHistoryTripRoute.Private(DriverHistoryCaptureOrigin(TEST_PROJECT_URL, "user-a")),
            runtime.claimCompletedTrip(completedTrip())
        )
        val legacyWrites = AtomicInteger()
        val tripJob = runtime.onTripCompleted(completedTrip()) { legacyWrites.incrementAndGet() }
        assertNotNull("the pinned flow must capture the completion privately", tripJob)

        withTimeout(10_000) {
            ocrJob!!.join()
            tripJob!!.join()
        }

        assertEquals("one card, one offer capture", 1, pending("user-a", OFFER).size)
        assertEquals(1, pending("user-a", COMPLETED_TRIP).size)
        assertTrue("the second account must never receive them", pending("user-b", OFFER).isEmpty())
        assertTrue("the second account must never receive them", pending("user-b", COMPLETED_TRIP).isEmpty())
        assertEquals(
            "a privately bound trip must not also reach the public analytics path",
            0,
            legacyWrites.get()
        )
        assertTrue("no public table may be written", transport.restPosts().isEmpty())
        assertTrue(synchronized(failures) { failures.isEmpty() })
    }

    @Test
    fun testCrossPathFareDivergenceDoesNotDuplicateOneVisibleCard() = runBlocking {
        signIn("user-a")

        // The OCR path and the accessibility path read the same screen with small differences.
        val ocrJob = runtime.onOfferPublished(evaluation(fare = 12.50), isUpgrade = false)
        assertNotNull(ocrJob)
        clockMillis += 1_000L
        val accessibleJob = runtime.onOfferPublished(evaluation(fare = 12.55), isUpgrade = false)

        assertNull("a small reading difference is still one card", accessibleJob)
        withTimeout(10_000) { ocrJob!!.join() }
        assertEquals("one visible card must capture once", 1, pending("user-a", OFFER).size)
    }

    @Test
    fun testDifferentCardSecondsLaterIsStillCaptured() = runBlocking {
        signIn("user-a")

        val first = runtime.onOfferPublished(evaluation(fare = 12.50), isUpgrade = false)
        assertNotNull(first)
        withTimeout(10_000) { first!!.join() }

        // A different, only slightly cheaper trip a few seconds later is a new card.
        clockMillis += 3_000L
        val second = runtime.onOfferPublished(evaluation(fare = 12.40), isUpgrade = false)

        assertNotNull("a different trip seconds later must still be captured", second)
        withTimeout(10_000) { second!!.join() }
        assertEquals(2, pending("user-a", OFFER).size)
    }

    @Test
    fun testSimilarCardLaterInTheShiftIsStillCaptured() = runBlocking {
        signIn("user-a")

        val first = runtime.onOfferPublished(evaluation(fare = 12.50), isUpgrade = false)
        assertNotNull(first)
        withTimeout(10_000) { first!!.join() }

        // The driver rejected that card; a similar one appears well after the duplicate window.
        clockMillis += 60_000L
        val second = runtime.onOfferPublished(evaluation(fare = 12.50), isUpgrade = false)

        assertNotNull("a later similar offer is a new card", second)
        withTimeout(10_000) { second!!.join() }
        assertEquals(2, pending("user-a", OFFER).size)
    }

    @Test
    fun testCardAlreadyPublishedByOcrIsNotDuplicatedByTheAccessibilityPath() = runBlocking {
        signIn("user-a")
        val card = evaluation()

        val ocrJob = runtime.onOfferPublished(card, isUpgrade = false)
        val accessibleJob = runtime.onOfferPublished(card, isUpgrade = false)
        assertNotNull(ocrJob)
        assertNull("the accessibility path must not duplicate the OCR capture", accessibleJob)

        withTimeout(10_000) { ocrJob!!.join() }

        assertEquals(1, pending("user-a", OFFER).size)
        assertEquals("only the publication that captured may kick a drain", 1, drainCalls.get())
    }

    @Test
    fun testRepeatedAccessibilityFramesOfTheSameCardDoNotDuplicate() = runBlocking {
        signIn("user-a")
        val card = evaluation()

        val first = runtime.onOfferPublished(card, isUpgrade = false)
        assertNotNull("the first accessibility frame must open the flow", first)
        assertNull(runtime.onOfferPublished(card, isUpgrade = false))
        assertNull(runtime.onOfferPublished(card, isUpgrade = false))

        withTimeout(10_000) { first!!.join() }

        assertEquals("repeated frames of one card capture once", 1, pending("user-a", OFFER).size)
        assertEquals(1, drainCalls.get())
    }

    @Test
    fun testALaterIdenticalCardAfterACompletedTripIsStillCaptured() = runBlocking {
        signIn("user-a")
        val card = evaluation()

        val firstOffer = runtime.onOfferPublished(card, isUpgrade = false)
        assertNotNull(firstOffer)
        val firstTrip = runtime.onTripCompleted(completedTrip()) {}
        assertNotNull(firstTrip)
        withTimeout(10_000) {
            firstOffer!!.join()
            firstTrip!!.join()
        }

        // The identical card appears again once the previous flow was consumed by the
        // completion; it is a genuinely new offer and must be captured.
        val secondOffer = runtime.onOfferPublished(card, isUpgrade = false)
        assertNotNull("a later identical card starts a new flow", secondOffer)
        val secondTrip = runtime.onTripCompleted(
            completedTrip().copy(
                startedAt = NOW_EPOCH_MILLIS + 120_000L,
                completedAt = NOW_EPOCH_MILLIS + 1_320_000L
            )
        ) {}
        assertNotNull("the second trip inherits the second pin", secondTrip)
        withTimeout(10_000) {
            secondOffer!!.join()
            secondTrip!!.join()
        }

        assertEquals(2, pending("user-a", OFFER).size)
        assertEquals(2, pending("user-a", COMPLETED_TRIP).size)
        assertTrue("no public table may be written", transport.restPosts().isEmpty())
    }

    // ------------------------------------------------------------------
    // D1: completion markers win over offer classification on the accessibility path
    // ------------------------------------------------------------------

    @Test
    fun testCompletionSummaryIsNotClassifiedAsAnOfferForTheAccessibilityPath() {
        val classifier = OcrScreenClassifier()
        // A summary screen as read from the accessibility node tree: it still carries the
        // "UberX" marker, the fare, the metrics and the word "Aceptar" from the rating buttons.
        val summary = """
            Viaje finalizado
            UberX
            ${'$'}12.50
            9.6 km · 24 min
            Calificar al usuario
            Aceptar
        """.trimIndent()

        val classification = classifier.classify(summary)

        assertTrue(
            "the accessibility path must see this frame as a completion",
            classification.isCompletedScreen
        )
        assertFalse(
            "a completion summary must never be classified as an offer",
            classification.isOffer
        )
        assertTrue(
            "the offer marker is still present, so completion precedence is what decides",
            classification.hasTripMarker
        )
    }

    @Test
    fun testAccessibleOfferCardIsStillClassifiedAsAnOffer() {
        val classifier = OcrScreenClassifier()
        val card = """
            Nueva solicitud
            UberX
            ${'$'}12.50
            A 3 min (1.2 km)
            Viaje: 21 min (8.4 km)
            Aceptar
        """.trimIndent()

        val classification = classifier.classify(card)

        assertTrue(classification.isOffer)
        assertFalse(classification.isCompletedScreen)
    }

    // ------------------------------------------------------------------
    // Fixtures
    // ------------------------------------------------------------------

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
        driverNotes = null,
        offerRawText = "UberX 12.50"
    )
}
