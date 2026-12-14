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

    /** Shown while the report request is in flight. */
    const val SENDING = "⏳"

    /** Confirmed acknowledgement shown only after Supabase stored the report. */
    const val REPORT_SENT = "✓"

    /** Shown when the report could not be sent and was queued locally instead. */
    const val REPORT_QUEUED = "💾"

    /** Drag handle glyph for the small draggable part of the bubble. */
    const val DRAG_HANDLE = "≡"

    /** The report control keeps its report icon while an offer is active. */
    fun iconWhileOfferActive(): String = REPORT

    /** Acknowledgement shown right after a report is sent. */
    fun iconAfterReportAck(): String = REPORT_SENT

    fun reportIcon(): String = REPORT

    fun dragHandleIcon(): String = DRAG_HANDLE
}
