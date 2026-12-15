package com.uberprofit.calculator.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CompletionPayParserTest {

    @Test
    fun `reads completed trip pay from common completion screen wordings`() {
        assertEquals(2.13, CompletionPayParser.parse("Cobro en efectivo\n$2.13") ?: 0.0, 0.001)
        assertEquals(2.13, CompletionPayParser.parse("Ganaste $2.13") ?: 0.0, 0.001)
        assertEquals(12.5, CompletionPayParser.parse("Ganancias del viaje: USD 12,50") ?: 0.0, 0.001)
        assertEquals(2.13, CompletionPayParser.parse("2.13 efectivo") ?: 0.0, 0.001)
    }

    @Test
    fun `does not mistake bonuses or ratings for completion pay`() {
        assertNull(CompletionPayParser.parse("Recibiste un extra de $2.00! Toca aquí"))
        assertNull(CompletionPayParser.parse("Calificar al usuario\n★ 5.00 (120)\n+$0.50 incluido"))
    }
}
