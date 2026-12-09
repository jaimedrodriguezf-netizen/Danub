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

class UberTripStateMachine(
    private val onStateChanged: ((oldState: UberDriverState, newState: UberDriverState) -> Unit)? = null,
    private val onTripCompleted: ((CompletedTripRecord) -> Unit)? = null,
    private val minTripDurationMs: Long = DEFAULT_MIN_TRIP_DURATION_MS,
    private val minTripWithoutOfferDurationMs: Long = DEFAULT_MIN_TRIP_WITHOUT_OFFER_DURATION_MS,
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

    /**
     * End state (SEARCHING/OFFLINE) first seen while an in-trip is still shorter than its completion
     * threshold. It only closes the trip once it persists, so a single transient frame cannot.
     */
    private var pendingEndState: UberDriverState? = null
    private var pendingEndStateFirstSeenAt: Long = 0L

    fun onOfferDetected(evaluation: TripEvaluation) {
        if (currentState != UberDriverState.IN_TRIP) {
            currentAcceptedOffer = evaluation
            transitionTo(UberDriverState.OFFER_RECEIVED)
        }
    }

    fun onInTripDetected(now: Long = System.currentTimeMillis()) {
        if (currentState == UberDriverState.IN_TRIP) {
            // The trip is still running, so an end state seen before this frame was only a transient
            // screen (map loading). Discard it instead of closing the trip on it later.
            clearPendingEndState()
            return
        }
        // A completion was just reported: the trip text still on that screen is residual, not a new trip
        if (currentState == UberDriverState.TRIP_COMPLETED && now - lastCompletionAt < minCompletionResidualScreenMs) {
            return
        }
        tripStartTimestamp = now
        clearPendingEndState()
        transitionTo(UberDriverState.IN_TRIP)
    }

    fun onTripCompletedDetected(actualPay: Double? = null, notes: String? = null, now: Long = System.currentTimeMillis()) {
        if (currentState == UberDriverState.IN_TRIP) {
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
            // CRITICAL: Consume the accepted offer and reset start timestamp to prevent duplicate completion records
            currentAcceptedOffer = null
            tripStartTimestamp = 0L
            lastCompletionAt = now
            clearPendingEndState()
            transitionTo(UberDriverState.TRIP_COMPLETED)
            onTripCompleted?.invoke(record)
        }
    }

    fun onSearchingDetected(now: Long = System.currentTimeMillis()) {
        onEndStateDetected(UberDriverState.SEARCHING, now)
    }

    fun onOfflineDetected(now: Long = System.currentTimeMillis()) {
        onEndStateDetected(UberDriverState.OFFLINE, now)
    }

    fun reset() {
        currentState = UberDriverState.UNKNOWN
        currentAcceptedOffer = null
        tripStartTimestamp = 0L
        lastCompletionAt = 0L
        clearPendingEndState()
    }

    companion object {
        const val DEFAULT_MIN_TRIP_DURATION_MS = 45_000L
        const val DEFAULT_MIN_TRIP_WITHOUT_OFFER_DURATION_MS = 120_000L

        /** How long an end state must persist before it closes an in-trip shorter than its threshold. */
        const val DEFAULT_MIN_END_STATE_PERSISTENCE_MS = 10_000L

        /** Grace after a reported completion during which trip text is treated as residual from that screen. */
        const val DEFAULT_MIN_COMPLETION_RESIDUAL_SCREEN_MS = 10_000L
    }

    private fun onEndStateDetected(target: UberDriverState, now: Long) {
        if (currentState != UberDriverState.IN_TRIP) {
            clearPendingEndState()
            transitionTo(target)
            return
        }

        val elapsed = now - tripStartTimestamp
        val threshold = if (currentAcceptedOffer != null) minTripDurationMs else minTripWithoutOfferDurationMs
        if (elapsed >= threshold) {
            clearPendingEndState()
            onTripCompletedDetected(now = now)
            transitionTo(target)
            return
        }

        if (currentAcceptedOffer == null) {
            // Short in-trip without an offer that quickly returned to an end state: OCR false positive,
            // aborted without a record so no ghost trip is stored.
            clearPendingEndState()
            transitionTo(target)
            tripStartTimestamp = 0L
            return
        }

        // Short trip with an accepted offer: one end-state frame can be the map loading right after
        // accepting. Close the trip once the end state persists, so a real short trip is recorded
        // exactly once instead of being ignored and later merged into the following one.
        val firstSeenAt = pendingEndStateFirstSeenAt
        if (pendingEndState == null) {
            pendingEndState = target
            pendingEndStateFirstSeenAt = now
        } else if (now - firstSeenAt >= minEndStatePersistenceMs) {
            clearPendingEndState()
            onTripCompletedDetected(now = now)
            transitionTo(target)
        }
        // Otherwise the end state may still be a transient screen: keep the in-trip open.
    }

    private fun clearPendingEndState() {
        pendingEndState = null
        pendingEndStateFirstSeenAt = 0L
    }

    private fun transitionTo(newState: UberDriverState) {
        if (currentState != newState) {
            val oldState = currentState
            currentState = newState
            onStateChanged?.invoke(oldState, newState)
        }
    }
}
