package com.uberprofit.calculator.service

/**
 * Pure domain policy governing OCR screen capture throttle timing.
 * Decoupled from Android Framework APIs to guarantee unit testability under TDD.
 */
class OcrThrottlePolicy(
    var scanIntervalMs: Long = 3500L,
    var activeOfferScanIntervalMs: Long = 1200L,
    var inTripScanIntervalMs: Long = 4500L,
    var burstScanIntervalMs: Long = 300L,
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
        // When driver is offline (DESCONECTADO) or Uber is in the background,
        // OCR remains 100% dormant (0% CPU usage, 0 heat, maximum battery preservation)
        if (isDriverOffline || !isUberForeground) {
            return false
        }
        // In trip: scan at relaxed cadence (default 4.5s) to detect stacked offers and trip completion
        if (isInTrip) {
            return (currentTimeMs - lastScanTimeMs) >= inTripScanIntervalMs
        }
        // In Uber foreground idle: scan at relaxed cadence (default 3.5s) to catch offers without heating
        return (currentTimeMs - lastScanTimeMs) >= scanIntervalMs
    }

    fun requestImmediate() {
        isImmediateRequested = true
    }
}
