package com.uberprofit.calculator.ui

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The border overlay is a full-screen pass-through window. Android 12+ only lets touches
 * through a TYPE_APPLICATION_OVERLAY window when its alpha is at most 0.8, otherwise other
 * apps (for example Uber's own offer buttons) receive "untrusted touch due to occlusion".
 */
class CardBorderOverlayAlphaTest {

    @Test
    fun testPassThroughWindowAlphaStaysBelowAndroidTwelveLimit() {
        assertTrue(
            "Window alpha must not exceed Android 12's 0.8 obscuring opacity limit",
            CardBorderOverlay.MAX_PASS_THROUGH_ALPHA <= 0.8f
        )
    }
}
