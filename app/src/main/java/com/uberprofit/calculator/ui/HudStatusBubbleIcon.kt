package com.uberprofit.calculator.ui

/**
 * Glyphs for the unified floating HUD bubble.
 *
 * The green outline is the app-active/reading indicator. Inside the bubble the left drag
 * handle moves the HUD and the right report button stays visible at all times, showing the
 * report glyph during offers and only the brief post-send acknowledgement after a report.
 */
object HudStatusBubbleIcon {

    /** Always-visible report glyph. */
    const val REPORT = "👎"

    /** Brief acknowledgement shown right after a report is sent. */
    const val REPORT_SENT = "✓"

    /** Drag handle glyph for the small draggable part of the bubble. */
    const val DRAG_HANDLE = "≡"

    /** The report control keeps its report icon while an offer is active. */
    fun iconWhileOfferActive(): String = REPORT

    /** Acknowledgement shown right after a report is sent. */
    fun iconAfterReportAck(): String = REPORT_SENT

    fun reportIcon(): String = REPORT

    fun dragHandleIcon(): String = DRAG_HANDLE
}
