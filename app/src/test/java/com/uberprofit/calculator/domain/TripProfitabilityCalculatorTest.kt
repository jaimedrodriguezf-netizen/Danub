package com.uberprofit.calculator.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TripProfitabilityCalculatorTest {

    private val calculator = TripProfitabilityCalculator()
    private val config = CostConfiguration(
        fuelPricePerLiter = 1.20,
        kmPerLiter = 10.0, // 0.12 $/km
        maintenanceCostPerKm = 0.05,
        depreciationCostPerKm = 0.03 // Total operating cost = 0.20 $/km
    )

    @Test
    fun testEvaluateOfferTextEndToEnd() {
        // $15.00, 20 min, 10.0 km
        // Cost = 10 * 0.20 = $2.00
        // Net profit = 15 - 2 = $13.00
        // Net $/km = 1.30 $/km
        // Net $/hr = (13 / 20) * 60 = $39.00/hr
        val rawText = "$15.00 - 20 min (10.0 km)"
        val evaluation = calculator.evaluateOfferText(rawText, config)

        assertEquals(15.0, evaluation.offer.pay, 0.001)
        assertEquals(20, evaluation.offer.estimatedDurationMinutes)
        assertEquals(10.0, evaluation.offer.distanceKm, 0.001)
        assertEquals(13.00, evaluation.metrics.netProfit, 0.001)
        assertEquals(39.0, evaluation.metrics.effectiveHourlyRate, 0.001)
        assertEquals(1.30, evaluation.metrics.netRatePerKm, 0.001)
        assertEquals(Category.GREAT, evaluation.category)
        assertTrue(evaluation.isProfitable)
    }
}
