package com.uberprofit.calculator.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The floating bubble is the app-active status indicator and hosts the report entry:
 * it stays green while an offer is active instead of turning into a separate report
 * button. Only the brief post-send acknowledgement may replace the status icon.
 */
class HudStatusBubbleIconTest {

    @Test
    fun testBubbleKeepsActiveIconWhileOfferIsActive() {
        assertEquals(
            "The green active-status bubble must stay green during an offer",
            HudStatusBubbleIcon.ACTIVE,
            HudStatusBubbleIcon.iconWhileOfferActive()
        )
    }

    @Test
    fun testBubbleShowsBriefAckAfterSendingAReport() {
        assertEquals(HudStatusBubbleIcon.REPORT_SENT, HudStatusBubbleIcon.iconAfterReportAck())
    }

    @Test
    fun testActiveIconIsTheGreenStatusEmoji() {
        assertEquals("🟢", HudStatusBubbleIcon.ACTIVE)
    }
}
