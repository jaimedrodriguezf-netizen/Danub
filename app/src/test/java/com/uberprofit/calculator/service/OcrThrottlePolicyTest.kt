package com.uberprofit.calculator.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OcrThrottlePolicyTest {

    private lateinit var policy: OcrThrottlePolicy

    @Before
    fun setUp() {
        policy = OcrThrottlePolicy(scanIntervalMs = 1400L, isDriverOffline = false)
    }

    @Test
    fun shouldRemainDormantWhenDriverIsOffline() {
        policy.isDriverOffline = true
        val shouldProcess = policy.shouldProcess(
            currentTimeMs = 10000L,
            lastScanTimeMs = 1000L,
            isProcessing = false
        )
        assertFalse("Cuando el conductor está desconectado (isDriverOffline=true), el OCR debe permanecer 100% dormido", shouldProcess)
    }

    @Test
    fun shouldScanAtRelaxedCadenceDuringInTripToCatchStackedOffers() {
        policy.isInTrip = true
        policy.inTripScanIntervalMs = 4500L

        // At 3000ms elapsed (< 4500ms), should not process yet
        val tooSoon = policy.shouldProcess(
            currentTimeMs = 4000L,
            lastScanTimeMs = 1000L,
            isProcessing = false
        )
        assertFalse("Durante el viaje no debe procesar antes de cumplir el intervalo relajado de 4500ms", tooSoon)

        // At 4600ms elapsed (>= 4500ms), should process to catch stacked offers & trip completion
        val onTime = policy.shouldProcess(
            currentTimeMs = 5600L,
            lastScanTimeMs = 1000L,
            isProcessing = false
        )
        assertTrue("Durante el viaje debe procesar tras cumplirse los 4500ms para atrapar ofertas en cola", onTime)
    }

    @Test
    fun shouldScanAtBackgroundCadenceWhenUberInBackground() {
        policy.isUberForeground = false
        policy.backgroundScanIntervalMs = 2500L
        // At 1000ms elapsed (< 2500ms), should not process yet
        val tooSoon = policy.shouldProcess(
            currentTimeMs = 2000L,
            lastScanTimeMs = 1000L,
            isProcessing = false
        )
        assertFalse("No debe procesar antes de cumplir el intervalo de segundo plano", tooSoon)

        // At 3000ms elapsed (>= 2500ms), should process to catch floating offers/notifications
        val onTime = policy.shouldProcess(
            currentTimeMs = 4000L,
            lastScanTimeMs = 1000L,
            isProcessing = false
        )
        assertTrue("Debe procesar en segundo plano tras 2500ms para atrapar ofertas flotantes sobre navegación", onTime)
    }

    @Test
    fun shouldScanInTripEvenIfUberInBackgroundDuringNavigation() {
        policy.isInTrip = true
        policy.isUberForeground = false
        policy.inTripScanIntervalMs = 2000L

        val onTime = policy.shouldProcess(
            currentTimeMs = 3500L,
            lastScanTimeMs = 1000L,
            isProcessing = false
        )
        assertTrue("Durante viaje activo con navegación externa (Maps/Waze), debe procesar ofertas en cola", onTime)
    }

    @Test
    fun shouldProcessWhenWaitingInUberForeground() {
        policy.isDriverOffline = false
        policy.isInTrip = false
        policy.isUberForeground = true
        val shouldProcess = policy.shouldProcess(
            currentTimeMs = 3000L,
            lastScanTimeMs = 1000L,
            isProcessing = false
        )
        assertTrue("Cuando el conductor está esperando ofertas en Uber primer plano, procesa según el intervalo relajado", shouldProcess)
    }

    @Test
    fun shouldNotProcessIfAlreadyProcessingFrame() {
        policy.requestImmediate()
        val shouldProcess = policy.shouldProcess(
            currentTimeMs = 2000L,
            lastScanTimeMs = 500L,
            isProcessing = true
        )
        assertFalse("No debe procesar si ya hay un frame en curso", shouldProcess)
    }

    @Test
    fun shouldProcessImmediatelyWhenRequestedRegardlessOfTimeElapsed() {
        policy.requestImmediate()
        val shouldProcess = policy.shouldProcess(
            currentTimeMs = 1050L,
            lastScanTimeMs = 1000L, // Solo pasaron 50ms (menor a 1400ms)
            isProcessing = false
        )
        assertTrue("Debe procesar de inmediato cuando se solicita explícitamente", shouldProcess)
        assertFalse("La bandera de solicitud inmediata debe consumirse tras procesar", policy.isImmediateRequested)
    }

    @Test
    fun shouldProcessPeriodicallyWhenIntervalHasElapsed() {
        val shouldProcess = policy.shouldProcess(
            currentTimeMs = 2500L,
            lastScanTimeMs = 1000L, // Pasaron 1500ms (> 1400ms)
            isProcessing = false
        )
        assertTrue("Debe procesar periódicamente una vez cumplido el intervalo", shouldProcess)
    }

    @Test
    fun shouldNotProcessIfIntervalHasNotElapsedAndNoImmediateRequest() {
        val shouldProcess = policy.shouldProcess(
            currentTimeMs = 1500L,
            lastScanTimeMs = 1000L, // Solo pasaron 500ms (< 1400ms)
            isProcessing = false
        )
        assertFalse("No debe procesar si no se cumplió el intervalo y no hay pedido inmediato", shouldProcess)
    }

    @Test
    fun shouldProcessEvenIfUberStateIsUnsetBecauseOcrIsAutonomous() {
        // En la arquitectura previa el escaneo dependía erróneamente de isUberActive == true
        // El policy no depende de Uber: procesa autónomamente por tiempo
        val shouldProcess = policy.shouldProcess(
            currentTimeMs = 3000L,
            lastScanTimeMs = 1000L,
            isProcessing = false
        )
        assertTrue("El escaneo OCR es autónomo y no depende de eventos de accesibilidad", shouldProcess)
    }

    @Test
    fun shouldProcessWithFasterIntervalWhenOfferActive() {
        policy.scanIntervalMs = 4000L
        policy.activeOfferScanIntervalMs = 1800L
        policy.isOfferActive = true

        val shouldProcess = policy.shouldProcess(
            currentTimeMs = 2900L,
            lastScanTimeMs = 1000L, // Pasaron 1900ms (> 1800ms, pero < 4000ms)
            isProcessing = false
        )
        assertTrue("Cuando hay una oferta activa, debe usar el intervalo adaptativo rápido de 1800ms", shouldProcess)
    }



    @Test
    fun shouldProcessRapidlyInBurstModeWhenTriggered() {
        policy.scanIntervalMs = 2400L
        policy.burstScanIntervalMs = 150L

        // Trigger burst mode for 3500ms at t=1000ms
        policy.triggerBurst(currentTimeMs = 1000L, durationMs = 3500L)

        // First check: immediate request should be consumed
        val firstCheck = policy.shouldProcess(currentTimeMs = 1050L, lastScanTimeMs = 1000L, isProcessing = false)
        assertTrue("En el primer ciclo de burst debe procesar de inmediato", firstCheck)

        // Second check: at t=1160ms (160ms elapsed since lastScan at 1000, >= burstScanIntervalMs of 150ms)
        val secondCheck = policy.shouldProcess(currentTimeMs = 1160L, lastScanTimeMs = 1000L, isProcessing = false)
        assertTrue("Durante la ráfaga (burst) debe procesar cada 150ms", secondCheck)

        // Third check: at t=1100ms (only 100ms elapsed since lastScan at 1000, < 150ms)
        val tooFastCheck = policy.shouldProcess(currentTimeMs = 1100L, lastScanTimeMs = 1000L, isProcessing = false)
        assertFalse("Dentro del burst debe respetar los 150ms mínimos", tooFastCheck)

        // Fourth check: after burst expires at t=5000ms (1000 + 3500 = 4500ms is expiry)
        assertFalse("El burst ya no debe estar activo tras expirar el tiempo", policy.isBurstActive(5000L))
        val afterBurstCheck = policy.shouldProcess(currentTimeMs = 5000L, lastScanTimeMs = 4000L, isProcessing = false)
        assertFalse("Tras expirar el burst, debe volver al intervalo normal de 2400ms (1000ms < 2400ms)", afterBurstCheck)
    }

    @Test
    fun shouldRelaxIdleCadenceWhenAccessibilityIsActiveToPreserveBatteryAndPreventOverheating() {
        policy.scanIntervalMs = 1800L
        policy.accessibilityActiveScanIntervalMs = 6000L
        policy.isAccessibilityActive = true
        policy.isUberForeground = true
        policy.isInTrip = false
        policy.isOfferActive = false

        // At 3000ms elapsed (> 1800ms standard idle, but < 6000ms relaxed accessibility idle)
        val tooSoon = policy.shouldProcess(
            currentTimeMs = 4000L,
            lastScanTimeMs = 1000L,
            isProcessing = false
        )
        assertFalse("Con accesibilidad activa, debe relajar el escaneo en espera a 6000ms para evitar recalentamiento solar", tooSoon)

        // At 6100ms elapsed (>= 6000ms)
        val onTime = policy.shouldProcess(
            currentTimeMs = 7100L,
            lastScanTimeMs = 1000L,
            isProcessing = false
        )
        assertTrue("Tras 6000ms con accesibilidad activa, debe procesar el cuadro de seguridad", onTime)
    }
}
