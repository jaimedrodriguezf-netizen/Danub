package com.uberprofit.calculator.domain.analytics

import java.util.Locale
import kotlin.math.ceil

data class CalibratedRecommendation(
    val recommendedTargetPricePerKm: Double,
    val recommendedMaxPickupKm: Double,
    val recommendedMinSpeedKmH: Double,
    val marketMedianRatePerKm: Double,
    val currentEstimatedHourlyRate: Double,
    val projectedEstimatedHourlyRate: Double,
    val acceptanceRatePotentialPercent: Int,
    val rationale: String
)

class RealisticParametersCalibrator {

    fun calibrate(offers: List<TripOfferSample>): CalibratedRecommendation {
        // Ignore corrupt/outlier readings before taking percentiles.
        val validOffers = offers.filter {
            it.fare in 1.20..35.0 &&
                it.totalDistanceKm in 0.5..45.0 &&
                it.totalDurationMin in 3..90 &&
                it.pickupDistanceKm in 0.0..15.0
        }
        if (validOffers.isEmpty()) {
            return CalibratedRecommendation(
                recommendedTargetPricePerKm = 0.50,
                recommendedMaxPickupKm = 1.5,
                recommendedMinSpeedKmH = 16.0,
                marketMedianRatePerKm = 0.50,
                currentEstimatedHourlyRate = 7.50,
                projectedEstimatedHourlyRate = 7.50,
                acceptanceRatePotentialPercent = 0,
                rationale = "Sin suficientes ofertas válidas para calibrar. Se recomiendan los valores estándar de Quito ($0.50/km, 1.5 km rec, 16 km/h)."
            )
        }

        // 1. Calculate rate per km percentiles (nearest-rank).
        val rates = validOffers.map { it.fare / it.totalDistanceKm }.sorted()
        val medianRate = percentile(rates, 0.50)
        val p75Rate = percentile(rates, 0.75)

        // Realistic target: between P70 and P80 (e.g. $0.45 - $0.55/km). Clamped between $0.40 and $0.65 so driver never starves.
        val recommendedPrice = (Math.round(p75Rate * 20.0) / 20.0).coerceIn(0.40, 0.65)

        // 2. Calculate pickup distance percentiles
        val pickups = validOffers.map { it.pickupDistanceKm }.filter { it > 0.0 }.sorted()
        val recommendedPickup = if (pickups.isNotEmpty()) {
            val medianPickup = percentile(pickups, 0.50)
            (Math.round(medianPickup * 10.0) / 10.0).coerceIn(1.2, 2.0)
        } else {
            1.5
        }

        // 3. Realistic speed threshold
        val recommendedSpeed = 16.0

        // 4. Projected hourly rate
        val allHourly = validOffers.mapNotNull {
            if (it.totalDurationMin > 0) (it.fare / it.totalDurationMin) * 60.0 else null
        }
        val currentAvgHourly = if (allHourly.isNotEmpty()) allHourly.average() else 7.50

        // Filtered subset that meets the realistic recommended parameters
        val cherryPicked = validOffers.filter {
            (it.fare / it.totalDistanceKm) >= recommendedPrice &&
                (it.pickupDistanceKm <= 0.0 || it.pickupDistanceKm <= recommendedPickup)
        }
        val cherryPickedHourly = cherryPicked.mapNotNull {
            if (it.totalDurationMin > 0) (it.fare / it.totalDurationMin) * 60.0 else null
        }
        val projectedHourly = if (cherryPickedHourly.isNotEmpty()) cherryPickedHourly.average() else currentAvgHourly
        val potentialPercent = ((cherryPicked.size.toDouble() / validOffers.size) * 100.0).toInt().coerceIn(0, 100)
        val rejectedPercent = (100 - potentialPercent).coerceAtLeast(0)

        val rationale = "Basado en ${validOffers.size} ofertas válidas en Quito: la mediana del mercado paga $%.2f/km. El percentil 75 paga desde $%.2f/km con recogida mediana de %.1f km. Al calibrar en $%.2f/km con recogida <= %.1f km, califican ${potentialPercent}%% de las ofertas y filtrás ${rejectedPercent}%%.".format(
            Locale.US,
            medianRate,
            p75Rate,
            recommendedPickup,
            recommendedPrice,
            recommendedPickup
        )

        return CalibratedRecommendation(
            recommendedTargetPricePerKm = recommendedPrice,
            recommendedMaxPickupKm = recommendedPickup,
            recommendedMinSpeedKmH = recommendedSpeed,
            marketMedianRatePerKm = medianRate,
            currentEstimatedHourlyRate = currentAvgHourly,
            projectedEstimatedHourlyRate = projectedHourly,
            acceptanceRatePotentialPercent = potentialPercent,
            rationale = rationale
        )
    }

    private fun percentile(sorted: List<Double>, fraction: Double): Double {
        val index = (ceil(sorted.size * fraction).toInt().coerceIn(1, sorted.size)) - 1
        return sorted[index]
    }
}
