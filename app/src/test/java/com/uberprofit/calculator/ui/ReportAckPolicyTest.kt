package com.uberprofit.calculator.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * The report button must show the check only after Supabase confirms the feedback was stored.
 * While the request is in flight it shows the sending glyph, and when the report is only
 * queued offline it must never show the confirmed check.
 */
class ReportAckPolicyTest {

    @Test
    fun testWhileSendingTheButtonShowsTheSendingGlyph() {
        assertEquals(HudStatusBubbleIcon.SENDING, ReportAckPolicy.iconFor(delivered = null))
    }

    @Test
    fun testDeliveredReportShowsTheCheck() {
        assertEquals(HudStatusBubbleIcon.REPORT_SENT, ReportAckPolicy.iconFor(delivered = true))
        assertEquals("✓", ReportAckPolicy.iconFor(delivered = true))
    }

    @Test
    fun testQueuedOfflineReportNeverShowsTheCheck() {
        val queuedIcon = ReportAckPolicy.iconFor(delivered = false)
        assertEquals(HudStatusBubbleIcon.REPORT_QUEUED, queuedIcon)
        assertNotEquals("A queued report was not delivered yet and must not show ✓", HudStatusBubbleIcon.REPORT_SENT, queuedIcon)
    }
}
