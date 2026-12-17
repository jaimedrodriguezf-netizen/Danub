package com.uberprofit.calculator.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripRatingPolicyTest {

    @Test
    fun comparesEstimatedAndActualPayWithinCentTolerance() {
        assertEquals(PaymentMatch.SAME, TripRatingPolicy.paymentMatch(5.00, 5.00))
        assertEquals(PaymentMatch.SAME, TripRatingPolicy.paymentMatch(5.00, 5.01))
        assertEquals(PaymentMatch.MORE, TripRatingPolicy.paymentMatch(4.80, 5.00))
        assertEquals(PaymentMatch.LESS, TripRatingPolicy.paymentMatch(5.00, 4.80))
        assertEquals(PaymentMatch.UNKNOWN, TripRatingPolicy.paymentMatch(0.0, 5.0))
        assertEquals(PaymentMatch.UNKNOWN, TripRatingPolicy.paymentMatch(5.0, 0.0))
    }

    @Test
    fun fiveStarsSubmitsImmediatelyButLowerStarsNeedAReason() {
        assertTrue(TripRatingPolicy.canSubmit(5, null))
        assertTrue(TripRatingPolicy.canSubmit(4, "ZONA_SEGURA"))
        assertFalse(TripRatingPolicy.canSubmit(4, null))
        assertFalse(TripRatingPolicy.canSubmit(3, " "))
        assertFalse(TripRatingPolicy.canSubmit(0, "ZONA_SEGURA"))
        assertFalse(TripRatingPolicy.canSubmit(6, "ZONA_SEGURA"))
        assertTrue(TripRatingPolicy.requiresReason(1))
        assertTrue(TripRatingPolicy.requiresReason(4))
        assertFalse(TripRatingPolicy.requiresReason(5))
    }

    @Test
    fun formatsPaymentSummaryAndTrimsComment() {
        assertEquals("$5.00", TripRatingPolicy.formatPay(5.0))
        assertEquals(
            "Coincidió con lo estimado ($5.00)",
            TripRatingPolicy.paymentSummary(5.0, 5.0, PaymentMatch.SAME)
        )
        assertEquals(
            "Estimado $4.80 · Diferencia +$0.20",
            TripRatingPolicy.paymentSummary(4.80, 5.00, PaymentMatch.MORE)
        )
        assertEquals(
            "Estimado $5.00 · Faltaron $0.20",
            TripRatingPolicy.paymentSummary(5.00, 4.80, PaymentMatch.LESS)
        )
        assertEquals("ok", TripRatingPolicy.normalizeComment("  ok  "))
        assertNull(TripRatingPolicy.normalizeComment("   "))
    }

    @Test
    fun quickReasonsKeepFourMostUsedOptions() {
        assertEquals(4, TripRatingPolicy.QUICK_REASONS.size)
        val codes = TripRatingPolicy.QUICK_REASONS.map { it.code }
        assertEquals(listOf("PAGO_NO_COINCIDE", "ZONA_INSEGURA", "FUERA_DE_ZONA", "SIN_RETORNO"), codes)
        assertTrue(TripRatingPolicy.QUICK_REASONS.all { option -> option.label.isNotBlank() })
    }
}
