package com.uberprofit.calculator.domain.analytics

import com.uberprofit.calculator.domain.CostConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripDecisionAuditorTest {

    private val auditor = TripDecisionAuditor()
    private val config = CostConfiguration()

    @Test
    fun `filters completed trips to the current local day`() {
        val zone = java.util.TimeZone.getTimeZone("UTC")
        fun ms(day: Int, hour: Int) = java.util.Calendar.getInstance(zone).apply {
            set(2026, 11, day, hour, 0, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis

        val trips = listOf(
            CompletedTripSample("old", 5.0, 5.0, 5.0, 15, 15, completedAtMillis = ms(14, 23)),
            CompletedTripSample("today-early", 5.0, 5.0, 5.0, 15, 15, completedAtMillis = ms(15, 1)),
            CompletedTripSample("today-late", 5.0, 5.0, 5.0, 15, 15, completedAtMillis = ms(15, 23)),
            CompletedTripSample("tomorrow", 5.0, 5.0, 5.0, 15, 15, completedAtMillis = ms(16, 0))
        )

        val filtered = auditor.filterForLocalDay(trips, nowMillis = ms(15, 15), timeZone = zone)
        assertEquals(listOf("today-early", "today-late"), filtered.map { it.id })
    }

    @Test
    fun `empty audit reports zero score instead of a fake hundred percent`() {
        val result = auditor.auditTrips(emptyList(), config)
        assertEquals(0, result.totalCompleted)
        assertEquals(0, result.efficiencyScorePercent)
        assertEquals(0.0, result.estimatedMoneyLostToTraps, 0.0001)
    }

    @Test
    fun `custom hourly target changes the lost-money baseline`() {
        val trip = listOf(
            CompletedTripSample(
                id = "t1",
                estimatedPay = 3.0,
                actualPay = 3.0,
                estimatedDistanceKm = 6.0,
                estimatedDurationMin = 30,
                actualDurationMin = 30
            )
        )
        val lowTarget = auditor.auditTrips(trip, config.copy(targetHourlyRate = 5.0))
        val highTarget = auditor.auditTrips(trip, config.copy(targetHourlyRate = 12.0))

        assertTrue(highTarget.estimatedMoneyLostToTraps > lowTarget.estimatedMoneyLostToTraps)
    }

    @Test
    fun `auditTrips correctly flags traps and calculates efficiency score`() {
        val completed = listOf(
            // Good trip: $6.00 for 4 km in 12 min ($30/h gross, high net)
            CompletedTripSample(id = "1", estimatedPay = 6.0, actualPay = 6.0, estimatedDistanceKm = 4.0, estimatedDurationMin = 12, actualDurationMin = 12),
            // Severe traffic trap: estimated 15 min, actual 35 min (+20 min delay) for $3.00
            CompletedTripSample(id = "2", estimatedPay = 3.0, actualPay = 3.0, estimatedDistanceKm = 6.0, estimatedDurationMin = 15, actualDurationMin = 35),
            // Low fare trap: $1.50 for 5.0 km
            CompletedTripSample(id = "3", estimatedPay = 1.5, actualPay = 1.5, estimatedDistanceKm = 5.0, estimatedDurationMin = 15, actualDurationMin = 15)
        )

        val result = auditor.auditTrips(completed, config)
        assertEquals(3, result.totalCompleted)
        assertEquals(1, result.goodDecisionsCount)
        assertEquals(2, result.badDecisionsCount)
        assertEquals(33, result.efficiencyScorePercent)
        assertTrue(result.estimatedMoneyLostToTraps > 0.0)

        val good = result.auditedTrips.first { it.id == "1" }
        assertTrue(good.isGoodDecision)

        val trap = result.auditedTrips.first { it.id == "2" }
        assertFalse(trap.isGoodDecision)
        assertTrue(trap.trafficDelayMin >= 10)
    }
}
