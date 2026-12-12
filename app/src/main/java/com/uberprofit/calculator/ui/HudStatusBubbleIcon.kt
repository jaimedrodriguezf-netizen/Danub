package com.uberprofit.calculator.ui

/**
 * Icons for the single floating HUD bubble.
 *
 * The bubble is the app-active status indicator and hosts the report entry at the same
 * time: while an offer is active it keeps showing the green status icon instead of
 * turning into a separate report button, and a tap opens the error-category panel.
 * Only the brief post-send acknowledgement replaces the status icon for two seconds.
 */
object HudStatusBubbleIcon {

    /** Green bubble shown while Danub is active, offer or not. */
    const val ACTIVE = "🟢"

    /** Brief acknowledgement shown right after a report is sent. */
    const val REPORT_SENT = "✓"

    /** The bubble keeps its active status icon while an offer is active. */
    fun iconWhileOfferActive(): String = ACTIVE

    /** Acknowledgement shown right after a report is sent. */
    fun iconAfterReportAck(): String = REPORT_SENT
}
