package com.uberprofit.calculator.domain.analytics

import java.util.Locale

data class CalibratedRecommendation(
    val recommendedTargetPricePerKm: Double,
    val recommendedMaxPickupKm: Double,
    val recommendedMinSpeedKmH: Double,
    val currentEstimatedHourlyRate: Double,
    val projectedEstimatedHourlyRate: Double,
    val acceptanceRatePotentialPercent: Int,
    val rationale: String
)

class RealisticParametersCalibrator {

    fun calibrate(offers: List<TripOfferSample>): CalibratedRecommendation {
        val validOffers = offers.filter { it.fare > 0 && it.totalDistanceKm > 0.5 }
        if (validOffers.isEmpty()) {
            return CalibratedRecommendation(
                recommendedTargetPricePerKm = 0.50,
                recommendedMaxPickupKm = 1.5,
                recommendedMinSpeedKmH = 16.0,
                currentEstimatedHourlyRate = 7.50,
                projectedEstimatedHourlyRate = 9.80,
                acceptanceRatePotentialPercent = 25,
                rationale = "Sin suficientes viajes para calibrar. Se recomiendan los valores estándar de Quito ($0.50/km, 1.5 km rec, 16 km/h)."
            )
        }

        // 1. Calculate rate per km percentiles
        val rates = validOffers.map { it.fare / it.totalDistanceKm }.sorted()
        val p75Index = (rates.size * 0.75).toInt().coerceIn(0, rates.size - 1)
        val p50Index = (rates.size * 0.50).toInt().coerceIn(0, rates.size - 1)

        val medianRate = rates[p50Index]
        val p75Rate = rates[p75Index]

        // Realistic target: between P70 and P80 (e.g. $0.45 - $0.55/km). Clamped between $0.40 and $0.70 so driver never starves
        val recommendedPrice = (Math.round(p75Rate * 20.0) / 20.0).coerceIn(0.40, 0.65)

        // 2. Calculate pickup distance percentiles
        val pickups = validOffers.map { it.pickupDistanceKm }.filter { it > 0.0 }.sorted()
        val recommendedPickup = if (pickups.isNotEmpty()) {
            val medianPickup = pickups[(pickups.size * 0.50).toInt().coerceIn(0, pickups.size - 1)]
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
        val projectedHourly = if (cherryPickedHourly.isNotEmpty()) cherryPickedHourly.average() else currentAvgHourly * 1.35
        val potentialPercent = if (validOffers.isNotEmpty()) ((cherryPicked.size.toDouble() / validOffers.size) * 100).toInt() else 25

        val rationale = "Basado en ${validOffers.size} ofertas reales en Quito: La mediana del mercado paga $%.2f/km. El 25%% de mejores viajes paga desde $%.2f/km con recogida promedio de %.1f km. Al calibrar en $%.2f/km, filtrás el 75%% de ofertas mal pagadas y maximizás tu tiempo sin quedarte sin carreras.".format(
            Locale.US,
            medianRate,
            p75Rate,
            recommendedPickup,
            recommendedPrice
        )

        return CalibratedRecommendation(
            recommendedTargetPricePerKm = recommendedPrice,
            recommendedMaxPickupKm = recommendedPickup,
            recommendedMinSpeedKmH = recommendedSpeed,
            currentEstimatedHourlyRate = currentAvgHourly,
            projectedEstimatedHourlyRate = projectedHourly,
            acceptanceRatePotentialPercent = potentialPercent.coerceAtLeast(15),
            rationale = rationale
        )
    }
}
