package com.uberprofit.calculator.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Regression guard for the HUD report control: an unanswered panel must never file a report.
 * Only an explicit category tap may send feedback.
 */
class ErrorPanelAutoCloseTest {

    @Test
    fun testUnansweredPanelClosesWithoutSendingAReport() {
        assertFalse(
            "The 5s countdown must not auto-send a GENERAL_BUG report",
            ErrorPanelAutoClose.sendsReportOnTimeout()
        )
    }

    @Test
    fun testPromptAnnouncesTheCloseInsteadOfAnAutomaticReport() {
        val prompt = ErrorPanelAutoClose.promptText(5)

        assertEquals("🚨 ¿Qué falló? (Cierra en 5s)", prompt)
        assertFalse("The prompt must not promise an automatic report", prompt.contains("Auto en"))
    }

    @Test
    fun testPromptCountsTheRemainingSecondsDown() {
        assertEquals("🚨 ¿Qué falló? (Cierra en 1s)", ErrorPanelAutoClose.promptText(1))
    }

    @Test
    fun testPanelStaysOpenForAShortWindowOnly() {
        assertEquals(5, ErrorPanelAutoClose.CLOSE_AFTER_SECONDS)
    }
}
