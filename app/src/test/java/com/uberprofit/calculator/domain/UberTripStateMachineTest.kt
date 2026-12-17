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
    fun testReturningToSearchingFromInTripRequiresPersistenceThenCompletes() {
        var completedCalled = false
        val sm = UberTripStateMachine(
            onTripCompleted = { completedCalled = true }
        )
        val base = 1_700_000_000_000L

        val eval = createDummyEvaluation(4.20)
        sm.onOfferDetected(eval)
        sm.onInTripDetected(now = base)

        // First online-map frame is only a candidate, never an instant completion.
        sm.onSearchingDetected(now = base + 5_000L)
        assertEquals(UberDriverState.IN_TRIP, sm.currentState)
        assertFalse(completedCalled)

        // The online map persists for the full persistence window -> close once.
        sm.onSearchingDetected(now = base + 15_000L)
        assertEquals(UberDriverState.SEARCHING, sm.currentState)
        assertTrue("onTripCompleted should have been called", completedCalled)
        assertNotNull(sm.lastCompletedTrip)
        assertEquals(4.20, sm.lastCompletedTrip!!.estimatedPay, 0.001)
    }

    @Test
    fun testOfflineDuringTripDoesNotCompleteAndCanResume() {
        var completedRecord: CompletedTripRecord? = null
        val sm = UberTripStateMachine(
            onTripCompleted = { completedRecord = it }
        )
        val base = 1_700_000_000_000L

        val eval = createDummyEvaluation(9.10)
        sm.onOfferDetected(eval)
        sm.onInTripDetected(now = base)
        sm.onOfflineDetected(now = base + 20_000L)

        assertEquals(UberDriverState.IN_TRIP, sm.currentState)
        assertNull(completedRecord)

        // Coming back online clears pending end state first; trip stays active.
        sm.onInTripDetected(now = base + 30_000L)
        assertEquals(UberDriverState.IN_TRIP, sm.currentState)

        // A later sustained online map closes once.
        sm.onSearchingDetected(now = base + 120_000L)
        sm.onSearchingDetected(now = base + 131_000L)
        assertEquals(UberDriverState.SEARCHING, sm.currentState)
        assertNotNull(completedRecord)
        assertEquals(9.10, completedRecord!!.estimatedPay, 0.001)
    }

    @Test
    fun testBriefSearchingRightAfterAcceptanceDoesNotTriggerFalseCompletion() {
        var completedCalled = false
        val sm = UberTripStateMachine(
            onTripCompleted = { completedCalled = true },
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
            onTripCompleted = { completionCount++ }
        )
        val base = 1_700_000_000_000L

        val eval = createDummyEvaluation(7.00)
        sm.onOfferDetected(eval)
        sm.onInTripDetected(now = base)

        sm.onSearchingDetected(now = base + 5_000L)
        sm.onSearchingDetected(now = base + 16_000L)
        assertEquals(1, completionCount)
        assertEquals(UberDriverState.SEARCHING, sm.currentState)

        // Subsequent searching detections must NOT re-emit completion
        sm.onSearchingDetected(now = base + 20_000L)
        sm.onSearchingDetected(now = base + 25_000L)
        assertEquals("No debe emitir registros duplicados de viaje", 1, completionCount)
    }

    @Test
    fun testShortInTripWithoutOfferReturnsToSearchingWithoutEmittingGhostRecord() {
        var completionCount = 0
        val sm = UberTripStateMachine(
            onTripCompleted = { completionCount++ },
        )

        // False positive in-trip from map OCR (no offer accepted)
        sm.onInTripDetected()
        assertEquals(UberDriverState.IN_TRIP, sm.currentState)

        // Returns to searching: first frame is only pending, sustained persistence discards it.
        val start = sm.tripStartTimestamp
        sm.onSearchingDetected(now = start + 30_000L)
        assertEquals(UberDriverState.IN_TRIP, sm.currentState)
        sm.onSearchingDetected(now = start + 41_000L)
        assertEquals(UberDriverState.SEARCHING, sm.currentState)
        assertEquals("Falso positivo corto sin oferta no debe generar registro completado", 0, completionCount)
        assertNull(sm.lastCompletedTrip)
    }

    // --- D3: the machine must not lock out the next trip and must not merge short trips ---

    @Test
    fun testSecondTripWithNewOfferAfterCompletionIsRecordedSeparately() {
        val records = mutableListOf<CompletedTripRecord>()
        val sm = UberTripStateMachine(onTripCompleted = { records.add(it) })

        sm.onOfferDetected(createDummyEvaluation(5.00))
        sm.onInTripDetected()
        sm.onTripCompletedDetected(actualPay = 5.00)
        assertEquals(UberDriverState.TRIP_COMPLETED, sm.currentState)

        // New offer arrives after the completion screen
        sm.onOfferDetected(createDummyEvaluation(7.25))
        assertEquals(UberDriverState.OFFER_RECEIVED, sm.currentState)

        sm.onInTripDetected()
        assertEquals(UberDriverState.IN_TRIP, sm.currentState)

        sm.onTripCompletedDetected(actualPay = 7.25)

        assertEquals("Dos viajes completados deben generar dos registros", 2, records.size)
        assertEquals(5.00, records[0].estimatedPay, 0.001)
        assertEquals(7.25, records[1].estimatedPay, 0.001)
        assertEquals(UberDriverState.TRIP_COMPLETED, sm.currentState)
        assertEquals(7.25, sm.lastCompletedTrip!!.estimatedPay, 0.001)
    }

    @Test
    fun testSecondInTripAfterCompletionIsAcceptedAndRecorded() {
        val records = mutableListOf<CompletedTripRecord>()
        val sm = UberTripStateMachine(onTripCompleted = { records.add(it) })
        val base = 1_700_000_000_000L

        // First trip whose offer was missed by OCR
        sm.onInTripDetected(now = base)
        assertEquals(UberDriverState.IN_TRIP, sm.currentState)
        sm.onTripCompletedDetected(actualPay = 4.00, now = base + 600_000L)
        assertEquals(UberDriverState.TRIP_COMPLETED, sm.currentState)
        assertEquals(1, records.size)

        // Next trip starts after the completion screen faded out (offer missed again)
        sm.onInTripDetected(now = base + 630_000L)
        assertEquals("Un nuevo viaje tras completar no debe quedar bloqueado", UberDriverState.IN_TRIP, sm.currentState)
        assertEquals(base + 630_000L, sm.tripStartTimestamp)

        sm.onTripCompletedDetected(actualPay = 6.00, now = base + 1_230_000L)

        assertEquals(2, records.size)
        assertEquals(4.00, records[0].actualPay, 0.001)
        assertEquals(6.00, records[1].actualPay, 0.001)
        assertEquals("El segundo viaje no debe fusionarse con el primero", 10, records[1].actualDurationMin)
        assertEquals(base + 630_000L, records[1].startedAt)
    }

    @Test
    fun testShortTripWithOfferEndsCleanlyInsteadOfMergingIntoNextTrip() {
        val records = mutableListOf<CompletedTripRecord>()
        val sm = UberTripStateMachine(
            onTripCompleted = { records.add(it) },
        )
        val base = 1_700_000_000_000L

        sm.onOfferDetected(createDummyEvaluation(3.10))
        sm.onInTripDetected(now = base)

        // First end-state frame is still inside the transient-screen grace
        sm.onSearchingDetected(now = base + 5_000L)
        assertEquals(UberDriverState.IN_TRIP, sm.currentState)
        assertEquals(0, records.size)

        // The end state persists: the short trip is recorded exactly once
        sm.onSearchingDetected(now = base + 20_000L)
        assertEquals(UberDriverState.SEARCHING, sm.currentState)
        assertEquals("Un viaje corto con oferta debe registrarse una sola vez", 1, records.size)
        assertEquals(3.10, records[0].estimatedPay, 0.001)
        assertEquals(1, records[0].actualDurationMin)
        assertNull(sm.currentAcceptedOffer)
        assertEquals(0L, sm.tripStartTimestamp)

        // Following trip is its own record instead of merging into the short one
        sm.onOfferDetected(createDummyEvaluation(6.40))
        sm.onInTripDetected(now = base + 60_000L)
        sm.onTripCompletedDetected(actualPay = 6.40, now = base + 660_000L)

        assertEquals(2, records.size)
        assertEquals(6.40, records[1].estimatedPay, 0.001)
        assertEquals("El viaje siguiente no debe heredar la duración del viaje corto", 10, records[1].actualDurationMin)
        assertEquals(base + 60_000L, records[1].startedAt)
    }

    @Test
    fun testPersistentOfflineDuringTripNeverEmitsCompletion() {
        val records = mutableListOf<CompletedTripRecord>()
        val sm = UberTripStateMachine(onTripCompleted = { records.add(it) })
        val base = 1_700_000_000_000L

        sm.onOfferDetected(createDummyEvaluation(2.90))
        sm.onInTripDetected(now = base)

        sm.onOfflineDetected(now = base + 4_000L)
        sm.onOfflineDetected(now = base + 25_000L)
        sm.onOfflineDetected(now = base + 120_000L)

        assertEquals(UberDriverState.IN_TRIP, sm.currentState)
        assertEquals(0, records.size)
        assertNull(sm.lastCompletedTrip)
    }

    @Test
    fun testResumedInTripDiscardsPendingShortTripEnd() {
        val records = mutableListOf<CompletedTripRecord>()
        val sm = UberTripStateMachine(onTripCompleted = { records.add(it) })
        val base = 1_700_000_000_000L

        sm.onOfferDetected(createDummyEvaluation(4.10))
        sm.onInTripDetected(now = base)

        // One transient searching frame (map loading) after accepting
        sm.onSearchingDetected(now = base + 5_000L)
        assertEquals(UberDriverState.IN_TRIP, sm.currentState)

        // Trip really continues: the pending end-state observation must be discarded
        sm.onInTripDetected(now = base + 30_000L)
        sm.onSearchingDetected(now = base + 32_000L)

        assertEquals("Un parpadeo previo no debe completar el viaje en curso", UberDriverState.IN_TRIP, sm.currentState)
        assertEquals(0, records.size)

        // End state persists from the second observation onwards
        sm.onSearchingDetected(now = base + 45_000L)
        assertEquals(UberDriverState.SEARCHING, sm.currentState)
        assertEquals(1, records.size)
    }

    @Test
    fun testLongInTripWithoutOfferDoesNotEmitGhostRecordOnSearching() {
        var completionCount = 0
        val sm = UberTripStateMachine(
            onTripCompleted = { completionCount++ }
        )
        val base = 1_700_000_000_000L

        // In-trip observation without a bound offer (e.g. missed offer).
        sm.onInTripDetected(now = base)

        // A sustained online map discards the ghost observation without a record.
        sm.onSearchingDetected(now = base + 180_000L)
        assertEquals(UberDriverState.IN_TRIP, sm.currentState)
        assertEquals(0, completionCount)
        sm.onSearchingDetected(now = base + 191_000L)
        assertEquals(UberDriverState.SEARCHING, sm.currentState)
        assertEquals(0, completionCount)
        assertNull(sm.lastCompletedTrip)
        assertEquals(0L, sm.tripStartTimestamp)
    }

    @Test
    fun testExplicitCompletionFromAcceptedOfferWithoutInTripMarkersClosesTrip() {
        val records = mutableListOf<CompletedTripRecord>()
        val sm = UberTripStateMachine(onTripCompleted = { records.add(it) })
        val base = 1_700_000_000_000L

        // Offer accepted, but in-trip map markers were missed (e.g. external navigation foreground).
        sm.onOfferDetected(createDummyEvaluation(5.30))
        assertEquals(UberDriverState.OFFER_RECEIVED, sm.currentState)

        // Explicit Uber completion screen still closes the trip with the bound offer.
        sm.onTripCompletedDetected(actualPay = 5.30, now = base + 600_000L)

        assertEquals(UberDriverState.TRIP_COMPLETED, sm.currentState)
        assertEquals(1, records.size)
        assertEquals(5.30, records[0].estimatedPay, 0.001)
        assertNull(sm.currentAcceptedOffer)
        assertNotNull(sm.lastCompletedTrip)
    }

    @Test
    fun testLongTripSingleTransientSearchingFrameDoesNotComplete() {
        val records = mutableListOf<CompletedTripRecord>()
        val sm = UberTripStateMachine(onTripCompleted = { records.add(it) })
        val base = 1_700_000_000_000L

        sm.onOfferDetected(createDummyEvaluation(6.10))
        sm.onInTripDetected(now = base)

        // After a long trip, one transient map frame must not close it.
        sm.onSearchingDetected(now = base + 300_000L)
        assertEquals(UberDriverState.IN_TRIP, sm.currentState)
        assertEquals(0, records.size)

        // Trip resumes, discarding the pending end observation.
        sm.onInTripDetected(now = base + 305_000L)
        sm.onSearchingDetected(now = base + 310_000L)
        assertEquals(UberDriverState.IN_TRIP, sm.currentState)

        // Sustained online map finally closes the trip.
        sm.onSearchingDetected(now = base + 321_000L)
        assertEquals(UberDriverState.SEARCHING, sm.currentState)
        assertEquals(1, records.size)
        assertEquals(6.10, records[0].estimatedPay, 0.001)
    }
}
