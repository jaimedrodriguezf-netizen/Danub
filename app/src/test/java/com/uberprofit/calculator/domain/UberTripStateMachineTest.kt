package com.uberprofit.calculator.domain

import org.junit.Assert.*
import org.junit.Test

class UberTripStateMachineTest {

    private fun createDummyEvaluation(fare: Double = 5.50): TripEvaluation {
        val offer = OfferData(
            rawText = "Viaje UberX por $5.50",
            pay = fare,
            pickupDistanceKm = 1.0,
            pickupDurationMinutes = 4,
            tripDistanceKm = 4.0,
            tripDurationMinutes = 12
        )
        val metrics = CalculationMetrics(
            pay = fare,
            totalDistanceKm = 5.0,
            totalDurationMinutes = 16,
            operatingCost = 1.75,
            netProfit = 3.75,
            profitMarginPercentage = 68.0,
            grossRatePerKm = 1.10,
            netRatePerKm = 0.75,
            effectiveHourlyRate = 14.06
        )
        return TripEvaluation(
            offer = offer,
            metrics = metrics,
            category = Category.GREAT,
            isProfitable = true
        )
    }

    @Test
    fun testInitialStateIsUnknown() {
        val sm = UberTripStateMachine()
        assertEquals(UberDriverState.UNKNOWN, sm.currentState)
        assertNull(sm.currentAcceptedOffer)
    }

    @Test
    fun testTransitionSearchingToOffer() {
        val sm = UberTripStateMachine()
        sm.onSearchingDetected()
        assertEquals(UberDriverState.SEARCHING, sm.currentState)

        val eval = createDummyEvaluation(6.20)
        sm.onOfferDetected(eval)
        assertEquals(UberDriverState.OFFER_RECEIVED, sm.currentState)
        assertEquals(eval, sm.currentAcceptedOffer)
    }

    @Test
    fun testTransitionOfferToInTrip() {
        val sm = UberTripStateMachine()
        val eval = createDummyEvaluation(7.50)
        sm.onOfferDetected(eval)
        sm.onInTripDetected()

        assertEquals(UberDriverState.IN_TRIP, sm.currentState)
        assertTrue(sm.tripStartTimestamp > 0L)
        assertEquals(eval, sm.currentAcceptedOffer)
    }

    @Test
    fun testTripCompletionGeneratesRecord() {
        var completedRecord: CompletedTripRecord? = null
        val sm = UberTripStateMachine(
            onTripCompleted = { completedRecord = it }
        )

        val eval = createDummyEvaluation(8.00)
        sm.onOfferDetected(eval)
        sm.onInTripDetected()
        sm.onTripCompletedDetected(actualPay = 8.50, notes = "Propina extra de $0.50")

        assertEquals(UberDriverState.TRIP_COMPLETED, sm.currentState)
        assertNotNull(completedRecord)
        assertEquals(8.00, completedRecord!!.estimatedPay, 0.001)
        assertEquals(8.50, completedRecord!!.actualPay, 0.001)
        assertEquals("GREAT", completedRecord!!.profitCategory)
        assertEquals("Propina extra de $0.50", completedRecord!!.driverNotes)
        assertEquals("OK", completedRecord!!.driverVerdict)
    }

    @Test
    fun testReturningToSearchingFromInTripTriggersCompletion() {
        var completedCalled = false
        val sm = UberTripStateMachine(
            onTripCompleted = { completedCalled = true },
            minTripDurationMs = 0L
        )

        val eval = createDummyEvaluation(4.20)
        sm.onOfferDetected(eval)
        sm.onInTripDetected()

        // Driver finishes trip and app returns to map searching
        sm.onSearchingDetected()

        assertEquals(UberDriverState.SEARCHING, sm.currentState)
        assertTrue("onTripCompleted should have been called", completedCalled)
        assertNotNull(sm.lastCompletedTrip)
        assertEquals(4.20, sm.lastCompletedTrip!!.estimatedPay, 0.001)
    }

    @Test
    fun testOfflineFromInTripTriggersCompletion() {
        var completedRecord: CompletedTripRecord? = null
        val sm = UberTripStateMachine(
            onTripCompleted = { completedRecord = it },
            minTripDurationMs = 0L
        )

        val eval = createDummyEvaluation(9.10)
        sm.onOfferDetected(eval)
        sm.onInTripDetected()
        sm.onOfflineDetected()

        assertEquals(UberDriverState.OFFLINE, sm.currentState)
        assertNotNull(completedRecord)
        assertEquals(9.10, completedRecord!!.estimatedPay, 0.001)
    }

    @Test
    fun testBriefSearchingRightAfterAcceptanceDoesNotTriggerFalseCompletion() {
        var completedCalled = false
        val sm = UberTripStateMachine(
            onTripCompleted = { completedCalled = true },
            minTripDurationMs = 45_000L
        )

        val eval = createDummyEvaluation(5.00)
        sm.onOfferDetected(eval)
        sm.onInTripDetected()

        // Uber briefly shows map (3 seconds after acceptance)
        sm.onSearchingDetected(now = sm.tripStartTimestamp + 3000L)

        // Must still be IN_TRIP, not completed!
        assertEquals(UberDriverState.IN_TRIP, sm.currentState)
        assertFalse("No debe completar el viaje falso de 3 segundos", completedCalled)
    }

    @Test
    fun testMultipleOffersReplacesCurrentOfferWhenNotInTrip() {
        val sm = UberTripStateMachine()
        val eval1 = createDummyEvaluation(3.50)
        val eval2 = createDummyEvaluation(8.00)

        sm.onOfferDetected(eval1)
        assertEquals(3.50, sm.currentAcceptedOffer!!.offer.pay, 0.001)

        // Driver ignores first offer, second offer arrives
        sm.onOfferDetected(eval2)
        assertEquals(8.00, sm.currentAcceptedOffer!!.offer.pay, 0.001)
        assertEquals(UberDriverState.OFFER_RECEIVED, sm.currentState)
    }

    @Test
    fun testResetClearsStateAndAcceptedOffer() {
        val sm = UberTripStateMachine()
        val eval = createDummyEvaluation(5.00)
        sm.onOfferDetected(eval)
        sm.onInTripDetected()

        sm.reset()
        assertEquals(UberDriverState.UNKNOWN, sm.currentState)
        assertNull(sm.currentAcceptedOffer)
        assertEquals(0L, sm.tripStartTimestamp)
    }

    @Test
    fun testDurationIsAtLeastOneMinute() {
        var record: CompletedTripRecord? = null
        val sm = UberTripStateMachine(
            onTripCompleted = { record = it }
        )

        val eval = createDummyEvaluation(6.00)
        sm.onOfferDetected(eval)
        sm.onInTripDetected()
        sm.onTripCompletedDetected()

        assertNotNull(record)
        assertTrue("Duration must be >= 1 min even for immediate completion", record!!.actualDurationMin >= 1)
    }

    @Test
    fun testInTripWithoutPriorOfferDetectedStillGeneratesCompletedRecord() {
        var record: CompletedTripRecord? = null
        val sm = UberTripStateMachine(
            onTripCompleted = { record = it }
        )

        // Trip starts directly (e.g. driver was already assigned or accepted from notification)
        sm.onInTripDetected()
        assertEquals(UberDriverState.IN_TRIP, sm.currentState)

        sm.onTripCompletedDetected(actualPay = 4.50, notes = "Viaje directo asignado")
        assertEquals(UberDriverState.TRIP_COMPLETED, sm.currentState)
        assertNotNull(record)
        assertEquals(4.50, record!!.actualPay, 0.001)
        assertEquals("Viaje directo asignado", record!!.driverNotes)
        assertEquals("UNKNOWN", record!!.profitCategory)
    }

    @Test
    fun testOfferIsClearedUponTripCompletion() {
        val sm = UberTripStateMachine()
        val eval = createDummyEvaluation(5.20)
        sm.onOfferDetected(eval)
        sm.onInTripDetected()
        assertEquals(eval, sm.currentAcceptedOffer)

        sm.onTripCompletedDetected()
        assertEquals(UberDriverState.TRIP_COMPLETED, sm.currentState)
        assertNull("currentAcceptedOffer debe ser null al completar el viaje", sm.currentAcceptedOffer)
        assertEquals("tripStartTimestamp debe ser 0L tras completar", 0L, sm.tripStartTimestamp)
        assertNotNull(sm.lastCompletedTrip)
        assertEquals(5.20, sm.lastCompletedTrip!!.estimatedPay, 0.001)
    }

    @Test
    fun testCannotDirectlyTransitionFromTripCompletedToInTrip() {
        val sm = UberTripStateMachine()
        val eval = createDummyEvaluation(4.00)
        sm.onOfferDetected(eval)
        sm.onInTripDetected()
        sm.onTripCompletedDetected()
        assertEquals(UberDriverState.TRIP_COMPLETED, sm.currentState)

        // Residual screen text (e.g. 'llegando al destino' still fading) tries to trigger IN_TRIP
        sm.onInTripDetected()
        assertEquals("No debe transicionar directamente de TRIP_COMPLETED a IN_TRIP", UberDriverState.TRIP_COMPLETED, sm.currentState)

        // Must first return to SEARCHING
        sm.onSearchingDetected()
        assertEquals(UberDriverState.SEARCHING, sm.currentState)

        // Now a new trip can start
        sm.onInTripDetected()
        assertEquals(UberDriverState.IN_TRIP, sm.currentState)
    }

    @Test
    fun testRepeatedSearchingCallsDoNotDuplicateCompletionRecord() {
        var completionCount = 0
        val sm = UberTripStateMachine(
            onTripCompleted = { completionCount++ },
            minTripDurationMs = 0L
        )

        val eval = createDummyEvaluation(7.00)
        sm.onOfferDetected(eval)
        sm.onInTripDetected()

        // First transition to searching triggers completion
        sm.onSearchingDetected()
        assertEquals(1, completionCount)
        assertEquals(UberDriverState.SEARCHING, sm.currentState)

        // Subsequent searching detections must NOT re-emit completion
        sm.onSearchingDetected()
        sm.onSearchingDetected()
        assertEquals("No debe emitir registros duplicados de viaje", 1, completionCount)
    }

    @Test
    fun testShortInTripWithoutOfferReturnsToSearchingWithoutEmittingGhostRecord() {
        var completionCount = 0
        val sm = UberTripStateMachine(
            onTripCompleted = { completionCount++ },
            minTripDurationMs = 45_000L,
            minTripWithoutOfferDurationMs = 120_000L
        )

        // False positive in-trip from map OCR (no offer accepted)
        sm.onInTripDetected()
        assertEquals(UberDriverState.IN_TRIP, sm.currentState)

        // 30 seconds later, returns to searching (< 120s threshold)
        sm.onSearchingDetected(now = sm.tripStartTimestamp + 30_000L)
        assertEquals(UberDriverState.SEARCHING, sm.currentState)
        assertEquals("Falso positivo corto sin oferta no debe generar registro completado", 0, completionCount)
        assertNull(sm.lastCompletedTrip)
    }

    @Test
    fun testLongInTripWithoutOfferCompletesNormallyOnSearching() {
        var completionCount = 0
        val sm = UberTripStateMachine(
            onTripCompleted = { completionCount++ },
            minTripDurationMs = 45_000L,
            minTripWithoutOfferDurationMs = 120_000L
        )

        // Real trip driven where offer was missed by OCR
        sm.onInTripDetected()
        val start = sm.tripStartTimestamp

        // 180 seconds later (3 min > 120s threshold), driver returns to searching
        sm.onSearchingDetected(now = start + 180_000L)
        assertEquals(UberDriverState.SEARCHING, sm.currentState)
        assertEquals(1, completionCount)
        assertNotNull(sm.lastCompletedTrip)
        assertEquals(3, sm.lastCompletedTrip!!.actualDurationMin)
    }
}
