package com.uberprofit.calculator.service

/**
 * Pure domain policy governing OCR screen capture throttle timing.
 * Decoupled from Android Framework APIs to guarantee unit testability under TDD.
 */
class OcrThrottlePolicy(
    var scanIntervalMs: Long = 1800L,
    var activeOfferScanIntervalMs: Long = 1200L,
    var inTripScanIntervalMs: Long = 2000L,
    var burstScanIntervalMs: Long = 150L,
    var backgroundScanIntervalMs: Long = 2200L,
    var isDriverOffline: Boolean = false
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

    @Volatile
    var isAccessibilityActive: Boolean = false

    @Volatile
    var burstUntilMs: Long = 0L

    fun triggerBurst(currentTimeMs: Long, durationMs: Long = 3500L) {
        burstUntilMs = currentTimeMs + durationMs
        isImmediateRequested = true
    }

    fun isBurstActive(currentTimeMs: Long): Boolean = currentTimeMs < burstUntilMs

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
        if (isBurstActive(currentTimeMs)) {
            return (currentTimeMs - lastScanTimeMs) >= burstScanIntervalMs
        }
        // When accessibility service is active, OCR is 100% event-driven by incoming offer notifications / events.
        // It remains completely dormant (0% CPU, 0 battery waste, 0 heat) until accessibility triggers an offer.
        if (isAccessibilityActive) {
            return false
        }
        if (isOfferActive) {
            return (currentTimeMs - lastScanTimeMs) >= activeOfferScanIntervalMs
        }
        // When driver is explicitly offline (DESCONECTADO),
        // OCR remains 100% dormant (0% CPU usage, 0 heat, maximum battery preservation)
        if (isDriverOffline) {
            return false
        }
        // In trip: scan at responsive cadence (2.0s) to detect stacked offers and trip completion,
        // even when navigation (Google Maps / Waze) is on screen
        if (isInTrip) {
            return (currentTimeMs - lastScanTimeMs) >= inTripScanIntervalMs
        }
        // When Uber is in background (e.g. driver navigating with Google Maps/Waze or in other apps),
        // scan at background cadence so floating offer bubbles and heads-up notifications are never missed
        if (!isUberForeground) {
            return (currentTimeMs - lastScanTimeMs) >= backgroundScanIntervalMs
        }
        return (currentTimeMs - lastScanTimeMs) >= scanIntervalMs
    }

    fun requestImmediate() {
        isImmediateRequested = true
    }
}
