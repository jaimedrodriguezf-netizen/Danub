package com.uberprofit.calculator.service

import com.uberprofit.calculator.domain.OfferStabilizer

/**
 * Pure domain policy governing OCR screen capture throttle timing.
 * Decoupled from Android Framework APIs to guarantee unit testability under TDD.
 */
class OcrThrottlePolicy(
    var scanIntervalMs: Long = 1200L,
    var activeOfferScanIntervalMs: Long = 1500L,
    var inTripScanIntervalMs: Long = 2500L,
    var burstScanIntervalMs: Long = 300L,
    var backgroundScanIntervalMs: Long = 3000L,
    var minImmediateIntervalMs: Long = 800L,
    var burstCooldownMs: Long = 5000L,
    var maxBurstDurationMs: Long = 3000L,
    var isDriverOffline: Boolean = false
) {
    @Volatile
    var isImmediateRequested: Boolean = false
        private set

    @Volatile
    var isOfferActive: Boolean = false
        set(value) {
            field = value
            if (value) activeOfferDismissalEpoch = OfferStabilizer.externalDismissalEpoch
        }

    /** Dismissal epoch in effect when [isOfferActive] was last turned on. */
    @Volatile
    private var activeOfferDismissalEpoch: Long = OfferStabilizer.externalDismissalEpoch

    @Volatile
    var isInTrip: Boolean = false

    @Volatile
    var isUberForeground: Boolean = true

    @Volatile
    var isAccessibilityActive: Boolean = false

    @Volatile
    var burstUntilMs: Long = 0L

    @Volatile
    private var lastBurstStartMs: Long = -10_000_000L

    @Volatile
    private var lastImmediateProcessedAtMs: Long = -10_000_000L

    /**
     * Starts a short burst of faster scans. Repeated triggers never extend an active burst and
     * bursts are rate-limited by [burstCooldownMs], so a storm of accessibility events cannot
     * keep OCR running continuously and heat the device.
     */
    fun triggerBurst(currentTimeMs: Long, durationMs: Long = 3500L): Boolean {
        if (currentTimeMs < burstUntilMs) return false
        if (currentTimeMs - lastBurstStartMs < burstCooldownMs) return false
        lastBurstStartMs = currentTimeMs
        val cappedDuration = durationMs.coerceIn(0L, maxBurstDurationMs)
        burstUntilMs = currentTimeMs + cappedDuration
        isImmediateRequested = true
        return true
    }

    fun isBurstActive(currentTimeMs: Long): Boolean = currentTimeMs < burstUntilMs

    /**
     * Determines whether an incoming screen image frame should be dispatched to the OCR recognizer.
     * Consumes any pending immediate request upon authorization.
     */
    fun shouldProcess(currentTimeMs: Long, lastScanTimeMs: Long, isProcessing: Boolean): Boolean {
        syncExternalDismissal()
        if (isProcessing) {
            return false
        }
        if (isImmediateRequested) {
            isImmediateRequested = false
            if (currentTimeMs - lastImmediateProcessedAtMs >= minImmediateIntervalMs) {
                lastImmediateProcessedAtMs = currentTimeMs
                return true
            }
        }
        if (isBurstActive(currentTimeMs)) {
            return (currentTimeMs - lastScanTimeMs) >= burstScanIntervalMs
        }
        // When driver is explicitly offline (DESCONECTADO),
        // OCR remains 100% dormant (0% CPU usage, 0 heat, maximum battery preservation)
        if (isDriverOffline) {
            return false
        }
        if (isOfferActive) {
            return (currentTimeMs - lastScanTimeMs) >= activeOfferScanIntervalMs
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
        // When waiting in foreground: scan at relaxed cadence (1.8s) so no offer is ever missed
        return (currentTimeMs - lastScanTimeMs) >= scanIntervalMs
    }

    fun requestImmediate() {
        isImmediateRequested = true
    }

    /**
     * An external overlay dismissal (accessibility click, card watchdog, status screen clear,
     * scheduled clear, immediate dismiss request) removes the card from screen, so an
     * [isOfferActive] set by that card is stale: without this release, the faster active-offer
     * cadence survives the dismissal and the next card keeps being throttled as if the old one
     * were still on screen. An active offer published *after* the dismissal is genuinely new
     * and is preserved.
     */
    private fun syncExternalDismissal() {
        if (isOfferActive && activeOfferDismissalEpoch < OfferStabilizer.externalDismissalEpoch) {
            isOfferActive = false
        }
    }
}
