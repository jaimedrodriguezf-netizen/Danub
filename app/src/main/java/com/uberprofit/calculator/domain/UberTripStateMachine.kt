package com.uberprofit.calculator.domain

enum class UberDriverState {
    UNKNOWN,
    OFFLINE,
    SEARCHING,
    OFFER_RECEIVED,
    IN_TRIP,
    TRIP_COMPLETED
}

data class CompletedTripRecord(
    val startedAt: Long,
    val completedAt: Long,
    val estimatedPay: Double,
    var actualPay: Double,
    val estimatedDistanceKm: Double,
    val estimatedDurationMin: Int,
    val actualDurationMin: Int,
    val profitCategory: String,
    var driverVerdict: String = "OK",
    var driverNotes: String? = null,
    val offerRawText: String? = null
)

/**
 * Trip lifecycle state machine shared by the OCR and accessibility detectors.
 *
 * Closing rules:
 *  - An explicit completion/rating screen closes the trip immediately.
 *  - Returning to the online/searching map is only a fallback: it must persist for
 *    [minEndStatePersistenceMs] before closing, and only when an accepted offer is bound to
 *    the trip. A single transient map frame never ends a trip.
 *  - Going offline/disconnected mid-trip is treated as a network/UI pause, not as completion.
 *  - An in-trip observation without an accepted offer never emits a ghost completed record;
 *    after a sustained online screen it is discarded and the state returns to SEARCHING.
 *
 * Every public entry point is synchronized because OCR and accessibility callbacks arrive on
 * different background dispatchers.
 */
class UberTripStateMachine(
    private val onStateChanged: ((oldState: UberDriverState, newState: UberDriverState) -> Unit)? = null,
    private val onTripCompleted: ((CompletedTripRecord) -> Unit)? = null,
    private val minEndStatePersistenceMs: Long = DEFAULT_MIN_END_STATE_PERSISTENCE_MS,
    private val minCompletionResidualScreenMs: Long = DEFAULT_MIN_COMPLETION_RESIDUAL_SCREEN_MS
) {
    var currentState: UberDriverState = UberDriverState.UNKNOWN
        private set

    var currentAcceptedOffer: TripEvaluation? = null
        private set

    var tripStartTimestamp: Long = 0L
        private set

    var lastCompletedTrip: CompletedTripRecord? = null
        private set

    /** Timestamp of the last reported completion, used to ignore residual text from that same screen. */
    private var lastCompletionAt: Long = 0L

    /** Online/searching-map observation first seen while still IN_TRIP. */
    private var pendingEndStateFirstSeenAt: Long = 0L

    @Synchronized
    fun onOfferDetected(evaluation: TripEvaluation) {
        if (currentState != UberDriverState.IN_TRIP) {
            currentAcceptedOffer = evaluation
            clearPendingEndState()
            transitionTo(UberDriverState.OFFER_RECEIVED)
        }
    }

    @Synchronized
    fun onInTripDetected(now: Long = System.currentTimeMillis()) {
        if (currentState == UberDriverState.IN_TRIP) {
            // The trip is still running, so any previous online-map frame was transient.
            clearPendingEndState()
            return
        }
        // A completion was just reported: the trip text still on that screen is residual.
        if (currentState == UberDriverState.TRIP_COMPLETED && now - lastCompletionAt < minCompletionResidualScreenMs) {
            return
        }
        tripStartTimestamp = now
        clearPendingEndState()
        transitionTo(UberDriverState.IN_TRIP)
    }

    /** Explicit Uber completion/rating/cash-collection screen. */
    @Synchronized
    fun onTripCompletedDetected(
        actualPay: Double? = null,
        notes: String? = null,
        now: Long = System.currentTimeMillis()
    ) {
        if (currentState == UberDriverState.IN_TRIP) {
            completeTrip(actualPay = actualPay, notes = notes, now = now)
            return
        }
        // If the in-trip map markers were missed (e.g. driver navigated with Waze/Maps in
        // foreground), an accepted offer plus an explicit completion screen still closes the trip.
        if (currentState == UberDriverState.OFFER_RECEIVED && currentAcceptedOffer != null) {
            if (lastCompletionAt > 0L && now - lastCompletionAt < minCompletionResidualScreenMs) return
            completeTrip(actualPay = actualPay, notes = notes, now = now)
        }
    }

    /**
     * Online/searching map screen. While IN_TRIP this is only a fallback completion signal and
     * must persist; for trips without an accepted offer it clears a ghost in-trip observation
     * without emitting a record.
     */
    @Synchronized
    fun onSearchingDetected(now: Long = System.currentTimeMillis()) {
        if (currentState != UberDriverState.IN_TRIP) {
            clearPendingEndState()
            transitionTo(UberDriverState.SEARCHING)
            return
        }

        if (pendingEndStateFirstSeenAt == 0L) {
            pendingEndStateFirstSeenAt = now
            return
        }
        if (now - pendingEndStateFirstSeenAt < minEndStatePersistenceMs) {
            return
        }

        clearPendingEndState()
        if (currentAcceptedOffer != null) {
            completeTrip(actualPay = null, notes = null, now = now)
            transitionTo(UberDriverState.SEARCHING)
        } else {
            // No offer bound to this in-trip observation: never persist a ghost UNKNOWN trip.
            tripStartTimestamp = 0L
            transitionTo(UberDriverState.SEARCHING)
        }
    }

    /** Offline/disconnected screen. Mid-trip this is a pause, never a completion. */
    @Synchronized
    fun onOfflineDetected(now: Long = System.currentTimeMillis()) {
        if (currentState == UberDriverState.IN_TRIP) {
            clearPendingEndState()
            return
        }
        clearPendingEndState()
        transitionTo(UberDriverState.OFFLINE)
    }

    @Synchronized
    fun reset() {
        currentState = UberDriverState.UNKNOWN
        currentAcceptedOffer = null
        tripStartTimestamp = 0L
        lastCompletionAt = 0L
        clearPendingEndState()
    }

    @Synchronized
    fun snapshotState(): UberDriverState = currentState

    private fun completeTrip(actualPay: Double?, notes: String?, now: Long) {
        val start = if (tripStartTimestamp > 0L) tripStartTimestamp else now
        val durationMin = ((now - start) / 60_000L).toInt().coerceAtLeast(1)
        val offer = currentAcceptedOffer

        val record = CompletedTripRecord(
            startedAt = start,
            completedAt = now,
            estimatedPay = offer?.offer?.pay ?: 0.0,
            actualPay = actualPay ?: offer?.offer?.pay ?: 0.0,
            estimatedDistanceKm = offer?.offer?.totalDistanceKm ?: 0.0,
            estimatedDurationMin = offer?.offer?.totalDurationMinutes ?: 0,
            actualDurationMin = durationMin,
            profitCategory = offer?.category?.name ?: "UNKNOWN",
            driverVerdict = "OK",
            driverNotes = notes,
            offerRawText = offer?.offer?.rawText
        )
        lastCompletedTrip = record
        currentAcceptedOffer = null
        tripStartTimestamp = 0L
        lastCompletionAt = now
        clearPendingEndState()
        transitionTo(UberDriverState.TRIP_COMPLETED)
        onTripCompleted?.invoke(record)
    }

    private fun clearPendingEndState() {
        pendingEndStateFirstSeenAt = 0L
    }

    private fun transitionTo(newState: UberDriverState) {
        if (currentState != newState) {
            val oldState = currentState
            currentState = newState
            onStateChanged?.invoke(oldState, newState)
        }
    }

    companion object {
        /** How long an online/searching-map screen must persist before it closes an IN_TRIP. */
        const val DEFAULT_MIN_END_STATE_PERSISTENCE_MS = 10_000L

        /** Grace after a reported completion during which trip text is treated as residual. */
        const val DEFAULT_MIN_COMPLETION_RESIDUAL_SCREEN_MS = 10_000L
    }
}
