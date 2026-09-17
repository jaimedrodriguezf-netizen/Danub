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
        policy = OcrThrottlePolicy(scanIntervalMs = 1400L)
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
    fun shouldThrottleDuringInTripToSaveBatteryAndPreventOverheating() {
        policy.scanIntervalMs = 2400L
        policy.inTripScanIntervalMs = 4500L
        policy.isInTrip = true

        val at3000 = policy.shouldProcess(currentTimeMs = 4000L, lastScanTimeMs = 1000L, isProcessing = false)
        assertFalse("Durante el viaje no debe procesar a los 3000ms (el intervalo es 4500ms)", at3000)

        val at4600 = policy.shouldProcess(currentTimeMs = 5600L, lastScanTimeMs = 1000L, isProcessing = false)
        assertTrue("Durante el viaje debe procesar tras cumplirse el intervalo relajado de 4500ms", at4600)
    }

    @Test
    fun shouldThrottleWhenUberInBackgroundToAvoidThermalRunaway() {
        policy.scanIntervalMs = 2400L
        policy.backgroundScanIntervalMs = 6000L
        policy.isUberForeground = false

        val at3000 = policy.shouldProcess(currentTimeMs = 4000L, lastScanTimeMs = 1000L, isProcessing = false)
        assertFalse("Con Uber en segundo plano no debe procesar a los 3000ms", at3000)

        val at6100 = policy.shouldProcess(currentTimeMs = 7100L, lastScanTimeMs = 1000L, isProcessing = false)
        assertTrue("Con Uber en segundo plano debe procesar tras cumplirse el intervalo de 6000ms", at6100)
    }
}
