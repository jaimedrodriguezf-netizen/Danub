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
    private val minTripWithoutOfferDurationMs: Long = DEFAULT_MIN_TRIP_WITHOUT_OFFER_DURATION_MS
) {
    var currentState: UberDriverState = UberDriverState.UNKNOWN
        private set

    var currentAcceptedOffer: TripEvaluation? = null
        private set

    var tripStartTimestamp: Long = 0L
        private set

    var lastCompletedTrip: CompletedTripRecord? = null
        private set

    fun onOfferDetected(evaluation: TripEvaluation) {
        if (currentState != UberDriverState.IN_TRIP) {
            currentAcceptedOffer = evaluation
            transitionTo(UberDriverState.OFFER_RECEIVED)
        }
    }

    fun onInTripDetected() {
        // Disallow direct transition from TRIP_COMPLETED to IN_TRIP to avoid residual screen text bounce
        if (currentState != UberDriverState.IN_TRIP && currentState != UberDriverState.TRIP_COMPLETED) {
            tripStartTimestamp = System.currentTimeMillis()
            transitionTo(UberDriverState.IN_TRIP)
        }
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
            transitionTo(UberDriverState.TRIP_COMPLETED)
            onTripCompleted?.invoke(record)
        }
    }

    fun onSearchingDetected(now: Long = System.currentTimeMillis()) {
        if (currentState == UberDriverState.IN_TRIP) {
            val elapsed = now - tripStartTimestamp
            val threshold = if (currentAcceptedOffer != null) minTripDurationMs else minTripWithoutOfferDurationMs
            if (elapsed >= threshold) {
                onTripCompletedDetected(now = now)
                transitionTo(UberDriverState.SEARCHING)
            } else if (currentAcceptedOffer == null) {
                // False positive in-trip without offer that quickly returned to searching: abort back to searching
                transitionTo(UberDriverState.SEARCHING)
                tripStartTimestamp = 0L
            }
            // Ignore brief map loading flicker right after accepting (< minTripDurationMs)
        } else {
            transitionTo(UberDriverState.SEARCHING)
        }
    }

    fun onOfflineDetected(now: Long = System.currentTimeMillis()) {
        if (currentState == UberDriverState.IN_TRIP) {
            val elapsed = now - tripStartTimestamp
            val threshold = if (currentAcceptedOffer != null) minTripDurationMs else minTripWithoutOfferDurationMs
            if (elapsed >= threshold) {
                onTripCompletedDetected(now = now)
                transitionTo(UberDriverState.OFFLINE)
            } else if (currentAcceptedOffer == null) {
                // False positive in-trip without offer that quickly went offline: abort back to offline
                transitionTo(UberDriverState.OFFLINE)
                tripStartTimestamp = 0L
            }
        } else {
            transitionTo(UberDriverState.OFFLINE)
        }
    }

    fun reset() {
        currentState = UberDriverState.UNKNOWN
        currentAcceptedOffer = null
        tripStartTimestamp = 0L
    }

    companion object {
        const val DEFAULT_MIN_TRIP_DURATION_MS = 45_000L
        const val DEFAULT_MIN_TRIP_WITHOUT_OFFER_DURATION_MS = 120_000L
    }

    private fun transitionTo(newState: UberDriverState) {
        if (currentState != newState) {
            val oldState = currentState
            currentState = newState
            onStateChanged?.invoke(oldState, newState)
        }
    }
}
