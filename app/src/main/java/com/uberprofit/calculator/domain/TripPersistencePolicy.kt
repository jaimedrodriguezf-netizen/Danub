package com.uberprofit.calculator.domain

/**
 * Domain policy governing which trip evaluations qualify for persistence,
 * filtering out unprofitable trips and deduplicating identical offers within a time window.
 */
class TripPersistencePolicy(
    private val deduplicationWindowMs: Long = DEFAULT_DEDUPLICATION_WINDOW_MS
) {
    @Volatile
    private var lastSavedTripKey: String? = null

    @Volatile
    private var lastSavedTripTimestamp: Long = 0L

    /**
     * Determines whether a trip qualifies for database storage.
     * Persists all evaluated offers (GREAT, GOOD, ACCEPTABLE, and POOR) with positive pay
     * to allow full post-shift productivity and opportunity-cost analysis in Supabase.
     * Only UNKNOWN / unparsed noisy text is discarded.
     */
    fun shouldPersist(evaluation: TripEvaluation): Boolean {
        if (evaluation.category == Category.UNKNOWN) {
            return false
        }
        return evaluation.offer.pay > 0.0 &&
               (evaluation.offer.totalDistanceKm > 0.0 || evaluation.offer.totalDurationMinutes > 0)
    }

    /**
     * Generates a stable unique fingerprint for an offer based on pay, distance, and duration.
     */
    fun generateTripKey(evaluation: TripEvaluation): String {
        return "${evaluation.offer.pay}_${evaluation.offer.totalDistanceKm}_${evaluation.offer.totalDurationMinutes}"
    }

    /**
     * Atomically validates both quality filtering and deduplication.
     * Returns true if accepted and recorded; false if rejected by category or duplicate within the window.
     */
    @Synchronized
    fun tryAcceptForPersistence(evaluation: TripEvaluation, now: Long = System.currentTimeMillis()): Boolean {
        if (!shouldPersist(evaluation)) {
            return false
        }

        val key = generateTripKey(evaluation)
        if (lastSavedTripKey == key && (now - lastSavedTripTimestamp < deduplicationWindowMs)) {
            return false
        }

        lastSavedTripKey = key
        lastSavedTripTimestamp = now
        return true
    }

    companion object {
        const val DEFAULT_DEDUPLICATION_WINDOW_MS = 30_000L
    }
}
