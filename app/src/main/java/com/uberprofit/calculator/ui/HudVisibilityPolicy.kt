package com.uberprofit.calculator.ui

/**
 * Single visibility rule for the floating HUD.
 *
 * The status bubble and the offer overlay belong to an active monitoring session. Once the
 * OCR bot is stopped, no accessibility reconnect, foreground transition, activity resume, or
 * late offer evaluation may bring the HUD back.
 */
object HudVisibilityPolicy {

    /** Whether any HUD content (status bubble or offer overlay) may be shown. */
    fun canShowHud(isBotActive: Boolean): Boolean = isBotActive
}
