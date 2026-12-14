package com.uberprofit.calculator.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Geometry contract for the unified floating HUD bubble: the drag zone and the always-visible
 * report button share one green-outlined capsule, and the report target keeps a full 48dp
 * touch target.
 */
class HudBubbleLayoutTest {

    @Test
    fun testDragZoneAndReportZoneFillTheBubbleExactly() {
        assertEquals(
            "Drag and report zones must fill the bubble width without overlapping or clipping",
            HudBubbleLayout.BUBBLE_WIDTH_DP,
            HudBubbleLayout.DRAG_ZONE_WIDTH_DP + HudBubbleLayout.REPORT_ZONE_WIDTH_DP
        )
    }

    @Test
    fun testWindowIsWideEnoughForTheBubbleWithRoundingSlack() {
        assertTrue(
            "The HUD window must leave rounding slack so the bubble is never clipped",
            HudBubbleLayout.WINDOW_WIDTH_DP >= HudBubbleLayout.BUBBLE_WIDTH_DP + 2
        )
    }

    @Test
    fun testReportTouchTargetKeepsFullSize() {
        assertTrue(
            "Report zone width must stay at least 48dp for a reliable tap",
            HudBubbleLayout.REPORT_ZONE_WIDTH_DP >= 48
        )
        assertTrue(
            "Bubble height must stay at least 48dp for a reliable tap",
            HudBubbleLayout.HEIGHT_DP >= 48
        )
    }

    @Test
    fun testDragZoneIsOnlyASmallPartOfTheBubble() {
        assertTrue(
            "The drag zone must stay a small part of the bubble",
            HudBubbleLayout.DRAG_ZONE_WIDTH_DP < HudBubbleLayout.REPORT_ZONE_WIDTH_DP
        )
    }

    @Test
    fun testActiveOutlineIsGreen() {
        assertEquals("The active-reading outline must be green", "#10B981", HudBubbleLayout.ACTIVE_OUTLINE_COLOR)
    }
}
