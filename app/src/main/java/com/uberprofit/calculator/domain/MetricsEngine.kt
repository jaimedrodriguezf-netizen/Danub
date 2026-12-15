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

        // Long pickup deadhead evaluation using driver configured thresholds (or Quito defaults):
        val maxMinutes = if (isNight) costConfig.maxPickupMinutesNight else costConfig.maxPickupMinutesDay
        val cheapMinutes = kotlin.math.round(maxMinutes * 0.7).toInt().coerceAtLeast(4)
        val cheapDist = if (isNight) costConfig.maxPickupDistanceKm * 1.12 else costConfig.maxPickupDistanceKm * 0.72
        val maxPickupDist = if (isNight) costConfig.maxPickupDistanceKm * 1.3 else costConfig.maxPickupDistanceKm
        val maxRatio = if (isNight) 0.45 else 0.35
        val minTripDistanceForRatio = if (isNight) 4.0 else 3.5

        val isLongPickup = if (pickupDist > 0.0 || pickupMin > 0) {
            (offer.pay < 4.50 && (pickupDist >= cheapDist || pickupMin >= cheapMinutes)) ||
            pickupMin >= maxMinutes ||
            pickupDist >= maxPickupDist ||
            (totalDistance >= minTripDistanceForRatio && pickupRatio >= maxRatio)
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

        val estimatedSpeed = if (totalMinutes > 0) (totalDistance / (totalMinutes / 60.0)) else 0.0
        val severeTrafficCeiling = (costConfig.rendimientoMinSpeedKmH - 0.01).coerceAtLeast(0.11)
        val isSevereTraffic = estimatedSpeed in 0.1..severeTrafficCeiling
        val isShortGoldTrip = totalDistance in 0.1..3.5 && pickupMin <= 4 && netRatePerKm >= 0.50 && netProfit > 0.0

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
            isNightTrip = isNight,
            estimatedSpeedKmH = estimatedSpeed,
            isSevereTraffic = isSevereTraffic,
            isShortGoldTrip = isShortGoldTrip
        )
    }
}
