package com.uberprofit.calculator.ui

/**
 * Closing rules for the HUD error-category panel opened from the report control.
 *
 * The panel never files a report on its own: an unanswered panel only closes, and the prompt says
 * so. Feedback is sent exclusively from an explicit category tap (or the manual form in Ajustes),
 * so a stray tap on the floating panel cannot create a synthetic report.
 */
object ErrorPanelAutoClose {

    /** Seconds the panel stays open before it closes itself. */
    const val CLOSE_AFTER_SECONDS = 5

    /** Countdown label shown while the panel waits for an explicit category. */
    fun promptText(secondsLeft: Int): String =
        "🚨 ¿Qué falló? (Cierra en ${secondsLeft.coerceAtLeast(0)}s)"

    /**
     * Timeout behaviour, kept as an explicit decision so reintroducing an implicit report
     * breaks a test instead of silently flooding the feedback table.
     */
    fun sendsReportOnTimeout(): Boolean = false
}
