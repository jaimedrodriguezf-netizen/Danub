package com.uberprofit.calculator.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression and preservation tests for [UberOfferPresencePolicy].
 *
 * Verifies the production aggregation sequence:
 * 1. Active window inspection (activeRoot).
 * 2. Floating/system windows inspection (windows).
 *
 * S1 Bug reproduction: an active third-party window (e.g. Maps/WhatsApp) successfully
 * inspected with no card, followed by a failed/unavailable floating-window query,
 * MUST NOT dismiss the overlay. Incomplete scan != confirmed absence.
 */
class UberOfferPresencePolicyTest {

    private val policy = UberOfferPresencePolicy()

    // ---------------------------------------------------------------------------
    // S1 Regression: Incomplete scan sequence MUST NOT dismiss overlay
    // ---------------------------------------------------------------------------

    @Test
    fun `should NOT dismiss when active third-party window has no card but floating windows query is unavailable`() {
        // Reproduces the exact collector bug: active window is Maps (returns NO_CARD),
        // but floating windows query fails/throws (returns UNAVAILABLE).
        // A partial scan of an unrelated window does NOT confirm absence of a floating card.
        val shouldDismiss = policy.shouldDismissOverlay(
            activeWindowScan = { UberOfferPresencePolicy.ScanOutcome.NO_CARD },
            floatingWindowsScan = { UberOfferPresencePolicy.ScanOutcome.UNAVAILABLE }
        )
        assertFalse(
            "Active non-Uber window scanned without card + unavailable floating windows query MUST NOT dismiss overlay",
            shouldDismiss
        )
    }

    // ---------------------------------------------------------------------------
    // Preserved behaviors: floating card present, foreground card present,
    // exhaustive absence, and completely unavailable scan
    // ---------------------------------------------------------------------------

    @Test
    fun `should NOT dismiss when floating card is detected over third-party app`() {
        // Active window is Maps (NO_CARD), floating window has the Uber card (CARD_FOUND).
        val shouldDismiss = policy.shouldDismissOverlay(
            activeWindowScan = { UberOfferPresencePolicy.ScanOutcome.NO_CARD },
            floatingWindowsScan = { UberOfferPresencePolicy.ScanOutcome.CARD_FOUND }
        )
        assertFalse(
            "Overlay MUST NOT be dismissed when floating Uber card is present",
            shouldDismiss
        )
    }

    @Test
    fun `should NOT dismiss when foreground Uber window contains offer card`() {
        // Active window is Uber with card (CARD_FOUND). Floating scan should not even be called.
        var floatingScanCalled = false
        val shouldDismiss = policy.shouldDismissOverlay(
            activeWindowScan = { UberOfferPresencePolicy.ScanOutcome.CARD_FOUND },
            floatingWindowsScan = {
                floatingScanCalled = true
                UberOfferPresencePolicy.ScanOutcome.NO_CARD
            }
        )
        assertFalse(
            "Overlay MUST NOT be dismissed when active window contains the offer card",
            shouldDismiss
        )
        assertFalse(
            "Floating window scan should be bypassed when card is found in active window",
            floatingScanCalled
        )
    }

    @Test
    fun `should dismiss when exhaustive scan confirms card absent from all windows`() {
        // Both active window and all floating/system windows inspected successfully with NO card.
        val shouldDismiss = policy.shouldDismissOverlay(
            activeWindowScan = { UberOfferPresencePolicy.ScanOutcome.NO_CARD },
            floatingWindowsScan = { UberOfferPresencePolicy.ScanOutcome.NO_CARD }
        )
        assertTrue(
            "Overlay MUST be dismissed only when exhaustive scan confirms absence across all windows",
            shouldDismiss
        )
    }

    @Test
    fun `should NOT dismiss when both window scans are unavailable`() {
        // Both activeRoot and windows queries failed/threw.
        val shouldDismiss = policy.shouldDismissOverlay(
            activeWindowScan = { UberOfferPresencePolicy.ScanOutcome.UNAVAILABLE },
            floatingWindowsScan = { UberOfferPresencePolicy.ScanOutcome.UNAVAILABLE }
        )
        assertFalse(
            "Overlay MUST NOT be dismissed when all inspections are unavailable",
            shouldDismiss
        )
    }

    // ---------------------------------------------------------------------------
    // Preserved primitive boolean overload tests
    // ---------------------------------------------------------------------------

    @Test
    fun `should NOT dismiss when card confirmed found in primitive check`() {
        assertFalse(policy.shouldDismissOverlay(uberCardFoundInAnyWindow = true, windowInspectionAvailable = true))
    }

    @Test
    fun `should dismiss when confirmed absent in primitive check`() {
        assertTrue(policy.shouldDismissOverlay(uberCardFoundInAnyWindow = false, windowInspectionAvailable = true))
    }

    @Test
    fun `should NOT dismiss when inspection was unavailable in primitive check`() {
        assertFalse(policy.shouldDismissOverlay(uberCardFoundInAnyWindow = false, windowInspectionAvailable = false))
    }
}
