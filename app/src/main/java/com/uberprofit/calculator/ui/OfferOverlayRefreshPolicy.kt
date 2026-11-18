package com.uberprofit.calculator.ui

import com.uberprofit.calculator.domain.TripEvaluation

enum class RefreshAction {
    SHOW_NEW_OFFER,
    UPDATE_MOVED_BOUNDS,
    IGNORE_NO_CHANGE,
    IGNORE_STALE_OR_CLEARED
}

data class RefreshDecision(
    val action: RefreshAction,
    val resetAutoDismissTimer: Boolean,
    val requestWatchdog: Boolean,
    val updateLayout: Boolean,
    val refreshStacking: Boolean
)

object OfferOverlayRefreshPolicy {

    fun isSameOffer(current: TripEvaluation?, incoming: TripEvaluation): Boolean {
        if (current == null) return false
        return current.offer.pay == incoming.offer.pay &&
            current.offer.totalDistanceKm == incoming.offer.totalDistanceKm &&
            current.offer.totalDurationMinutes == incoming.offer.totalDurationMinutes &&
            current.category == incoming.category &&
            current.safety?.detectedRating == incoming.safety?.detectedRating &&
            current.safety?.isSafe == incoming.safety?.isSafe
    }

    /**
     * Determines the precise refresh action for an incoming offer evaluation.
     * Prevents stale queued updates from resurrecting cleared offers, refreshes moved/resized
     * bounds for an active offer without resetting auto-dismiss/watchdog timers, and handles
     * full initialization for new offers.
     */
    fun evaluate(
        isOfferActive: Boolean,
        currentEvaluation: TripEvaluation?,
        currentBounds: RectBounds?,
        incomingEvaluation: TripEvaluation,
        incomingBounds: RectBounds?,
        isClearedOrStale: Boolean = false
    ): RefreshDecision {
        if (isClearedOrStale) {
            return RefreshDecision(
                action = RefreshAction.IGNORE_STALE_OR_CLEARED,
                resetAutoDismissTimer = false,
                requestWatchdog = false,
                updateLayout = false,
                refreshStacking = false
            )
        }

        if (!isOfferActive || currentEvaluation == null) {
            return RefreshDecision(
                action = RefreshAction.SHOW_NEW_OFFER,
                resetAutoDismissTimer = true,
                requestWatchdog = true,
                updateLayout = true,
                refreshStacking = true
            )
        }

        val sameOffer = isSameOffer(currentEvaluation, incomingEvaluation)

        if (!sameOffer) {
            return RefreshDecision(
                action = RefreshAction.SHOW_NEW_OFFER,
                resetAutoDismissTimer = true,
                requestWatchdog = true,
                updateLayout = true,
                refreshStacking = true
            )
        }

        // Same offer: check if bounds have changed
        val boundsChanged = incomingBounds != null && incomingBounds != currentBounds

        return if (boundsChanged) {
            RefreshDecision(
                action = RefreshAction.UPDATE_MOVED_BOUNDS,
                resetAutoDismissTimer = false,
                requestWatchdog = false,
                updateLayout = true,
                refreshStacking = false
            )
        } else {
            RefreshDecision(
                action = RefreshAction.IGNORE_NO_CHANGE,
                resetAutoDismissTimer = false,
                requestWatchdog = false,
                updateLayout = false,
                refreshStacking = false
            )
        }
    }
}
