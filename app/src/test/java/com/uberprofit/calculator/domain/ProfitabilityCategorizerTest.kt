package com.uberprofit.calculator.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class ProfitabilityCategorizerTest {

    private val categorizer = ProfitabilityCategorizer()
    private val config = CostConfiguration(
        minAcceptableRatePerKm = 0.40,
        greenRatePerKm = 0.80,
        orangeRatePerKm = 0.55,
        targetHourlyRate = 15.0
    )

    private fun createMetrics(netProfit: Double, netRatePerKm: Double, hourlyRate: Double, distance: Double = 10.0, duration: Int = 20): CalculationMetrics {
        return CalculationMetrics(
            pay = netProfit + 2.0,
            totalDistanceKm = distance,
            totalDurationMinutes = duration,
            operatingCost = 2.0,
            netProfit = netProfit,
            profitMarginPercentage = 80.0,
            grossRatePerKm = (netProfit + 2.0) / distance,
            netRatePerKm = netRatePerKm,
            effectiveHourlyRate = hourlyRate
        )
    }

    @Test
    fun testCategorizeGreat() {
        // Net $/km = 1.00 (>= 0.80) and $/hr = 20.0 (>= 15.0)
        val metrics = createMetrics(netProfit = 10.0, netRatePerKm = 1.00, hourlyRate = 20.0)
        val category = categorizer.categorize(metrics, config)
        assertEquals(Category.GREAT, category)
    }

    @Test
    fun testCategorizeGood() {
        // Net $/km = 0.60 (>= 0.55) and $/hr = 13.0 (>= 12.0)
        val metrics = createMetrics(netProfit = 6.0, netRatePerKm = 0.60, hourlyRate = 13.0)
        val category = categorizer.categorize(metrics, config)
        assertEquals(Category.GOOD, category)
    }

    @Test
    fun testCategorizeAcceptable() {
        // Net $/km = 0.45 (>= 0.40) and positive net profit
        val metrics = createMetrics(netProfit = 4.5, netRatePerKm = 0.45, hourlyRate = 10.0)
        val category = categorizer.categorize(metrics, config)
        assertEquals(Category.ACCEPTABLE, category)
    }

    @Test
    fun testCategorizePoorWhenLossMaking() {
        // Negative profit
        val metrics = createMetrics(netProfit = -1.5, netRatePerKm = -0.15, hourlyRate = -3.0)
        val category = categorizer.categorize(metrics, config)
        assertEquals(Category.POOR, category)
    }

    @Test
    fun testCategorizePoorWhenBelowMinAcceptablePerKm() {
        // Net $/km = 0.20 (< 0.40)
        val metrics = createMetrics(netProfit = 2.0, netRatePerKm = 0.20, hourlyRate = 8.0)
        val category = categorizer.categorize(metrics, config)
        assertEquals(Category.POOR, category)
    }

    @Test
    fun testCategorizePoorWhenHourlyRateTooLowDespiteAcceptablePerKm() {
        // Net $/km = 0.45 (>= 0.40) but hourly rate = 5.0 (< 15.0 * 0.5 = 7.5)
        val metrics = createMetrics(netProfit = 2.0, netRatePerKm = 0.45, hourlyRate = 5.0)
        val category = categorizer.categorize(metrics, config)
        assertEquals(Category.POOR, category)
    }

    @Test
    fun testCategorizeUnknownWhenZeroDistanceAndDuration() {
        val metrics = createMetrics(netProfit = 0.0, netRatePerKm = 0.0, hourlyRate = 0.0, distance = 0.0, duration = 0)
        val category = categorizer.categorize(metrics, config)
        assertEquals(Category.UNKNOWN, category)
    }
}
