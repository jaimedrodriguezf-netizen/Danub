package com.uberprofit.calculator.data.remote

import com.uberprofit.calculator.domain.CompletedTripRecord
import com.uberprofit.calculator.domain.TripEvaluation
import java.time.Instant
import java.util.UUID

/**
 * The immutable attribution a capture is written with: the project that issued
 * the session and the driver the server will own the row for.
 *
 * It is not a credential and carries no tokens, so it is safe to keep in memory
 * and to persist beside a queued capture.
 */
data class DriverHistoryCaptureOrigin(
    val endpoint: String,
    val ownerId: String
)

/**
 * Owner-bound capture wiring between the OCR flow and the durable queue
 * (spec S2/S5, task T2).
 *
 * Why this exists: [DriverHistorySync.captureOffer] snapshots the *current*
 * sign-in at call time, which is exactly right for an offer that appears while
 * the driver is signed in. A completed trip is different - it is reported
 * minutes later, after the phone may have gone offline, the token may have
 * expired or another driver may have signed in. Re-reading the active account at
 * completion time would attribute the trip to whoever happens to be signed in
 * then, so the flow instead opens with one synchronous owner snapshot and pins it
 * until the trip completes:
 *
 *  1. [beginNewOfferFlow] runs on the OCR publish path, in the same frame that
 *     creates the HUD offer. It takes exactly one [DriverHistorySessionController.captureOwner]
 *     snapshot and pins it. A guest publish pins "nobody", which also drops an
 *     older pin so a later signed-in account can never inherit it.
 *  2. [captureOffer] writes that offer into the pinned `(endpoint, ownerId)`
 *     partition. The write may run later, but it can never be re-attributed,
 *     because the origin is an argument and not a fresh sign-in read.
 *  3. [completeTripFlow] takes the pinned origin once and clears it, so exactly
 *     one completed trip inherits it and a later trip never reuses a stale owner.
 *  4. [captureCompletedTrip] writes the trip into that same partition, so the
 *     trip is durable and uploadable by its own owner even when the driver is
 *     offline, expired or signed out at completion time.
 *
 * Invariants:
 *  * A capture with no origin (guest, or a trip whose flow never pinned one) is
 *    never written anywhere. There is no fallback to the current account and no
 *    write to the legacy public history tables.
 *  * The destination is exclusive, not additive: a completion that carries a
 *    pinned origin is private-only, and the pre-existing public `completed_trips`
 *    analytics write belongs to the genuinely legacy/guest completions that were
 *    never bound to a private origin. See
 *    [DriverHistoryRuntime.claimCompletedTrip] for the single decision point.
 *  * Records are only ever read back by the exact account and project that owns
 *    the partition, so a later account never sees or uploads them.
 *  * The queue keeps every unacknowledged record, so offline, expiry and process
 *    death never drop a capture that already returned success.
 *  * Payload mapping is 1:1 with the private table contract; `owner_id` is never
 *    part of a write DTO (the server assigns it from the authenticated session).
 *
 * Threading: the pin transitions are synchronous and cheap, so they can be called
 * from the OCR publish path. [captureOffer] and [captureCompletedTrip] perform
 * blocking file I/O and must be called off the main thread.
 */
class DriverHistoryCaptureBinding(
    private val sessions: DriverHistorySessionController,
    private val queue: DriverHistoryCaptureQueue,
    private val appVersion: String? = null,
    private val deviceInfo: String? = null,
    private val nowEpochMillis: () -> Long = { System.currentTimeMillis() },
    private val newClientEventId: () -> String = { UUID.randomUUID().toString() }
) {

    /** Guards [pinnedOrigin] so a publish and a completion can never interleave. */
    private val pinLock = Any()

    @Volatile
    private var pinned: DriverHistoryCaptureOrigin? = null

    /** The origin of the trip flow in progress, or `null` when no flow is open. */
    val pinnedOrigin: DriverHistoryCaptureOrigin?
        get() = pinned

    /**
     * Opens the flow for a newly published offer card: one synchronous owner
     * snapshot, pinned until the trip completes.
     *
     * Returns `null` when nobody is signed in; the pin is then cleared as well, so
     * a guest card can never hand its trip to a later account. Never suspends and
     * never touches the file system, so the OCR path cannot lose an offer because
     * the write (or a sign-in read) happened after an account switch.
     */
    fun beginNewOfferFlow(): DriverHistoryCaptureOrigin? = synchronized(pinLock) {
        val origin = sessions.captureOwner()?.let { owner ->
            DriverHistoryCaptureOrigin(endpoint = owner.endpoint, ownerId = owner.userId)
        }
        pinned = origin
        origin
    }

    /**
     * Takes the origin pinned by the offer that opened the trip being completed and
     * clears it, so one offer can only ever hand over one trip.
     */
    fun completeTripFlow(): DriverHistoryCaptureOrigin? = synchronized(pinLock) {
        val origin = pinned
        pinned = null
        origin
    }

    /**
     * Durably queues [evaluation] as an offer capture in [origin]'s partition.
     * Blocking file I/O: call it off the main thread.
     */
    fun captureOffer(
        evaluation: TripEvaluation,
        origin: DriverHistoryCaptureOrigin
    ): Result<DriverHistoryCaptureRecord> =
        queue.enqueue(origin.endpoint, origin.ownerId, offerEvent(evaluation))

    /**
     * Durably queues [record] as the completed-trip capture of [origin]'s
     * partition. [clientEventId] is the caller's already-issued stable identity for
     * this trip, so a repeated completion callback re-enqueues the same record (an
     * idempotent no-op) instead of creating a second row. Blocking file I/O: call it
     * off the main thread.
     */
    fun captureCompletedTrip(
        record: CompletedTripRecord,
        origin: DriverHistoryCaptureOrigin,
        clientEventId: String
    ): Result<DriverHistoryCaptureRecord> =
        queue.enqueue(
            origin.endpoint,
            origin.ownerId,
            DriverHistoryCaptureEvent.CompletedTrip(record.toCompletedTripWrite(clientEventId))
        )

    private fun offerEvent(evaluation: TripEvaluation): DriverHistoryCaptureEvent =
        DriverHistoryCaptureEvent.Offer(evaluation.toOfferWrite())

    /** Available offer data mapped 1:1 onto the private `driver_offers` contract. */
    private fun TripEvaluation.toOfferWrite(): DriverOfferWrite = DriverOfferWrite(
        clientEventId = newClientEventId(),
        timestamp = nowEpochMillis(),
        fare = offer.pay,
        totalDistanceKm = metrics.totalDistanceKm,
        totalDurationMin = metrics.totalDurationMinutes,
        operatingCost = metrics.operatingCost,
        netProfit = metrics.netProfit,
        marginPercentage = metrics.profitMarginPercentage,
        netRatePerKm = metrics.netRatePerKm,
        hourlyRate = metrics.effectiveHourlyRate,
        category = category.name,
        isProfitable = isProfitable,
        pickupDistanceKm = offer.pickupDistanceKm,
        pickupDurationMin = offer.pickupDurationMinutes,
        tripDistanceKm = offer.tripDistanceKm,
        tripDurationMin = offer.tripDurationMinutes,
        rawText = offer.rawText.takeIf { it.isNotBlank() },
        localId = null,
        createdAt = null
    )

    /**
     * Available completed-trip data mapped 1:1 onto the private
     * `driver_completed_trips` contract. Timestamps use the UTC ISO-8601 instant
     * form the server column expects.
     */
    private fun CompletedTripRecord.toCompletedTripWrite(clientEventId: String): DriverCompletedTripWrite =
        DriverCompletedTripWrite(
            clientEventId = clientEventId,
            estimatedPay = estimatedPay,
            actualPay = actualPay,
            estimatedDistanceKm = estimatedDistanceKm,
            estimatedDurationMin = estimatedDurationMin,
            actualDurationMin = actualDurationMin,
            profitCategory = profitCategory,
            startedAt = Instant.ofEpochMilli(startedAt).toString(),
            completedAt = Instant.ofEpochMilli(completedAt).toString(),
            driverVerdict = driverVerdict,
            driverNotes = driverNotes,
            offerRawText = offerRawText,
            appVersion = appVersion,
            deviceInfo = deviceInfo
        )
}
