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

    private fun createMetrics(
        netProfit: Double,
        netRatePerKm: Double,
        hourlyRate: Double,
        distance: Double = 10.0,
        duration: Int = 20,
        isLongPickup: Boolean = false,
        pickupRatio: Double = 0.0,
        pickupDurationMinutes: Int = 0
    ): CalculationMetrics {
        return CalculationMetrics(
            pay = netProfit + 2.0,
            totalDistanceKm = distance,
            totalDurationMinutes = duration,
            operatingCost = 2.0,
            netProfit = netProfit,
            profitMarginPercentage = 80.0,
            grossRatePerKm = (netProfit + 2.0) / distance,
            netRatePerKm = netRatePerKm,
            effectiveHourlyRate = hourlyRate,
            isLongPickup = isLongPickup,
            pickupRatio = pickupRatio,
            pickupDurationMinutes = pickupDurationMinutes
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

    @Test
    fun testCategorizeGreatDowngradedToGoodOnModerateDeadhead() {
        // Base is GREAT (netPerKm=1.00, hourly=20.0), moderate deadhead (ratio=35%, 8 min)
        val metrics = createMetrics(
            netProfit = 10.0,
            netRatePerKm = 1.00,
            hourlyRate = 20.0,
            isLongPickup = true,
            pickupRatio = 0.35,
            pickupDurationMinutes = 8
        )
        val category = categorizer.categorize(metrics, config)
        assertEquals(Category.GOOD, category)
    }

    @Test
    fun testCategorizeGreatDowngradedToAcceptableOnSevereDeadhead() {
        // Base is GREAT, but severe deadhead (ratio=45% >= 40% or duration=13m >= 12m)
        val metrics = createMetrics(
            netProfit = 10.0,
            netRatePerKm = 1.00,
            hourlyRate = 20.0,
            isLongPickup = true,
            pickupRatio = 0.45,
            pickupDurationMinutes = 13
        )
        val category = categorizer.categorize(metrics, config)
        assertEquals(Category.ACCEPTABLE, category)
    }

    @Test
    fun testCategorizeGoodDowngradedToAcceptableOnModerateDeadhead() {
        // Base is GOOD (netPerKm=0.60, hourly=13.0), moderate deadhead
        val metrics = createMetrics(
            netProfit = 6.0,
            netRatePerKm = 0.60,
            hourlyRate = 13.0,
            isLongPickup = true,
            pickupRatio = 0.32,
            pickupDurationMinutes = 7
        )
        val category = categorizer.categorize(metrics, config)
        assertEquals(Category.ACCEPTABLE, category)
    }

    @Test
    fun testCategorizeGoodDowngradedToPoorOnSevereDeadhead() {
        // Base is GOOD, but severe deadhead (ratio=42%)
        val metrics = createMetrics(
            netProfit = 6.0,
            netRatePerKm = 0.60,
            hourlyRate = 13.0,
            isLongPickup = true,
            pickupRatio = 0.42,
            pickupDurationMinutes = 10
        )
        val category = categorizer.categorize(metrics, config)
        assertEquals(Category.POOR, category)
    }

    @Test
    fun testCategorizeAcceptableDowngradedToPoorOnSevereDeadhead() {
        // Base is ACCEPTABLE (netPerKm=0.45, hourly=10.0), severe deadhead (pickup duration 14m >= 12m)
        val metrics = createMetrics(
            netProfit = 4.5,
            netRatePerKm = 0.45,
            hourlyRate = 10.0,
            isLongPickup = true,
            pickupRatio = 0.30,
            pickupDurationMinutes = 14
        )
        val category = categorizer.categorize(metrics, config)
        assertEquals(Category.POOR, category)
    }

    @Test
    fun testCategorizeDowngradedToAcceptableWhenNoReturnZone() {
        // High paying trip: base category is GREAT ($1.00/km net, $20.0/hr)
        val metrics = createMetrics(netProfit = 10.0, netRatePerKm = 1.00, hourlyRate = 20.0)

        val safeNoReturn = SafetyEvaluation(
            isSafe = true,
            flags = emptyList(),
            matchedNoReturnZone = "aeropuerto"
        )

        val category = categorizer.categorize(metrics, config, safeNoReturn)
        assertEquals(Category.ACCEPTABLE, category)
    }

    @Test
    fun testCategorizeGoodDowngradedToAcceptableWhenNoReturnZone() {
        // Base category is GOOD ($0.60/km net, $13.0/hr)
        val metrics = createMetrics(netProfit = 6.0, netRatePerKm = 0.60, hourlyRate = 13.0)

        val safeNoReturn = SafetyEvaluation(
            isSafe = true,
            flags = emptyList(),
            matchedNoReturnZone = "puembo"
        )

        val category = categorizer.categorize(metrics, config, safeNoReturn)
        assertEquals(Category.ACCEPTABLE, category)
    }

    @Test
    fun testCategorizeDowngradedToAcceptableWhenOutsideExclusiveZone() {
        // High paying trip: base category is GREAT ($1.00/km net, $20.0/hr)
        val metrics = createMetrics(netProfit = 10.0, netRatePerKm = 1.00, hourlyRate = 20.0)

        val outsideExclusive = SafetyEvaluation(
            isSafe = false,
            flags = listOf(SafetyFlag.OUTSIDE_EXCLUSIVE_ZONE),
            isExclusiveZoneActive = true,
            isOutsideExclusiveZone = true
        )

        val category = categorizer.categorize(metrics, config, outsideExclusive)
        assertEquals(Category.POOR, category)
    }

    @Test
    fun testCategorizeGoodDowngradedToAcceptableWhenOutsideExclusiveZone() {
        // Base category is GOOD ($0.60/km net, $13.0/hr)
        val metrics = createMetrics(netProfit = 6.0, netRatePerKm = 0.60, hourlyRate = 13.0)

        val outsideExclusive = SafetyEvaluation(
            isSafe = false,
            flags = listOf(SafetyFlag.OUTSIDE_EXCLUSIVE_ZONE),
            isExclusiveZoneActive = true,
            isOutsideExclusiveZone = true
        )

        val category = categorizer.categorize(metrics, config, outsideExclusive)
        assertEquals(Category.POOR, category)
    }

    @Test
    fun testCategorizePreservedWhenInsideExclusiveZone() {
        // High paying trip: base category is GREAT ($1.00/km net, $20.0/hr)
        val metrics = createMetrics(netProfit = 10.0, netRatePerKm = 1.00, hourlyRate = 20.0)

        val insideExclusive = SafetyEvaluation(
            isSafe = true,
            flags = emptyList(),
            isExclusiveZoneActive = true,
            isOutsideExclusiveZone = false,
            matchedExclusiveZone = "ponceano alto"
        )

        val category = categorizer.categorize(metrics, config, insideExclusive)
        assertEquals(Category.GREAT, category)
    }

    @Test
    fun testSafetyCircuitBreaker_vetoesHighPayingHazardousTripsToPoor() {
        // Massive payout trip ($50/hr, $2.00/km) but in cash / danger zone
        val richMetrics = createMetrics(netProfit = 25.0, netRatePerKm = 2.00, hourlyRate = 50.0)

        val unsafeDangerZone = SafetyEvaluation(
            isSafe = false,
            flags = listOf(SafetyFlag.DANGER_ZONE),
            matchedDangerZone = "san roque"
        )

        val category = categorizer.categorize(richMetrics, config, unsafeDangerZone)
        assertEquals("Un viaje peligroso debe ser vetado a POOR sin importar la ganancia", Category.POOR, category)
    }
}

