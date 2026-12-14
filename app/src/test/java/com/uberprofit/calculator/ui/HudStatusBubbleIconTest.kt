package com.uberprofit.calculator.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Icons for the unified floating HUD control: a drag handle and an always-visible report
 * button live inside one green-outlined bubble. The green outline signals that Danub is
 * active and reading data, so the report icon never turns into a status emoji.
 */
class HudStatusBubbleIconTest {

    @Test
    fun testReportIconStaysVisibleWhileOfferIsActive() {
        assertEquals(
            "The report control must keep its report icon during an offer",
            HudStatusBubbleIcon.REPORT,
            HudStatusBubbleIcon.iconWhileOfferActive()
        )
    }

    @Test
    fun testBubbleShowsBriefAckAfterSendingAReport() {
        assertEquals(HudStatusBubbleIcon.REPORT_SENT, HudStatusBubbleIcon.iconAfterReportAck())
        assertEquals("✓", HudStatusBubbleIcon.REPORT_SENT)
    }

    @Test
    fun testSendingAndQueuedGlyphsAreDistinctFromTheConfirmedCheck() {
        assertNotEquals(HudStatusBubbleIcon.REPORT_SENT, HudStatusBubbleIcon.SENDING)
        assertNotEquals(HudStatusBubbleIcon.REPORT_SENT, HudStatusBubbleIcon.REPORT_QUEUED)
        assertNotEquals(HudStatusBubbleIcon.SENDING, HudStatusBubbleIcon.REPORT_QUEUED)
    }

    @Test
    fun testReportIconIsTheAlwaysVisibleReportGlyph() {
        assertEquals("👎", HudStatusBubbleIcon.REPORT)
        assertEquals(HudStatusBubbleIcon.REPORT, HudStatusBubbleIcon.reportIcon())
    }

    @Test
    fun testDragHandleHasItsOwnGlyphAndIsNotTheReportButton() {
        val handle = HudStatusBubbleIcon.dragHandleIcon()
        assertTrue("Drag handle glyph must not be empty", handle.isNotBlank())
        assertNotEquals("Drag handle must differ from the report glyph", HudStatusBubbleIcon.REPORT, handle)
    }
}
