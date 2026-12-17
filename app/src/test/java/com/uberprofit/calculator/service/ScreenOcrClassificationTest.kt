package com.uberprofit.calculator.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Tests for cause 4 of odd/tasks/detection-misses.md (D4): completed summary/rating screens must
 * win over offer classification, while raw OCR text variants of a genuine card (lost fare glyph,
 * cropped "Aceptar", fare line dropped by the HUD/ROI crop) must still be anchored as offers.
 */
class ScreenOcrClassificationTest {

    private lateinit var classifier: OcrScreenClassifier

    @Before
    fun setUp() {
        classifier = OcrScreenClassifier()
    }

    @Test
    fun testCompletionSummaryScreenMentioningUberXIsNotAnOffer() {
        val summary = """
            Viaje finalizado
            Calificar al usuario
            UberX
            ${'$'}14.50
            ${'$'}0.35/km (estimado)
            A 5 min (1.8 km)
            Viaje: 14 min (5.2 km)
        """.trimIndent()

        val classification = classifier.classify(summary)
        assertTrue(
            "El resumen del viaje debe clasificarse como viaje finalizado",
            classification.isCompletedScreen
        )
        assertFalse(
            "Una pantalla de resumen que menciona UberX no debe tratarse como oferta",
            classification.isOffer
        )
        assertEquals("Viaje finalizado", classification.statusDescription)
        assertTrue(
            "La pantalla conserva el marcador de oferta (UberX) que antes ganaba la precedencia",
            classification.hasTripMarker
        )
    }

    @Test
    fun testRatingScreenWithMetricsIsNotAnOffer() {
        val rating = """
            ¿Cómo te fue con el viaje?
            UberX
            ${'$'}6.40
            5.2 km · 14 min
        """.trimIndent()

        val classification = classifier.classify(rating)
        assertTrue(classification.isCompletedScreen)
        assertFalse(
            "La pantalla de calificación no debe tratarse como oferta",
            classification.isOffer
        )
    }

    @Test
    fun testCashCollectionSummaryScreenCompletesInsteadOfBeingAnOffer() {
        val summary = """
            Cobro al usuario
            Recibiste ${'$'}8.20 en efectivo
            UberX · 3.4 km · 11 min
        """.trimIndent()

        val classification = classifier.classify(summary)
        assertTrue("El cobro al usuario cierra el viaje", classification.isCompletedScreen)
        assertFalse(
            "El resumen de cobro con UberX y métricas no debe tratarse como oferta",
            classification.isOffer
        )
    }

    @Test
    fun testFullOfferCardOutsideUberForegroundIsNotAnOffer() {
        val card = """
            UberX
            ${'$'}6.99
            ${'$'}0.22/km (estimado)
            A 6 min (1.8 km)
            Viaje: 1 h 4 min (29.5 km)
            Aceptar
        """.trimIndent()
        assertTrue(classifier.classify(card, isUberForeground = true).isOffer)
        assertFalse(
            "Un cartel completo fuera de Uber no debe publicarse como oferta",
            classifier.classify(card, isUberForeground = false).isOffer
        )
    }

    @Test
    fun testHeadsUpNotificationOfferStillDetectedOutsideUberForeground() {
        val banner = """
            Uber · Ahora
            Nueva solicitud: UberX
            ${'$'}3.75 · 4.2 km · 12 min
        """.trimIndent()
        assertTrue(
            "La notificación heads-up debe seguir detectándose aunque Uber no esté en primer plano",
            classifier.classify(banner, isUberForeground = false).isOffer
        )
    }

    @Test
    fun testGenuineOfferCardIsStillAnOffer() {
        val card = """
            UberX
            ${'$'}6.99
            ${'$'}0.22/km (estimado)
            A 6 min (1.8 km)
            Viaje: 1 h 4 min (29.5 km)
            Aceptar
        """.trimIndent()

        val classification = classifier.classify(card)
        assertTrue(classification.isOffer)
        assertFalse(classification.isCompletedScreen)
    }

    @Test
    fun testInTripCompleteButtonAndPromoNotificationsDoNotCompleteTheTrip() {
        val activeTrip = """
            Llegando al destino
            Desliza para completar viaje
            Completar UberX
        """.trimIndent()
        assertFalse(
            "El botón de completar viaje durante el viaje no es la pantalla de resumen",
            classifier.classify(activeTrip).isCompletedScreen
        )

        val promo = "Recibiste un extra de ${'$'}2.00!\nToca aquí para ver el recibo"
        assertFalse(classifier.classify(promo).isCompletedScreen)
    }

    @Test
    fun testHowWouldYouRateUserVariantIsCompleted() {
        val rating = """
            ¿Cómo calificarías al usuario?
            Carlos
            Calificar usuario
        """.trimIndent()
        val classification = classifier.classify(rating)
        assertTrue("La pantalla real de calificación del usuario debe cerrar el viaje", classification.isCompletedScreen)
        assertFalse(classification.isOffer)
    }

    @Test
    fun testTripFinishedWordingVariantsAreCompleted() {
        assertTrue(classifier.classify("Viaje terminado\nCalificar pasajero").isCompletedScreen)
        assertTrue(classifier.classify("Finalizaste el viaje\nCobro al usuario").isCompletedScreen)
    }

    @Test
    fun testPostTripRatingScreenIsStillDetectedAsCompleted() {
        val rating = "Viaje finalizado\nCalificar al usuario\n¿Cómo te fue con el viaje?"
        assertTrue(classifier.classify(rating).isCompletedScreen)
    }

    @Test
    fun testIdleSearchingScreenIsNotAnOffer() {
        val classification = classifier.classify(
            "Estás conectado\nBuscando viajes\n+${'$'}0.40\n1-8 min"
        )
        assertFalse(classification.isOffer)
        assertTrue(classification.isOnline)
        assertEquals("En línea (Buscando viajes)", classification.statusDescription)
    }

    @Test
    fun testCardWithFareLineDroppedByHudExclusionIsStillAnOffer() {
        // The HUD overlay bounds and the 42% ROI crop can drop the whole fare line from the text
        // handed to the classifier. The remaining currency, distance and duration are enough.
        val cropped = """
            ${'$'}0.30/km (estimado)
            5.2 km
            14 min
        """.trimIndent()

        assertTrue(
            "La tarjeta con la línea de tarifa recortada debe seguir siendo oferta",
            classifier.classify(cropped).isOffer
        )
    }

    @Test
    fun testCardWithLostFareGlyphAndCroppedAceptarIsAnOffer() {
        val cropped = """
            3.85
            ${'$'}0.30/km
            5.2 km · 14 min
        """.trimIndent()

        assertTrue(
            "La tarjeta con glifo de tarifa perdido y sin Aceptar debe ser oferta",
            classifier.classify(cropped).isOffer
        )
    }
}
