package com.uberprofit.calculator.domain

class MetricsEngine {

    fun computeMetrics(
        offer: OfferData,
        costConfig: CostConfiguration = CostConfiguration(),
        currentHour: Int = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    ): CalculationMetrics {
        val totalDistance = offer.totalDistanceKm
        val totalMinutes = offer.totalDurationMinutes
        val pickupDist = offer.pickupDistanceKm
        val pickupMin = offer.pickupDurationMinutes
        val pickupRatio = if (totalDistance > 0.0) pickupDist / totalDistance else 0.0

        val isNight = currentHour >= 20 || currentHour < 6

        // Long pickup deadhead evaluation (distance and time thresholds):
        // Day rule (06:00 - 20:00):
        // - Cheap trip (< $4.50) with pickup >= 1.8 km or >= 7 min
        // - General trip with pickup >= 10 min (high passenger cancellation risk in Quito)
        // - Deadhead ratio >= 35% on trips >= 3.5 km
        // Night rule (20:00 - 06:00):
        // - Cheap trip (< $4.50) with pickup >= 2.8 km or >= 10 min
        // - General trip with pickup >= 14 min
        // - Deadhead ratio >= 45% on trips >= 4.0 km
        val isLongPickup = if (pickupDist > 0.0 || pickupMin > 0) {
            if (isNight) {
                (offer.pay < 4.50 && (pickupDist >= 2.8 || pickupMin >= 10)) ||
                pickupMin >= 14 ||
                (totalDistance >= 4.0 && pickupRatio >= 0.45)
            } else {
                (offer.pay < 4.50 && (pickupDist >= 1.8 || pickupMin >= 7)) ||
                pickupMin >= 10 ||
                (totalDistance >= 3.5 && pickupRatio >= 0.35)
            }
        } else {
            false
        }

        val pickupWarning = if (isLongPickup) {
            val pct = kotlin.math.round((pickupRatio * 100)).toInt()
            val kmStr = String.format(java.util.Locale.US, "%.1f", pickupDist)
            val minText = if (pickupMin > 0) "${pickupMin}m" else ""
            val distText = if (pickupDist > 0.0) "${kmStr}k" else ""
            val details = listOf(minText, distText, if (pct > 0) "$pct%" else "").filter { it.isNotBlank() }.joinToString(" · ")
            if (isNight) "🌙 RECOGIDA NOCTURNA ($details)" else "⚠️ RECOGIDA LARGA ($details)"
        } else {
            null
        }

        val operatingCost = totalDistance * costConfig.totalOperatingCostPerKm
        val netProfit = offer.pay - operatingCost

        val marginPercentage = if (offer.pay > 0.0) {
            (netProfit / offer.pay) * 100.0
        } else {
            0.0
        }

        val grossRatePerKm = if (totalDistance > 0.0) {
            offer.pay / totalDistance
        } else {
            0.0
        }

        val netRatePerKm = if (totalDistance > 0.0) {
            netProfit / totalDistance
        } else {
            0.0
        }

        val hourlyRate = if (totalMinutes > 0) {
            (netProfit / totalMinutes) * 60.0
        } else {
            0.0
        }

        return CalculationMetrics(
            pay = offer.pay,
            totalDistanceKm = totalDistance,
            totalDurationMinutes = totalMinutes,
            operatingCost = operatingCost,
            netProfit = netProfit,
            profitMarginPercentage = marginPercentage,
            grossRatePerKm = grossRatePerKm,
            netRatePerKm = netRatePerKm,
            effectiveHourlyRate = hourlyRate,
            distanceKm = totalDistance,
            durationMinutes = totalMinutes,
            ratePerKm = netRatePerKm,
            pickupDistanceKm = pickupDist,
            pickupDurationMinutes = pickupMin,
            pickupRatio = pickupRatio,
            isLongPickup = isLongPickup,
            pickupWarning = pickupWarning,
            isNightTrip = isNight
        )
    }
}
