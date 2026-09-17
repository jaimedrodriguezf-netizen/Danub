package com.uberprofit.calculator.service

/**
 * Pure domain policy governing OCR screen capture throttle timing.
 * Decoupled from Android Framework APIs to guarantee unit testability under TDD.
 */
class OcrThrottlePolicy(
    var scanIntervalMs: Long = 2400L,
    var activeOfferScanIntervalMs: Long = 1200L,
    var inTripScanIntervalMs: Long = 4500L,
    var backgroundScanIntervalMs: Long = 6000L
) {
    @Volatile
    var isImmediateRequested: Boolean = false
        private set

    @Volatile
    var isOfferActive: Boolean = false

    @Volatile
    var isInTrip: Boolean = false

    @Volatile
    var isUberForeground: Boolean = true

    /**
     * Determines whether an incoming screen image frame should be dispatched to the OCR recognizer.
     * Consumes any pending immediate request upon authorization.
     */
    fun shouldProcess(currentTimeMs: Long, lastScanTimeMs: Long, isProcessing: Boolean): Boolean {
        if (isProcessing) {
            return false
        }
        if (isImmediateRequested) {
            isImmediateRequested = false
            return true
        }
        val effectiveInterval = when {
            isOfferActive -> activeOfferScanIntervalMs
            isInTrip -> inTripScanIntervalMs
            !isUberForeground -> backgroundScanIntervalMs
            else -> scanIntervalMs
        }
        return (currentTimeMs - lastScanTimeMs) >= effectiveInterval
    }

    fun requestImmediate() {
        isImmediateRequested = true
    }
}
