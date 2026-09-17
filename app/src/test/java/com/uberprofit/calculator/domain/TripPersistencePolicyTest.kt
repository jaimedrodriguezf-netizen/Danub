package com.uberprofit.calculator.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TripPersistencePolicyTest {

    private lateinit var policy: TripPersistencePolicy

    @Before
    fun setUp() {
        policy = TripPersistencePolicy(deduplicationWindowMs = 30_000L)
    }

    private fun createMockEvaluation(
        category: Category,
        pay: Double = 10.0,
        distanceKm: Double = 5.0,
        durationMin: Int = 15
    ): TripEvaluation {
        val offer = OfferData(
            rawText = "Trip Offer",
            pay = pay,
            pickupDistanceKm = 1.0,
            pickupDurationMinutes = 3,
            tripDistanceKm = distanceKm - 1.0,
            tripDurationMinutes = durationMin - 3,
            distanceKm = distanceKm,
            estimatedDurationMinutes = durationMin
        )
        val metrics = CalculationMetrics(
            pay = pay,
            totalDistanceKm = distanceKm,
            totalDurationMinutes = durationMin,
            operatingCost = 2.0,
            netProfit = pay - 2.0,
            profitMarginPercentage = 80.0,
            grossRatePerKm = pay / distanceKm,
            netRatePerKm = (pay - 2.0) / distanceKm,
            effectiveHourlyRate = (pay - 2.0) / (durationMin / 60.0)
        )
        return TripEvaluation(
            offer = offer,
            metrics = metrics,
            category = category
        )
    }

    @Test
    fun shouldPersist_returnsTrue_forGreatGoodAcceptableAndPoor() {
        assertTrue("GREAT should be persisted", policy.shouldPersist(createMockEvaluation(Category.GREAT)))
        assertTrue("GOOD should be persisted", policy.shouldPersist(createMockEvaluation(Category.GOOD)))
        assertTrue("ACCEPTABLE should be persisted", policy.shouldPersist(createMockEvaluation(Category.ACCEPTABLE)))
        assertTrue("POOR should be persisted for productivity analysis", policy.shouldPersist(createMockEvaluation(Category.POOR)))
    }

    @Test
    fun shouldPersist_returnsFalse_forUnknown() {
        assertFalse("UNKNOWN noise should NOT be persisted", policy.shouldPersist(createMockEvaluation(Category.UNKNOWN)))
    }

    @Test
    fun tryAcceptForPersistence_acceptsPoorOfferForHistoricalAnalysis() {
        val poorEval = createMockEvaluation(Category.POOR)
        assertTrue("POOR offer should be accepted for tracking avoided bad trips", policy.tryAcceptForPersistence(poorEval, now = 1000L))
    }

    @Test
    fun tryAcceptForPersistence_rejectsUnknownImmediately() {
        val unknownEval = createMockEvaluation(Category.UNKNOWN)
        assertFalse(policy.tryAcceptForPersistence(unknownEval, now = 1000L))
    }

    @Test
    fun tryAcceptForPersistence_acceptsValidTripOnce_andRejectsDuplicateWithinWindow() {
        val goodEval = createMockEvaluation(Category.GOOD, pay = 15.0, distanceKm = 8.0, durationMin = 20)

        // First attempt: Accepted
        val firstResult = policy.tryAcceptForPersistence(goodEval, now = 1000L)
        assertTrue("First attempt should be accepted", firstResult)

        // Second attempt with exact same key 5 seconds later: Rejected as duplicate
        val duplicateResult = policy.tryAcceptForPersistence(goodEval, now = 6000L)
        assertFalse("Duplicate within 30s window should be rejected", duplicateResult)

        // Third attempt with exact same key 31 seconds later: Accepted (window expired)
        val afterWindowResult = policy.tryAcceptForPersistence(goodEval, now = 32000L)
        assertTrue("Attempt after window expiration should be accepted", afterWindowResult)
    }

    @Test
    fun tryAcceptForPersistence_acceptsDifferentTripsWithinWindow() {
        val tripA = createMockEvaluation(Category.GOOD, pay = 12.0, distanceKm = 6.0, durationMin = 15)
        val tripB = createMockEvaluation(Category.GREAT, pay = 18.0, distanceKm = 6.0, durationMin = 15)

        assertTrue(policy.tryAcceptForPersistence(tripA, now = 1000L))
        assertTrue("Different trip offer should be accepted even within 30s", policy.tryAcceptForPersistence(tripB, now = 2000L))
    }

    @Test
    fun generateTripKey_formatsConsistentKey() {
        val eval = createMockEvaluation(Category.GOOD, pay = 14.50, distanceKm = 10.2, durationMin = 25)
        assertEquals("14.5_10.2_25", policy.generateTripKey(eval))
    }
}
