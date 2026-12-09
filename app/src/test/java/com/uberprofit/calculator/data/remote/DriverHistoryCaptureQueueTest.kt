package com.uberprofit.calculator.data.remote

import com.uberprofit.calculator.data.remote.DriverHistoryCaptureKind.COMPLETED_TRIP
import com.uberprofit.calculator.data.remote.DriverHistoryCaptureKind.OFFER
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * Behaviour tests for the standalone offline capture queue (spec S2, S5).
 *
 * Everything is exercised through the public queue API on a scratch directory
 * outside the worktree. The only file-system access is fault injection
 * (corrupted / tampered records) and generic discovery of whatever files the
 * queue persisted, never an assumed internal layout.
 */
class DriverHistoryCaptureQueueTest {

    private lateinit var root: File

    private val endpoint = "https://project-a.supabase.co"
    private val otherEndpoint = "https://project-b.supabase.co"
    private val owner = "owner-a"
    private val otherOwner = "owner-b"

    @Before
    fun setUp() {
        root = Files.createTempDirectory("driver-history-capture-queue").toFile()
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun queue() = DriverHistoryCaptureQueue(root)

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

    private fun recordFiles(): List<File> =
        root.walkTopDown().filter { it.isFile && it.name.endsWith(".json") }.toList()

    @Test
    fun `offer and completed trip captures survive reopening the queue`() {
        val offer = offerWrite("evt-offer-1")
        val trip = completedTripWrite("evt-trip-1")
        val queuedOffer = queue().enqueueOffer(endpoint, owner, offer, queuedAtEpochMillis = 1_000).getOrThrow()
        val queuedTrip = queue()
            .enqueueCompletedTrip(endpoint, owner, trip, queuedAtEpochMillis = 2_000)
            .getOrThrow()

        val reopened = queue()
        val offers = reopened.pending(endpoint, owner, OFFER).getOrThrow()
        val trips = reopened.pending(endpoint, owner, COMPLETED_TRIP).getOrThrow()

        assertEquals(
            listOf(DriverHistoryCaptureRecord(endpoint, owner, 1_000, DriverHistoryCaptureEvent.Offer(offer))),
            offers
        )
        assertEquals(
            listOf(DriverHistoryCaptureRecord(endpoint, owner, 2_000, DriverHistoryCaptureEvent.CompletedTrip(trip))),
            trips
        )
        assertEquals(queuedOffer, offers.single())
        assertEquals(queuedTrip, trips.single())
        assertEquals("evt-offer-1", offers.single().clientEventId)
        assertEquals(OFFER, offers.single().kind)
        assertEquals(COMPLETED_TRIP, trips.single().kind)
    }

    @Test
    fun `pending never returns another owner's events`() {
        queue().enqueueOffer(endpoint, owner, offerWrite("evt-a"), queuedAtEpochMillis = 1).getOrThrow()
        queue().enqueueOffer(endpoint, otherOwner, offerWrite("evt-b"), queuedAtEpochMillis = 2).getOrThrow()

        val ownerPending = queue().pending(endpoint, owner, OFFER).getOrThrow()
        val otherPending = queue().pending(endpoint, otherOwner, OFFER).getOrThrow()

        assertEquals(listOf("evt-a"), ownerPending.map { it.clientEventId })
        assertEquals(listOf(owner), ownerPending.map { it.ownerId })
        assertEquals(listOf("evt-b"), otherPending.map { it.clientEventId })
        assertEquals(listOf(otherOwner), otherPending.map { it.ownerId })
        assertTrue(queue().pending(endpoint, "owner-unknown", OFFER).getOrThrow().isEmpty())
    }

    @Test
    fun `pending is bound to the endpoint partition that captured the event`() {
        queue().enqueueOffer(endpoint, owner, offerWrite("evt-a"), queuedAtEpochMillis = 1).getOrThrow()
        queue().enqueueOffer(otherEndpoint, owner, offerWrite("evt-b"), queuedAtEpochMillis = 2).getOrThrow()

        assertEquals(
            listOf("evt-a"),
            queue().pending(endpoint, owner, OFFER).getOrThrow().map { it.clientEventId }
        )
        assertEquals(
            listOf("evt-b"),
            queue().pending(otherEndpoint, owner, OFFER).getOrThrow().map { it.clientEventId }
        )
        // A cosmetic trailing slash must stay in the same immutable partition.
        assertEquals(
            listOf("evt-a"),
            queue().pending("$endpoint/", owner, OFFER).getOrThrow().map { it.clientEventId }
        )
        assertTrue(queue().pending("https://project-c.supabase.co", owner, OFFER).getOrThrow().isEmpty())
    }

    @Test
    fun `acknowledging removes only the scoped owner endpoint and kind record`() {
        queue().enqueueOffer(endpoint, owner, offerWrite("evt-shared"), queuedAtEpochMillis = 1).getOrThrow()
        queue().enqueueOffer(endpoint, otherOwner, offerWrite("evt-shared"), queuedAtEpochMillis = 2).getOrThrow()
        queue()
            .enqueueCompletedTrip(endpoint, owner, completedTripWrite("evt-shared"), queuedAtEpochMillis = 3)
            .getOrThrow()
        queue().enqueueOffer(otherEndpoint, owner, offerWrite("evt-shared"), queuedAtEpochMillis = 4).getOrThrow()

        assertTrue(queue().acknowledge(endpoint, owner, OFFER, "evt-shared").getOrThrow())

        assertTrue(queue().pending(endpoint, owner, OFFER).getOrThrow().isEmpty())
        assertEquals(
            listOf("evt-shared"),
            queue().pending(endpoint, otherOwner, OFFER).getOrThrow().map { it.clientEventId }
        )
        assertEquals(
            listOf("evt-shared"),
            queue().pending(endpoint, owner, COMPLETED_TRIP).getOrThrow().map { it.clientEventId }
        )
        assertEquals(
            listOf("evt-shared"),
            queue().pending(otherEndpoint, owner, OFFER).getOrThrow().map { it.clientEventId }
        )
        assertFalse(queue().acknowledge(otherEndpoint, owner, OFFER, "evt-unknown").getOrThrow())
    }

    @Test
    fun `acknowledging a forged record does not cross the owner partition`() {
        val queued = queue().enqueueOffer(endpoint, owner, offerWrite("evt-a"), queuedAtEpochMillis = 1).getOrThrow()

        assertFalse(queue().acknowledge(queued.copy(ownerId = otherOwner)).getOrThrow())
        assertFalse(queue().acknowledge(queued.copy(endpoint = otherEndpoint)).getOrThrow())

        assertEquals(
            listOf("evt-a"),
            queue().pending(endpoint, owner, OFFER).getOrThrow().map { it.clientEventId }
        )
    }

    @Test
    fun `acknowledged captures stay acknowledged after reopening the queue`() {
        queue().enqueueOffer(endpoint, owner, offerWrite("evt-a"), queuedAtEpochMillis = 1).getOrThrow()

        assertTrue(queue().acknowledge(endpoint, owner, OFFER, "evt-a").getOrThrow())

        assertTrue(queue().pending(endpoint, owner, OFFER).getOrThrow().isEmpty())
        assertFalse(queue().acknowledge(endpoint, owner, OFFER, "evt-a").getOrThrow())
        assertTrue(queue().pending(endpoint, owner, OFFER).getOrThrow().isEmpty())
        assertTrue(recordFiles().isEmpty())
    }

    @Test
    fun `padded event ids are rejected without disturbing existing captures`() {
        queue().enqueueOffer(endpoint, owner, offerWrite("evt-kept"), queuedAtEpochMillis = 1).getOrThrow()

        val failure = queue().enqueueOffer(endpoint, owner, offerWrite(" evt-new ")).exceptionOrNull()
        val ackFailure = queue().acknowledge(endpoint, owner, OFFER, " evt-kept ").exceptionOrNull()

        val expectedMessage = "clientEventId must not have surrounding whitespace for a driver history capture"
        assertTrue(failure is IllegalArgumentException)
        assertEquals(expectedMessage, failure?.message)
        assertTrue(ackFailure is IllegalArgumentException)
        assertEquals(expectedMessage, ackFailure?.message)
        assertEquals(1, recordFiles().size)
        assertEquals(listOf("evt-kept"), queue().pending(endpoint, owner, OFFER).getOrThrow().map { it.clientEventId })
    }

    @Test
    fun `re-enqueueing the same event keeps one record with its original id and payload`() {
        val first = queue()
            .enqueueOffer(endpoint, owner, offerWrite("evt-stable", fare = 12.5), queuedAtEpochMillis = 1_000)
            .getOrThrow()
        val again = queue()
            .enqueueOffer(endpoint, owner, offerWrite("evt-stable", fare = 99.0), queuedAtEpochMillis = 5_000)
            .getOrThrow()

        assertEquals("evt-stable", first.clientEventId)
        assertEquals(first, again)

        val pending = queue().pending(endpoint, owner, OFFER).getOrThrow()
        assertEquals(1, pending.size)
        assertEquals(first, pending.single())
        val stored = (pending.single().event as DriverHistoryCaptureEvent.Offer).write
        assertEquals(12.5, stored.fare, 0.0)
    }

    @Test
    fun `blank owner endpoint or event id is rejected without writing anything`() {
        val blankOwner = queue().enqueueOffer(endpoint, " ", offerWrite("evt-a"), queuedAtEpochMillis = 1)
        val blankEndpoint = queue().enqueueOffer(" ", owner, offerWrite("evt-a"), queuedAtEpochMillis = 1)
        val blankEvent = queue().enqueueOffer(endpoint, owner, offerWrite("  "), queuedAtEpochMillis = 1)
        val blankTripOwner = queue()
            .enqueueCompletedTrip(endpoint, "", completedTripWrite("evt-b"), queuedAtEpochMillis = 1)
        val blankPendingOwner = queue().pending(endpoint, "", OFFER)
        val blankAckEvent = queue().acknowledge(endpoint, owner, OFFER, " ")

        listOf(blankOwner, blankEndpoint, blankEvent, blankTripOwner, blankPendingOwner, blankAckEvent)
            .forEach { result ->
                assertTrue("expected rejection, was $result", result.exceptionOrNull() is IllegalArgumentException)
            }
        assertTrue(root.listFiles()!!.isEmpty())
    }

    @Test
    fun `a corrupted record fails the pending read explicitly`() {
        queue().enqueueOffer(endpoint, owner, offerWrite("evt-a"), queuedAtEpochMillis = 1).getOrThrow()
        val stored = recordFiles().single()
        stored.writeText("{ truncated")

        val failure = queue().pending(endpoint, owner, OFFER).exceptionOrNull()

        assertTrue("expected IOException, was $failure", failure is IOException)
        assertTrue(
            "message must name the corrupted record: ${failure?.message}",
            failure?.message?.contains("corrupt") == true
        )
        assertTrue("message must name the file: ${failure?.message}", failure?.message?.contains(stored.name) == true)
    }

    @Test
    fun `a record whose payload was edited fails the pending read explicitly`() {
        queue().enqueueOffer(endpoint, owner, offerWrite("evt-a"), queuedAtEpochMillis = 1).getOrThrow()
        val stored = recordFiles().single()
        stored.writeText(stored.readText().replace(",\"fare\":12.5", ""))

        val failure = queue().pending(endpoint, owner, OFFER).exceptionOrNull()

        assertTrue("expected IOException, was $failure", failure is IOException)
        assertTrue(
            "message must report the payload digest mismatch: ${failure?.message}",
            failure?.message?.contains("corrupt") == true
        )
    }

    @Test
    fun `a record that claims another owner is never served or acknowledged`() {
        queue().enqueueOffer(endpoint, owner, offerWrite("evt-a"), queuedAtEpochMillis = 1).getOrThrow()
        val stored = recordFiles().single()
        stored.writeText(stored.readText().replace("\"owner_id\":\"$owner\"", "\"owner_id\":\"$otherOwner\""))

        val failure = queue().pending(endpoint, owner, OFFER).exceptionOrNull()
        assertTrue("expected IOException, was $failure", failure is IOException)
        assertTrue(
            "message must report the partition mismatch: ${failure?.message}",
            failure?.message?.contains("corrupt") == true
        )

        assertTrue(queue().pending(endpoint, otherOwner, OFFER).getOrThrow().isEmpty())
        assertFalse(queue().acknowledge(endpoint, otherOwner, OFFER, "evt-a").getOrThrow())
    }

    @Test
    fun `enqueue reports an io failure instead of dropping the capture`() {
        val fileRoot = File(root, "not-a-directory")
        fileRoot.writeText("x")

        val failure = DriverHistoryCaptureQueue(fileRoot)
            .enqueueOffer(endpoint, owner, offerWrite("evt-a"), queuedAtEpochMillis = 1)
            .exceptionOrNull()

        assertTrue("expected IOException, was $failure", failure is IOException)
        assertEquals("x", fileRoot.readText())
    }
}
