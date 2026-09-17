package com.uberprofit.calculator.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OfferCardAnchorValidatorTest {

    private lateinit var validator: OfferCardAnchorValidator

    @Before
    fun setUp() {
        validator = OfferCardAnchorValidator()
    }

    @Test
    fun testValidOfferCardWithAceptarButton() {
        val text = """
            UberX Exclusivo
            $6.99
            $0.22/km (estimado)
            A 6 min (1.8 km)
            Viaje: 1 h 4 min (29.5 km)
            Aceptar
        """.trimIndent()
        assertTrue("Debe validar oferta con botón Aceptar y métricas de viaje", validator.isOfferCardPresent(text))
    }

    @Test
    fun testValidOfferCardWithMeInteresaButton() {
        val text = """
            Uber Priority
            $1.56
            $0.54/km (estimado)
            +$0.34 por inicio de viaje
            A 3 min (0.7 km)
            Viaje: 9 min (2.3 km)
            Me interesa
        """.trimIndent()
        assertTrue("Debe validar oferta con botón Me interesa", validator.isOfferCardPresent(text))
    }

    @Test
    fun testValidOfferCardWithVehicleAndTripMetricsWithoutExplicitButton() {
        val text = """
            UberX 15.50
            5.2 km (14 min)
        """.trimIndent()
        assertTrue("Debe validar oferta con categoría y métricas de distancia y tiempo", validator.isOfferCardPresent(text))
    }

    @Test
    fun testRejectsIdleMapScreenWithSurgeBubbleAndPoints() {
        val text = """
            Estás conectado
            Accede al nivel Diamante
            882/1000 puntos
            6%
            +$1.10
            Parque Metropolitano del Sur
            Hospital Gineco Obstétrico
            1-8 min
        """.trimIndent()
        assertFalse("Debe rechazar pantalla del mapa en espera con burbuja de tarifa dinámica", validator.isOfferCardPresent(text))
    }

    @Test
    fun testRejectsOfflineScreen() {
        val text = """
            Estás desconectado
            Conéctate para recibir viajes
        """.trimIndent()
        assertFalse("Debe rechazar pantalla de desconectado", validator.isOfferCardPresent(text))
    }

    @Test
    fun testRejectsAgendaScreen() {
        val text = """
            Agenda de solicitud de viaje
            Ver oportunidades
            Gana más en horas pico
        """.trimIndent()
        assertFalse("Debe rechazar menú de agenda", validator.isOfferCardPresent(text))
    }

    @Test
    fun testValidRealWorldQuitoOfferCardWithoutActionButtonOrVehicleCategory() {
        val text = """
            $1.76 \
            $0.35/km (estimado)
            @ Evaluación de seguridad o Tarjeta
            Xx 5.00 (3)
            A 9 min (1.8 km)
            La Concordia, Quitumbe
            Viaje: 13 min (3.4 km)
            S35 835, San Martin, Quitumbe
        """.trimIndent()
        assertTrue(
            "Debe validar oferta real de Quito aunque OCR no haya capturado 'Aceptar' ni 'UberX'",
            validator.isOfferCardPresent(text)
        )
    }
}
