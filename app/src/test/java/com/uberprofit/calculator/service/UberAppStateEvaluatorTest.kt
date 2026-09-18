package com.uberprofit.calculator.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class UberAppStateEvaluatorTest {

    private lateinit var evaluator: UberAppStateEvaluator

    @Before
    fun setUp() {
        evaluator = UberAppStateEvaluator()
    }

    @Test
    fun testIsUberPackageRecognizesUberDriver() {
        assertTrue(evaluator.isUberPackage("com.ubercab.driver"))
        assertTrue(evaluator.isUberPackage("com.ubercab.client"))
        assertFalse(evaluator.isUberPackage("com.whatsapp"))
        assertFalse(evaluator.isUberPackage("com.google.android.apps.maps"))
        assertFalse(evaluator.isUberPackage("com.uberprofit.calculator"))
        assertFalse(evaluator.isUberPackage(null))
        assertFalse(evaluator.isUberPackage(""))
    }

    @Test
    fun testUberInForegroundWithoutOfferCardIsForegroundIdleNotBackground() {
        // Uber driver app is active on map, but no offer card is visible
        val state = evaluator.evaluateState(
            eventPackage = "com.ubercab.driver",
            activeWindowPackage = "com.ubercab.driver",
            hasOfferCard = false
        )
        assertEquals("Cuando Uber está abierto en el mapa sin tarjeta, el estado debe ser FOREGROUND_IDLE y NUNCA BACKGROUND",
            UberAppState.FOREGROUND_IDLE, state)
    }

    @Test
    fun testUberInForegroundWithOfferCardIsForegroundOffer() {
        val state = evaluator.evaluateState(
            eventPackage = "com.ubercab.driver",
            activeWindowPackage = "com.ubercab.driver",
            hasOfferCard = true
        )
        assertEquals(UberAppState.FOREGROUND_OFFER, state)
    }

    @Test
    fun testNonUberAppInForegroundIsBackground() {
        val state = evaluator.evaluateState(
            eventPackage = "com.whatsapp",
            activeWindowPackage = "com.whatsapp",
            hasOfferCard = false
        )
        assertEquals("Si la app en primer plano es WhatsApp, Uber está en segundo plano",
            UberAppState.BACKGROUND, state)
    }

    @Test
    fun testNullActiveWindowWithUberEventIsForegroundIdle() {
        val state = evaluator.evaluateState(
            eventPackage = "com.ubercab.driver",
            activeWindowPackage = null,
            hasOfferCard = false
        )
        assertEquals(UberAppState.FOREGROUND_IDLE, state)
    }

    @Test
    fun testOfferCardOverNonUberAppIsForegroundOffer() {
        val state = evaluator.evaluateState(
            eventPackage = "com.google.android.apps.maps",
            activeWindowPackage = "com.google.android.apps.maps",
            hasOfferCard = true
        )
        assertEquals(
            "Una tarjeta de oferta flotante sobre Maps debe ser FOREGROUND_OFFER",
            UberAppState.FOREGROUND_OFFER,
            state
        )
    }

    @Test
    fun testOverlayHudEventPreservesUberForegroundState() {
        val state = evaluator.evaluateState(
            eventPackage = "com.uberprofit.calculator",
            activeWindowPackage = "com.uberprofit.calculator",
            hasOfferCard = false,
            wasUberForeground = true
        )
        assertEquals(
            "Eventos de nuestro propio HUD no deben enviar a Uber a BACKGROUND",
            UberAppState.FOREGROUND_IDLE,
            state
        )
    }

    @Test
    fun testSystemUiEventPreservesUberForegroundState() {
        val state = evaluator.evaluateState(
            eventPackage = "com.android.systemui",
            activeWindowPackage = null,
            hasOfferCard = false,
            wasUberForeground = true
        )
        assertEquals(
            "Eventos de barra de estado o reloj de Android no deben apagar el OCR si Uber estaba activo",
            UberAppState.FOREGROUND_IDLE,
            state
        )
    }

    @Test
    fun testSystemUiEventWhileInWhatsAppRemainsBackground() {
        val state = evaluator.evaluateState(
            eventPackage = "com.android.systemui",
            activeWindowPackage = null,
            hasOfferCard = false,
            wasUberForeground = false
        )
        assertEquals(
            "Si Uber ya estaba en segundo plano, un evento del sistema debe mantener BACKGROUND",
            UberAppState.BACKGROUND,
            state
        )
    }
}
