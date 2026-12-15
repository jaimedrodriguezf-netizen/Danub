package com.uberprofit.calculator.domain.analytics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RealisticParametersCalibratorTest {

    private val calibrator = RealisticParametersCalibrator()

    @Test
    fun `calibrate returns realistic thresholds based on offer percentiles`() {
        val offers = listOf(
            TripOfferSample(fare = 2.0, totalDistanceKm = 8.0, totalDurationMin = 20, pickupDistanceKm = 1.0), // $0.25/km
            TripOfferSample(fare = 3.0, totalDistanceKm = 10.0, totalDurationMin = 25, pickupDistanceKm = 1.5), // $0.30/km
            TripOfferSample(fare = 3.5, totalDistanceKm = 10.0, totalDurationMin = 25, pickupDistanceKm = 1.8), // $0.35/km
            TripOfferSample(fare = 5.0, totalDistanceKm = 10.0, totalDurationMin = 25, pickupDistanceKm = 1.2), // $0.50/km
            TripOfferSample(fare = 6.0, totalDistanceKm = 10.0, totalDurationMin = 25, pickupDistanceKm = 1.4)  // $0.60/km
        )

        val result = calibrator.calibrate(offers)
        // Realistic target should pick around P75 (around $0.50/km)
        assertTrue(result.recommendedTargetPricePerKm in 0.45..0.55)
        assertTrue(result.recommendedMaxPickupKm in 1.2..1.8)
        assertEquals(16.0, result.recommendedMinSpeedKmH, 0.01)
        assertEquals(0.35, result.marketMedianRatePerKm, 0.001)
        assertTrue(result.projectedEstimatedHourlyRate > result.currentEstimatedHourlyRate)
        assertTrue(result.rationale.isNotBlank())
        assertTrue(result.rationale.contains("califican"))
        assertTrue(result.acceptanceRatePotentialPercent in 0..100)
    }

    @Test
    fun `ignores corrupt outliers and uses nearest-rank percentiles`() {
        val offers = listOf(
            TripOfferSample(fare = 2.0, totalDistanceKm = 8.0, totalDurationMin = 20, pickupDistanceKm = 1.0),
            TripOfferSample(fare = 3.0, totalDistanceKm = 10.0, totalDurationMin = 25, pickupDistanceKm = 1.5),
            TripOfferSample(fare = 3.5, totalDistanceKm = 10.0, totalDurationMin = 25, pickupDistanceKm = 1.8),
            TripOfferSample(fare = 5.0, totalDistanceKm = 10.0, totalDurationMin = 25, pickupDistanceKm = 1.2),
            TripOfferSample(fare = 6.0, totalDistanceKm = 10.0, totalDurationMin = 25, pickupDistanceKm = 1.4),
            TripOfferSample(fare = 5000.0, totalDistanceKm = 1.0, totalDurationMin = 1, pickupDistanceKm = 0.0),
            TripOfferSample(fare = 900.0, totalDistanceKm = 900.0, totalDurationMin = 900, pickupDistanceKm = 900.0)
        )

        val result = calibrator.calibrate(offers)
        assertEquals(0.35, result.marketMedianRatePerKm, 0.001)
        assertEquals(0.50, result.recommendedTargetPricePerKm, 0.001)
    }

    @Test
    fun `empty valid offer input keeps projected rate honest`() {
        val result = calibrator.calibrate(emptyList())
        assertEquals(result.currentEstimatedHourlyRate, result.projectedEstimatedHourlyRate, 0.001)
        assertEquals(0, result.acceptanceRatePotentialPercent)
    }
}
