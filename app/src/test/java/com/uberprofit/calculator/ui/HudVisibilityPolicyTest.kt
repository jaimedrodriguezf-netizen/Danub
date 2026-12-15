package com.uberprofit.calculator.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The floating HUD must belong to an active monitoring session. Once the bot is stopped it
 * must never reappear from an accessibility reconnect, a foreground transition, an activity
 * resume, or a late offer evaluation.
 */
class HudVisibilityPolicyTest {

    @Test
    fun testStoppedBotNeverShowsTheFloatingHud() {
        assertFalse(HudVisibilityPolicy.canShowHud(isBotActive = false))
    }

    @Test
    fun testActiveBotCanShowTheFloatingHud() {
        assertTrue(HudVisibilityPolicy.canShowHud(isBotActive = true))
    }
}
