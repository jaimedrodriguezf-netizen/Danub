package com.uberprofit.calculator.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MetricsEngineTest {

    private val engine = MetricsEngine()
    private val costConfig = CostConfiguration(
        fuelPricePerLiter = 1.20,
        kmPerLiter = 10.0, // 0.12 $/km fuel
        maintenanceCostPerKm = 0.05,
        depreciationCostPerKm = 0.03 // Total operating cost = 0.20 $/km
    )

    @Test
    fun testComputeMetricsStandardProfitableOffer() {
        // 10 km total, 30 min, $20 pay
        // Operating cost = 10 * 0.20 = $2.00
        // Net profit = 20 - 2 = $18.00
        // Margin = (18 / 20) * 100 = 90%
        // Net $/km = 18 / 10 = $1.80/km
        // Net $/hr = (18 / 30) * 60 = $36.00/hr
        val offer = OfferData(pay = 20.0, estimatedDurationMinutes = 30, distanceKm = 10.0)
        val metrics = engine.computeMetrics(offer, costConfig)

        assertEquals(20.0, metrics.pay, 0.001)
        assertEquals(10.0, metrics.totalDistanceKm, 0.001)
        assertEquals(30, metrics.totalDurationMinutes)
        assertEquals(2.00, metrics.operatingCost, 0.001)
        assertEquals(18.00, metrics.netProfit, 0.001)
        assertEquals(90.0, metrics.profitMarginPercentage, 0.001)
        assertEquals(2.00, metrics.grossRatePerKm, 0.001)
        assertEquals(1.80, metrics.netRatePerKm, 0.001)
        assertEquals(36.00, metrics.effectiveHourlyRate, 0.001)
    }

    @Test
    fun testComputeMetricsSeparatePickupAndTrip() {
        // Pickup: 3 km (10 min), Trip: 7 km (20 min) -> Total 10 km, 30 min
        val offer = OfferData(
            pay = 15.0,
            pickupDistanceKm = 3.0,
            pickupDurationMinutes = 10,
            tripDistanceKm = 7.0,
            tripDurationMinutes = 20
        )
        val metrics = engine.computeMetrics(offer, costConfig)

        assertEquals(10.0, metrics.totalDistanceKm, 0.001)
        assertEquals(30, metrics.totalDurationMinutes)
        assertEquals(2.00, metrics.operatingCost, 0.001)
        assertEquals(13.00, metrics.netProfit, 0.001)
        assertEquals(1.30, metrics.netRatePerKm, 0.001)
        assertEquals(26.00, metrics.effectiveHourlyRate, 0.001)
    }

    @Test
    fun testComputeMetricsLossMakingOffer() {
        // Long distance (50 km, 60 min), low pay ($8.00)
        // Operating cost = 50 * 0.20 = $10.00
        // Net profit = 8.00 - 10.00 = -$2.00
        val offer = OfferData(pay = 8.0, estimatedDurationMinutes = 60, distanceKm = 50.0)
        val metrics = engine.computeMetrics(offer, costConfig)

        assertEquals(-2.00, metrics.netProfit, 0.001)
        assertTrue(metrics.netProfit < 0)
        assertEquals(-0.04, metrics.netRatePerKm, 0.001)
        assertEquals(-2.00, metrics.effectiveHourlyRate, 0.001)
    }

    @Test
    fun testComputeMetricsZeroDistanceAndDurationSafe() {
        val offer = OfferData(pay = 0.0, estimatedDurationMinutes = 0, distanceKm = 0.0)
        val metrics = engine.computeMetrics(offer, costConfig)

        assertEquals(0.0, metrics.netProfit, 0.001)
        assertEquals(0.0, metrics.netRatePerKm, 0.001)
        assertEquals(0.0, metrics.effectiveHourlyRate, 0.001)
        assertEquals(0.0, metrics.profitMarginPercentage, 0.001)
    }

    @Test
    fun testComputeMetricsDaytimeLongPickupDetected() {
        // Pay $3.00, pickup 2.0 km, trip 4.0 km (total 6.0 km, ratio 33%) at 14:00 (day)
        val offer = OfferData(
            pay = 3.0,
            pickupDistanceKm = 2.0,
            pickupDurationMinutes = 6,
            tripDistanceKm = 4.0,
            tripDurationMinutes = 10
        )
        val metrics = engine.computeMetrics(offer, costConfig, currentHour = 14)

        assertTrue(metrics.isLongPickup)
        assertEquals(false, metrics.isNightTrip)
        org.junit.Assert.assertNotNull(metrics.pickupWarning)
        assertTrue(metrics.pickupWarning?.contains("⚠️ RECOGIDA LARGA") == true)
        assertTrue(metrics.pickupWarning?.contains("2.0k") == true)
        assertTrue(metrics.pickupWarning?.contains("6m") == true)
    }

    @Test
    fun testComputeMetricsDaytimeLongPickupTriggeredByDuration() {
        // High traffic Quito scenario: distance is only 1.2 km, but pickup is 10 minutes on a $6.00 trip
        val offer = OfferData(
            pay = 6.0,
            pickupDistanceKm = 1.2,
            pickupDurationMinutes = 10,
            tripDistanceKm = 5.0,
            tripDurationMinutes = 15
        )
        val metrics = engine.computeMetrics(offer, costConfig, currentHour = 11)

        assertTrue(metrics.isLongPickup)
        assertEquals(false, metrics.isNightTrip)
        org.junit.Assert.assertNotNull(metrics.pickupWarning)
        assertTrue(metrics.pickupWarning?.contains("10m") == true)
    }

    @Test
    fun testComputeMetricsCheapTripTriggeredByDuration() {
        // Cheap trip ($3.20) with 1.4 km pickup (< 1.8 km limit) but 7 min duration (>= 7 min limit)
        val offer = OfferData(
            pay = 3.2,
            pickupDistanceKm = 1.4,
            pickupDurationMinutes = 7,
            tripDistanceKm = 3.0,
            tripDurationMinutes = 8
        )
        val metrics = engine.computeMetrics(offer, costConfig, currentHour = 15)

        assertTrue(metrics.isLongPickup)
        org.junit.Assert.assertNotNull(metrics.pickupWarning)
        assertTrue(metrics.pickupWarning?.contains("7m") == true)
    }

    @Test
    fun testComputeMetricsNighttimePickupRelaxed() {
        // Pay $3.00, pickup 2.0 km, trip 4.0 km (total 6.0 km, ratio 33%) at 22:00 (night)
        // At night, cheap trips allow up to 2.8 km pickup, so 2.0 km is acceptable!
        val offer = OfferData(
            pay = 3.0,
            pickupDistanceKm = 2.0,
            pickupDurationMinutes = 5,
            tripDistanceKm = 4.0,
            tripDurationMinutes = 8
        )
        val metrics = engine.computeMetrics(offer, costConfig, currentHour = 22)

        org.junit.Assert.assertFalse(metrics.isLongPickup)
        assertEquals(true, metrics.isNightTrip)
        org.junit.Assert.assertNull(metrics.pickupWarning)
    }

    @Test
    fun testComputeMetricsNighttimeExcessivePickupAlerted() {
        // Pay $3.00, pickup 3.2 km, trip 3.0 km (total 6.2 km, ratio 51%) at 23:00 (night)
        val offer = OfferData(
            pay = 3.0,
            pickupDistanceKm = 3.2,
            pickupDurationMinutes = 8,
            tripDistanceKm = 3.0,
            tripDurationMinutes = 8
        )
        val metrics = engine.computeMetrics(offer, costConfig, currentHour = 23)

        assertTrue(metrics.isLongPickup)
        assertEquals(true, metrics.isNightTrip)
        org.junit.Assert.assertNotNull(metrics.pickupWarning)
        assertTrue(metrics.pickupWarning?.contains("🌙 RECOGIDA NOCTURNA") == true)
    }

    @Test
    fun testCustomTrafficSpeedThresholdChangesSevereTrafficFlag() {
        val offer = OfferData(pay = 10.0, estimatedDurationMinutes = 30, distanceKm = 10.0) // 20 km/h
        val normal = engine.computeMetrics(offer, costConfig)
        val strict = engine.computeMetrics(offer, costConfig.copy(rendimientoMinSpeedKmH = 22.0))

        org.junit.Assert.assertFalse(normal.isSevereTraffic)
        assertTrue(strict.isSevereTraffic)
    }

    @Test
    fun testComputeMetricsCustomPickupLimitsRespected() {
        // Driver customized strict limits: max 6 min pickup and max 1.5 km
        val strictConfig = costConfig.copy(
            maxPickupMinutesDay = 6,
            maxPickupDistanceKm = 1.5
        )
        val offer = OfferData(
            pay = 6.0,
            pickupDistanceKm = 1.6,
            pickupDurationMinutes = 5,
            tripDistanceKm = 5.0,
            tripDurationMinutes = 12
        )
        val metrics = engine.computeMetrics(offer, strictConfig, currentHour = 14)
        assertTrue("Should be long pickup due to custom 1.5 km limit", metrics.isLongPickup)

        // Driver customized relaxed limits: max 15 min pickup
        val relaxedConfig = costConfig.copy(
            maxPickupMinutesDay = 15,
            maxPickupDistanceKm = 4.0
        )
        val offer2 = OfferData(
            pay = 7.0,
            pickupDistanceKm = 2.0,
            pickupDurationMinutes = 11,
            tripDistanceKm = 8.0,
            tripDurationMinutes = 15
        )
        val metrics2 = engine.computeMetrics(offer2, relaxedConfig, currentHour = 14)
        org.junit.Assert.assertFalse("Should NOT be long pickup under relaxed 15 min limit", metrics2.isLongPickup)
    }
}
