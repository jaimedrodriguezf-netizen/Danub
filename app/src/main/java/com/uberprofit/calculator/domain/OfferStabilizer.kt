package com.uberprofit.calculator.domain

import kotlin.math.abs

sealed class StabilizationResult {
    data class Publish(val evaluation: TripEvaluation, val isUpgrade: Boolean) : StabilizationResult()
    data class Retain(val currentEvaluation: TripEvaluation) : StabilizationResult()
    data class Discrepancy(val current: TripEvaluation, val candidate: TripEvaluation) : StabilizationResult()
}

/**
 * Domain stabilizer that compares multi-frame OCR readings over an active trip offer,
 * eliminates HUD flicker/jitter, enforces completeness consensus, and flags discrepancies.
 */
class OfferStabilizer(
    private val offerWindowMs: Long = DEFAULT_OFFER_WINDOW_MS,
    private val consensusThresholdScore: Int = MIN_COMPLETENESS_SCORE
) {

    @Volatile
    var currentBestEvaluation: TripEvaluation? = null
        private set

    @Volatile
    var currentOfferFirstSeenMs: Long = 0L
        private set

    @Volatile
    var currentOfferLastSeenMs: Long = 0L
        private set

    @Volatile
    var consecutiveDiscrepancyCount: Int = 0
        private set

    private var pendingCandidate: TripEvaluation? = null

    /** Dismissal epoch observed when the segment currently held in memory started. */
    private var segmentDismissalEpoch: Long = externalDismissalEpoch

    /**
     * Calculates the information completeness score of an offer reading.
     * Higher score indicates higher visual fidelity and completeness of the card.
     */
    fun scoreCompleteness(evaluation: TripEvaluation): Int {
        var score = 0
        val offer = evaluation.offer

        if (offer.pay > 0.0) score += 10
        if (offer.totalDistanceKm > 0.0) score += 5
        if (offer.totalDurationMinutes > 0) score += 5
        if (offer.pickupDistanceKm > 0.0 && offer.tripDistanceKm > 0.0) score += 5
        if (offer.pickupDurationMinutes > 0 && offer.tripDurationMinutes > 0) score += 5
        if (evaluation.safety != null) score += 5
        if (evaluation.category != Category.UNKNOWN) score += 5

        return score
    }

    /**
     * Determines whether two evaluations likely represent the exact same offer card
     * subject to OCR jitter or animation variance.
     */
    fun isSameOfferCard(a: TripEvaluation, b: TripEvaluation): Boolean {
        val payDiff = abs(a.offer.pay - b.offer.pay)
        val distDiff = abs(a.offer.totalDistanceKm - b.offer.totalDistanceKm)
        val durDiff = abs(a.offer.totalDurationMinutes - b.offer.totalDurationMinutes)

        // Close match within OCR tolerances (e.g. $1.94 vs $1.95, or small distance difference)
        val payClose = payDiff < 0.25 || (a.offer.pay > 0.0 && payDiff / a.offer.pay < 0.15)
        val distClose = distDiff < 0.8 || (a.offer.totalDistanceKm > 0.0 && distDiff / a.offer.totalDistanceKm < 0.20)
        val durClose = durDiff <= 3

        return payClose && (distClose || durClose)
    }

    /**
     * True when both frames contain enough route/address words and their overlap is too low to
     * be the same offer card. Ignores common UI wording so stacked offers can be told apart even
     * when their pay/duration values look close.
     */
    private fun isDistinctOfferRoute(current: TripEvaluation, incoming: TripEvaluation): Boolean {
        val currentTokens = routeTokens(current.offer.rawText)
        val incomingTokens = routeTokens(incoming.offer.rawText)
        if (currentTokens.size < 3 || incomingTokens.size < 3) return false
        val intersection = currentTokens.count { it in incomingTokens }
        val union = (currentTokens + incomingTokens).size
        if (union == 0) return false
        return intersection.toDouble() / union < DISTINCT_ROUTE_MAX_SIMILARITY
    }

    private fun routeTokens(rawText: String): Set<String> {
        if (rawText.isBlank()) return emptySet()
        return rawText.lowercase()
            .split(Regex("[^a-záéíóúüñ]+"))
            .asSequence()
            .filter { it.length >= 4 && it !in ROUTE_UI_WORDS }
            .toSet()
    }

    /**
     * Processes an incoming frame evaluation and determines whether the HUD should publish,
     * retain the stable reading, or record a discrepancy.
     */
    @Synchronized
    fun process(evaluation: TripEvaluation, nowMs: Long = System.currentTimeMillis()): StabilizationResult {
        // An overlay dismissed outside the stabilizer means the card we hold is gone from screen:
        // end that segment once so the reading that follows is published as a fresh offer instead
        // of being retained (and hidden) for the rest of the offer window.
        endSegmentIfExternallyDismissed()

        val current = currentBestEvaluation

        // If incoming evaluation has zero completeness (e.g. initial incomplete slide-in frame), reject it
        if (scoreCompleteness(evaluation) < 15 && current != null) {
            return StabilizationResult.Retain(current)
        }

        // Case 1: No current active offer, previous offer window expired,
        // OR inter-frame gap > MAX_INTER_FRAME_GAP_MS (previous offer no longer active on screen)
        val timeSinceLastSeen = nowMs - currentOfferLastSeenMs
        if (current == null || (timeSinceLastSeen > offerWindowMs) || (timeSinceLastSeen > MAX_INTER_FRAME_GAP_MS && !isSameOfferCard(current, evaluation))) {
            currentBestEvaluation = evaluation
            currentOfferFirstSeenMs = nowMs
            currentOfferLastSeenMs = nowMs
            consecutiveDiscrepancyCount = 0
            pendingCandidate = null
            return StabilizationResult.Publish(evaluation, isUpgrade = false)
        }

        // A stacked Uber offer can replace the current card without a frame gap and with very
        // similar pay/distance values; if its route/address text is different it is a new offer,
        // not OCR jitter, so publish it immediately.
        if (isDistinctOfferRoute(current, evaluation)) {
            currentBestEvaluation = evaluation
            currentOfferFirstSeenMs = nowMs
            currentOfferLastSeenMs = nowMs
            consecutiveDiscrepancyCount = 0
            pendingCandidate = null
            return StabilizationResult.Publish(evaluation, isUpgrade = false)
        }

        // We are within the active offer window
        currentOfferLastSeenMs = nowMs

        // Case 2: Same offer card with minor OCR variation
        if (isSameOfferCard(current, evaluation)) {
            val currentScore = scoreCompleteness(current)
            val newScore = scoreCompleteness(evaluation)

            // If the new frame has strictly more information (e.g. captured pickup leg after animation), upgrade it
            if (newScore > currentScore) {
                currentBestEvaluation = evaluation
                consecutiveDiscrepancyCount = 0
                pendingCandidate = null
                return StabilizationResult.Publish(evaluation, isUpgrade = true)
            }

            // Otherwise, keep the stable reading to prevent HUD flickering
            consecutiveDiscrepancyCount = 0
            pendingCandidate = null
            return StabilizationResult.Retain(current)
        }

        // Case 3: Conflicting reading on screen
        val pending = pendingCandidate
        if (pending != null && isSameOfferCard(pending, evaluation)) {
            // Second consecutive frame confirms the new reading (genuine new stacked offer or radical change)
            currentBestEvaluation = evaluation
            currentOfferFirstSeenMs = nowMs
            consecutiveDiscrepancyCount = 0
            pendingCandidate = null
            return StabilizationResult.Publish(evaluation, isUpgrade = false)
        }

        // First conflicting frame: record as discrepancy, hold previous stable reading
        pendingCandidate = evaluation
        consecutiveDiscrepancyCount++
        return StabilizationResult.Discrepancy(current = current, candidate = evaluation)
    }

    /**
     * Ends the current segment exactly once per external dismissal signal.
     * Repeated frames of a card that is still visible never reach this branch, so they keep
     * being [StabilizationResult.Retain]ed and the HUD does not flicker.
     */
    private fun endSegmentIfExternallyDismissed() {
        val epoch = externalDismissalEpoch
        if (epoch == segmentDismissalEpoch) return
        segmentDismissalEpoch = epoch
        currentBestEvaluation = null
        currentOfferFirstSeenMs = 0L
        currentOfferLastSeenMs = 0L
        consecutiveDiscrepancyCount = 0
        pendingCandidate = null
    }

    /**
     * Clears the active offer state when the offer is accepted, declined, or dismissed.
     */
    @Synchronized
    fun clear() {
        segmentDismissalEpoch = externalDismissalEpoch
        currentBestEvaluation = null
        currentOfferFirstSeenMs = 0L
        currentOfferLastSeenMs = 0L
        consecutiveDiscrepancyCount = 0
        pendingCandidate = null
    }

    companion object {
        private const val DISTINCT_ROUTE_MAX_SIMILARITY = 0.35

        private val ROUTE_UI_WORDS = setOf(
            "uber", "uberx", "exclusivo", "exclusiva", "priority", "prioritario",
            "comfort", "flash", "black", "moto", "promo", "viaje", "viajes",
            "minuto", "minutos", "distancia", "estimado", "incluido", "inicio",
            "destino", "cerca", "interesa", "aceptar", "verificado", "turbo",
            "google", "recogida", "llega", "hacia", "para", "con", "del", "las",
            "los", "una", "por", "que", "sin"
        )

        private val dismissalEpochCounter = java.util.concurrent.atomic.AtomicLong(0L)

        /**
         * Process-wide epoch of offer overlays dismissed outside the stabilizer.
         *
         * An external dismissal (accessibility click, card watchdog, status screen clear,
         * scheduled clear, immediate dismiss request) removes the card from screen without
         * passing through [process], so the held reading would answer [StabilizationResult.Retain]
         * for the rest of the window and hide the next card.
         */
        val externalDismissalEpoch: Long
            get() = dismissalEpochCounter.get()

        /** Signals that the offer overlay was dismissed outside the stabilizer. */
        fun signalExternalDismissal() {
            dismissalEpochCounter.incrementAndGet()
        }

        const val DEFAULT_OFFER_WINDOW_MS = 14_000L
        const val MAX_INTER_FRAME_GAP_MS = 2500L
        const val MIN_COMPLETENESS_SCORE = 15
    }
}
