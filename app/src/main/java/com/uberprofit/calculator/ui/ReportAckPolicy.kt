package com.uberprofit.calculator.ui

/**
 * Icon policy for a report in flight on the floating HUD button.
 *
 * [delivered] is null while the request is running, true only after Supabase confirms the
 * feedback row was stored, and false when the report had to be queued offline.
 */
object ReportAckPolicy {

    fun iconFor(delivered: Boolean?): String = when (delivered) {
        null -> HudStatusBubbleIcon.SENDING
        true -> HudStatusBubbleIcon.iconAfterReportAck()
        false -> HudStatusBubbleIcon.REPORT_QUEUED
    }
}
