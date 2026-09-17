package com.uberprofit.calculator.service

/**
 * Pure domain policy governing OCR screen capture throttle timing.
 * Decoupled from Android Framework APIs to guarantee unit testability under TDD.
 */
class OcrThrottlePolicy(
    var scanIntervalMs: Long = 2400L,
    var activeOfferScanIntervalMs: Long = 1200L,
    var inTripScanIntervalMs: Long = 4500L,
    var backgroundScanIntervalMs: Long = 2400L,
    var burstScanIntervalMs: Long = 300L,
    var enableIdleScanning: Boolean = false,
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
        if (isInTrip) {
            return (currentTimeMs - lastScanTimeMs) >= inTripScanIntervalMs
        }
        // When driver is explicitly offline (DESCONECTADO) or idle scanning is disabled,
        // OCR remains 100% dormant (0% CPU usage, 0 heat)
        if (isDriverOffline || !enableIdleScanning) {
            return false
        }
        val effectiveInterval = when {
            !isUberForeground -> backgroundScanIntervalMs
            else -> scanIntervalMs
        }
        return (currentTimeMs - lastScanTimeMs) >= effectiveInterval
    }

    fun requestImmediate() {
        isImmediateRequested = true
    }
}
