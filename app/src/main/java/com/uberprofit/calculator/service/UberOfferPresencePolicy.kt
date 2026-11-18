package com.uberprofit.calculator.service

/**
 * Pure dismissal-decision policy for active Uber offer overlays.
 *
 * Problem this solves (S1): The watchdog and delayed-click callbacks previously inspected
 * only rootInActiveWindow. When the driver was in Maps/WhatsApp while a floating Uber card
 * was visible, the active root was that third-party app — the Uber card was invisible to it,
 * causing false absence and premature dismissal.
 *
 * Incomplete-scan requirement: successful inspection of an active non-Uber window does NOT
 * prove absence when a query for floating/system windows fails or throws. To dismiss,
 * an exhaustive inspection across all relevant windows must confirm absence.
 * If any relevant window cannot be inspected (query throws, window roots unavailable),
 * absence is unknown and the overlay must NOT be dismissed.
 */
class UberOfferPresencePolicy {

    enum class ScanOutcome {
        CARD_FOUND,
        NO_CARD,
        UNAVAILABLE
    }

    /**
     * Aggregates sequential window inspections to decide whether an offer overlay
     * should be dismissed.
     *
     * @param activeWindowScan supplies the outcome of scanning [rootInActiveWindow].
     * @param floatingWindowsScan supplies the outcome of scanning [windows].
     *   Only invoked if [activeWindowScan] did not find a card.
     *
     * @return `true` if and only if an exhaustive scan across all relevant windows
     *   has positively confirmed that no Uber offer card is present anywhere.
     *   Returns `false` if a card is found, or if any part of the scan was incomplete
     *   or unavailable.
     */
    fun shouldDismissOverlay(
        activeWindowScan: () -> ScanOutcome,
        floatingWindowsScan: () -> ScanOutcome
    ): Boolean {
        val activeOutcome = activeWindowScan()
        if (activeOutcome == ScanOutcome.CARD_FOUND) {
            return false
        }

        val floatingOutcome = floatingWindowsScan()
        if (floatingOutcome == ScanOutcome.CARD_FOUND) {
            return false
        }

        // Only dismiss when BOTH active and floating window inspections succeeded
        // and positively confirmed NO card anywhere on screen.
        // If either scan was UNAVAILABLE, absence is not proven — do NOT dismiss.
        if (activeOutcome == ScanOutcome.NO_CARD && floatingOutcome == ScanOutcome.NO_CARD) {
            return true
        }

        return false
    }

    /**
     * Primitive boolean evaluation for callers with pre-aggregated availability.
     */
    fun shouldDismissOverlay(
        uberCardFoundInAnyWindow: Boolean,
        windowInspectionAvailable: Boolean
    ): Boolean {
        if (uberCardFoundInAnyWindow) return false
        if (!windowInspectionAvailable) return false
        return true
    }
}
