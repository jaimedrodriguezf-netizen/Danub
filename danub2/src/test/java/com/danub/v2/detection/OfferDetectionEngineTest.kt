package com.danub.v2.detection

import com.danub.v2.domain.Category
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfferDetectionEngineTest {

    private val engine = OfferDetectionEngine()

    @Test
    fun `evaluates a real Uber Priority offer card`() {
        val card = """
            Uber Priority
            ${'$'}1.56
            ${'$'}0.54/km (estimado)
            A 3 min (0.7 km)
            Viaje: 9 min (2.3 km)
            Me interesa
        """.trimIndent()

        val evaluation = engine.evaluate(card)

        assertNotNull(evaluation)
        assertEquals(1.56, evaluation!!.offer.pay, 0.001)
        assertEquals(3.0, evaluation.metrics.totalDistanceKm, 0.001)
        assertEquals(12, evaluation.metrics.totalDurationMinutes)
        assertTrue(evaluation.metrics.effectiveHourlyRate > 0.0)
        assertTrue(evaluation.category != Category.UNKNOWN)
    }

    @Test
    fun `rejects idle map and offline screens`() {
        val idle = """
            Estás conectado
            Accede al nivel Diamante
            882/1000 puntos
            6%
            Parque Metropolitano del Sur
            1-8 min
        """.trimIndent()
        assertNull(engine.evaluate(idle))
        assertNull(engine.evaluate("Estás desconectado\nConéctate para recibir viajes"))
        assertNull(engine.evaluate(""))
    }

    @Test
    fun `rejects plain text without a full offer card`() {
        assertNull(engine.evaluate("Hola, ¿cómo estás? \$5 por favor"))
        assertNull(engine.evaluate("Pago total del dia \$25.00"))
    }
}
