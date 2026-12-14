package com.uberprofit.calculator.ui

/**
 * Geometry and visual contract for the unified floating HUD bubble.
 *
 * The single floating control hosts two side-by-side touch zones inside one green-outlined
 * capsule: a narrow drag handle and an always-visible report button. The green outline is
 * the "Danub active and reading data" indicator, so it stays green regardless of the
 * selected operation mode.
 */
object HudBubbleLayout {

    /** Small draggable part on the left edge of the bubble. */
    const val DRAG_ZONE_WIDTH_DP = 20

    /** Always-visible report part on the right; keeps a full 48dp touch target. */
    const val REPORT_ZONE_WIDTH_DP = 48

    /** Bubble content width: drag zone plus report zone. */
    const val BUBBLE_WIDTH_DP = DRAG_ZONE_WIDTH_DP + REPORT_ZONE_WIDTH_DP

    /**
     * Window width with 2dp slack for density rounding (e.g. 68dp at 2.625 density truncates
     * to 178px while the children measure 179px). The window must never clip the bubble.
     */
    const val WINDOW_WIDTH_DP = BUBBLE_WIDTH_DP + 2

    /** Height shared by both touch zones; also the minimum report touch target height. */
    const val HEIGHT_DP = 48

    /** Green outline that signals active reading. */
    const val ACTIVE_OUTLINE_COLOR = "#10B981"

    const val OUTLINE_WIDTH_DP = 2
}
