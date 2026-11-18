package com.uberprofit.calculator.ui

import com.uberprofit.calculator.domain.CalculationMetrics
import com.uberprofit.calculator.domain.Category
import com.uberprofit.calculator.domain.OfferData
import com.uberprofit.calculator.domain.SafetyEvaluation
import com.uberprofit.calculator.domain.TripEvaluation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfferOverlayRefreshPolicyTest {

    private fun createEval(
        pay: Double = 2.98,
        dist: Double = 8.5,
        dur: Int = 27,
        category: Category = Category.GOOD
    ): TripEvaluation {
        val offer = OfferData(
            pay = pay,
            distanceKm = dist,
            estimatedDurationMinutes = dur,
            pickupDistanceKm = 1.3,
            tripDistanceKm = 7.2,
            pickupDurationMinutes = 6,
            tripDurationMinutes = 21,
            rawText = "UberX $pay"
        )
        val metrics = CalculationMetrics(
            pay = pay,
            totalDistanceKm = dist,
            totalDurationMinutes = dur,
            operatingCost = dist * 0.15,
            netProfit = pay - (dist * 0.15),
            profitMarginPercentage = 50.0,
            grossRatePerKm = pay / dist,
            netRatePerKm = (pay - (dist * 0.15)) / dist,
            effectiveHourlyRate = (pay / dur) * 60.0
        )
        return TripEvaluation(
            offer = offer,
            metrics = metrics,
            category = category,
            safety = SafetyEvaluation(isSafe = true, flags = emptyList(), matchedGoodZone = "La Mena")
        )
    }

    @Test
    fun shouldUpdateLayoutOnMovedIdenticalOfferWithoutResettingAutoDismissOrWatchdog() {
        val eval = createEval(pay = 2.98)
        val initialBounds = RectBounds(left = 55, top = 1315, right = 1165, bottom = 2600)
        val movedBounds = RectBounds(left = 55, top = 1100, right = 1165, bottom = 2400)

        val decision = OfferOverlayRefreshPolicy.evaluate(
            isOfferActive = true,
            currentEvaluation = eval,
            currentBounds = initialBounds,
            incomingEvaluation = eval,
            incomingBounds = movedBounds,
            isClearedOrStale = false
        )

        assertEquals("Action must be UPDATE_MOVED_BOUNDS for moved identical offer", RefreshAction.UPDATE_MOVED_BOUNDS, decision.action)
        assertTrue("Layout must be updated when bounds change", decision.updateLayout)
        assertFalse("Auto-dismiss timer must NOT reset on moved bounds of same offer", decision.resetAutoDismissTimer)
        assertFalse("Watchdog must NOT be repeatedly requested on moved bounds of same offer", decision.requestWatchdog)
        assertFalse("Overlay stacking must NOT churn on every position update", decision.refreshStacking)
    }

    @Test
    fun shouldIgnoreWhenIdenticalOfferHasUnchangedBounds() {
        val eval = createEval(pay = 2.98)
        val bounds = RectBounds(left = 55, top = 1315, right = 1165, bottom = 2600)

        val decision = OfferOverlayRefreshPolicy.evaluate(
            isOfferActive = true,
            currentEvaluation = eval,
            currentBounds = bounds,
            incomingEvaluation = eval,
            incomingBounds = bounds,
            isClearedOrStale = false
        )

        assertEquals(RefreshAction.IGNORE_NO_CHANGE, decision.action)
        assertFalse(decision.updateLayout)
        assertFalse(decision.resetAutoDismissTimer)
        assertFalse(decision.requestWatchdog)
    }

    @Test
    fun shouldIgnoreStaleOrClearedUpdatesWithoutResurrectingOffer() {
        val eval = createEval(pay = 2.98)
        val bounds = RectBounds(left = 55, top = 1315, right = 1165, bottom = 2600)

        val decision = OfferOverlayRefreshPolicy.evaluate(
            isOfferActive = false,
            currentEvaluation = null,
            currentBounds = null,
            incomingEvaluation = eval,
            incomingBounds = bounds,
            isClearedOrStale = true
        )

        assertEquals("Stale queued update must be ignored", RefreshAction.IGNORE_STALE_OR_CLEARED, decision.action)
        assertFalse("Must NOT update layout on cleared/stale update", decision.updateLayout)
        assertFalse("Must NOT start auto-dismiss timer on cleared/stale update", decision.resetAutoDismissTimer)
        assertFalse("Must NOT request watchdog on cleared/stale update", decision.requestWatchdog)
    }

    @Test
    fun shouldTriggerFullRefreshOnNewOffer() {
        val oldEval = createEval(pay = 2.98)
        val newEval = createEval(pay = 4.50)
        val bounds = RectBounds(left = 55, top = 1315, right = 1165, bottom = 2600)

        val decision = OfferOverlayRefreshPolicy.evaluate(
            isOfferActive = true,
            currentEvaluation = oldEval,
            currentBounds = bounds,
            incomingEvaluation = newEval,
            incomingBounds = bounds,
            isClearedOrStale = false
        )

        assertEquals(RefreshAction.SHOW_NEW_OFFER, decision.action)
        assertTrue(decision.resetAutoDismissTimer)
        assertTrue(decision.requestWatchdog)
        assertTrue(decision.updateLayout)
        assertTrue(decision.refreshStacking)
    }

    @Test
    fun shouldTreatChangedCategoryAsNewOffer() {
        val oldEval = createEval(pay = 2.98, category = Category.GOOD)
        val newEval = createEval(pay = 2.98, category = Category.POOR)
        val bounds = RectBounds(left = 55, top = 1315, right = 1165, bottom = 2600)

        val decision = OfferOverlayRefreshPolicy.evaluate(
            isOfferActive = true,
            currentEvaluation = oldEval,
            currentBounds = bounds,
            incomingEvaluation = newEval,
            incomingBounds = bounds,
            isClearedOrStale = false
        )

        assertEquals("Different category must be treated as new offer", RefreshAction.SHOW_NEW_OFFER, decision.action)
        assertTrue(decision.resetAutoDismissTimer)
        assertTrue(decision.requestWatchdog)
        assertTrue(decision.updateLayout)
        assertTrue(decision.refreshStacking)
    }

    @Test
    fun shouldInitializeNewOfferWhenNoOfferActive() {
        val eval = createEval(pay = 5.00)
        val bounds = RectBounds(left = 55, top = 1315, right = 1165, bottom = 2600)

        val decision = OfferOverlayRefreshPolicy.evaluate(
            isOfferActive = false,
            currentEvaluation = null,
            currentBounds = null,
            incomingEvaluation = eval,
            incomingBounds = bounds,
            isClearedOrStale = false
        )

        assertEquals(RefreshAction.SHOW_NEW_OFFER, decision.action)
        assertTrue(decision.resetAutoDismissTimer)
        assertTrue(decision.requestWatchdog)
        assertTrue(decision.updateLayout)
        assertTrue(decision.refreshStacking)
    }
}
