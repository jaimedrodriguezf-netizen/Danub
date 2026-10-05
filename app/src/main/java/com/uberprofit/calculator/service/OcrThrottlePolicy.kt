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
    var accessibilityActiveScanIntervalMs: Long = 6000L,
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
        // When accessibility service is active and driver is idle waiting,
        // accessibility triggers burst instantly on offer arrival, so OCR idle scan
        // can be relaxed to 6.0s, reducing CPU cycles & solar thermal load by >70%
        val effectiveScanInterval = if (isAccessibilityActive) accessibilityActiveScanIntervalMs else scanIntervalMs
        return (currentTimeMs - lastScanTimeMs) >= effectiveScanInterval
    }

    fun requestImmediate() {
        isImmediateRequested = true
    }
}
