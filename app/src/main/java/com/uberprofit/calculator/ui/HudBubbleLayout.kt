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

    /** Total window width: drag zone plus report zone. */
    const val WINDOW_WIDTH_DP = 68

    /** Height shared by both touch zones; also the minimum report touch target height. */
    const val HEIGHT_DP = 48

    /** Small draggable part on the left edge of the bubble. */
    const val DRAG_ZONE_WIDTH_DP = 20

    /** Always-visible report part on the right; keeps a full 48dp touch target. */
    const val REPORT_ZONE_WIDTH_DP = 48

    /** Green outline that signals active reading. */
    const val ACTIVE_OUTLINE_COLOR = "#10B981"

    const val OUTLINE_WIDTH_DP = 2
}
