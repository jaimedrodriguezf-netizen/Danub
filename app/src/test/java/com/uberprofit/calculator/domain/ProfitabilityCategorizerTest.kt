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

    @Test
    fun testStrictDeadheadValleyVetoWhenNoSurge() {
        // 20 km to Valle de los Chillos paying $0.42/km (< $0.45 threshold)
        val valleyTrip = createMetrics(
            netProfit = 8.4,
            netRatePerKm = 0.42,
            hourlyRate = 12.0,
            distance = 20.0,
            duration = 42
        )

        val noReturn = SafetyEvaluation(
            isSafe = true,
            flags = emptyList(),
            matchedNoReturnZone = "valle de los chillos"
        )

        val category = categorizer.categorize(valleyTrip, config, noReturn)
        assertEquals("Viaje largo a valle sin dinámica debe ser vetado a POOR", Category.POOR, category)
    }

    @Test
    fun testTrafficCongestionPenaltyDegradesCategory() {
        // 2.6 km in 18 minutes -> speed = 8.6 km/h (< 16 km/h)
        val jammedTrip = CalculationMetrics(
            pay = 2.0,
            totalDistanceKm = 2.6,
            totalDurationMinutes = 18,
            operatingCost = 0.35,
            netProfit = 1.65,
            profitMarginPercentage = 82.5,
            grossRatePerKm = 0.77,
            netRatePerKm = 0.45,
            effectiveHourlyRate = 5.5,
            estimatedSpeedKmH = 8.67,
            isSevereTraffic = true
        )

        val category = categorizer.categorize(jammedTrip, config)
        assertEquals("Trancón severo (<16 km/h) sin compensación premium debe degradar a POOR", Category.POOR, category)
    }

    @Test
    fun testShortGoldTripPromotesGoodToGreat() {
        // 2.7 km, 10 min, net rate $0.63/km, pickup 3 min
        val goldTrip = CalculationMetrics(
            pay = 2.40,
            totalDistanceKm = 2.7,
            totalDurationMinutes = 10,
            operatingCost = 0.38,
            netProfit = 2.02,
            profitMarginPercentage = 84.0,
            grossRatePerKm = 0.88,
            netRatePerKm = 0.63,
            effectiveHourlyRate = 12.1,
            pickupDurationMinutes = 3,
            isShortGoldTrip = true
        )

        val category = categorizer.categorize(goldTrip, config)
        assertEquals("Carrera corta oro debe ser promovida a GREAT", Category.GREAT, category)
    }

    @Test
    fun testVelocidadMode_rejectsBottleneckTrafficTrapWithoutSurge() {
        val velocidadConfig = config.copy(
            activeOperationMode = OperationMode.VELOCIDAD,
            targetHourlyRate = 12.0
        )

        // Trip to Cumbayá / Valley in peak traffic: 12 km in 45 min ($16 km/h speed), net rate $0.48/km, hourly $7.50/h
        val cumbayaPeakTrip = CalculationMetrics(
            pay = 6.00,
            totalDistanceKm = 12.0,
            totalDurationMinutes = 45,
            operatingCost = 1.80,
            netProfit = 4.20,
            profitMarginPercentage = 70.0,
            grossRatePerKm = 0.50,
            netRatePerKm = 0.48,
            effectiveHourlyRate = 5.60,
            estimatedSpeedKmH = 16.0,
            isSevereTraffic = false
        )

        val noReturn = SafetyEvaluation(
            isSafe = true,
            flags = emptyList(),
            matchedNoReturnZone = "cumbayá"
        )

        val category = categorizer.categorize(cumbayaPeakTrip, velocidadConfig, noReturn)
        assertEquals("En Modo Velocidad, viaje a valle/cuello de botella sin tarifa premium debe vetarse a POOR", Category.POOR, category)
    }

    @Test
    fun testVelocidadMode_promotesShortHighHourlyRotationToGreat() {
        val velocidadConfig = config.copy(
            activeOperationMode = OperationMode.VELOCIDAD,
            targetHourlyRate = 10.0
        )

        // Short rotation trip in La Carolina: 2.2 km, 9 min, net profit $2.10 -> $14.00/hour
        val microVuelta = CalculationMetrics(
            pay = 2.45,
            totalDistanceKm = 2.2,
            totalDurationMinutes = 9,
            operatingCost = 0.35,
            netProfit = 2.10,
            profitMarginPercentage = 85.0,
            grossRatePerKm = 1.11,
            netRatePerKm = 0.65,
            effectiveHourlyRate = 14.00,
            pickupDurationMinutes = 2,
            isShortGoldTrip = true
        )

        val category = categorizer.categorize(microVuelta, velocidadConfig)
        assertEquals("En Modo Velocidad, micro-vuelta de alta rotación (>= $12/h) debe ser GREAT", Category.GREAT, category)
    }

    @Test
    fun testVelocidadMode_vetoesTripExceedingMaxTotalDuration() {
        val velocidadConfig = config.copy(
            activeOperationMode = OperationMode.VELOCIDAD,
            maxTripDurationMinutes = 25
        )

        // Trip taking 38 minutes (exceeds 25 min limit)
        val longTrip = CalculationMetrics(
            pay = 9.00,
            totalDistanceKm = 15.0,
            totalDurationMinutes = 38,
            operatingCost = 2.25,
            netProfit = 6.75,
            profitMarginPercentage = 75.0,
            grossRatePerKm = 0.60,
            netRatePerKm = 0.60,
            effectiveHourlyRate = 10.65
        )

        val category = categorizer.categorize(longTrip, velocidadConfig)
        assertEquals("En Modo Velocidad, viaje que excede tiempo máximo debe vetarse a POOR", Category.POOR, category)
    }
}

