package com.uberprofit.calculator.domain

class ProfitabilityCategorizer {

    fun categorize(
        metrics: CalculationMetrics,
        config: CostConfiguration = CostConfiguration(),
        safety: SafetyEvaluation? = null
    ): Category {
        if (metrics.totalDistanceKm <= 0.0 && metrics.totalDurationMinutes <= 0) {
            return Category.UNKNOWN
        }

        // Master Safety Circuit Breaker: Hazardous trips always veto profitability
        if (safety?.isSafe == false || safety?.safetyLock?.isLocked == true) {
            return Category.POOR
        }

        val netPerKm = metrics.netRatePerKm
        val hourly = metrics.effectiveHourlyRate
        val netProfit = metrics.netProfit

        // Veto if pickup distance exceeds driver's configured limit (e.g. 1.5 km in Rendimiento/Velocidad)
        if (config.maxPickupDistanceKm in 0.1..50.0 && metrics.pickupDistanceKm > config.maxPickupDistanceKm) {
            return Category.POOR
        }

        // Veto if trip duration exceeds driver's configured limit in Velocidad mode (e.g. 25 or 30 min)
        if (config.activeOperationMode == OperationMode.VELOCIDAD && config.maxTripDurationMinutes in 5..180 && metrics.totalDurationMinutes > config.maxTripDurationMinutes) {
            return Category.POOR
        }

        // Velocidad Mode: Strict traffic bottleneck & valley trap shield
        // Trips heading into deadhead valleys/no-return zones without premium surge (netPerKm < 0.70) or long crawls are vetoed
        if (config.activeOperationMode == OperationMode.VELOCIDAD) {
            if (safety?.isNoReturnZone == true && (netPerKm < 0.70 || metrics.estimatedSpeedKmH < 20.0)) {
                return Category.POOR
            }
            if (metrics.isSevereTraffic && metrics.totalDistanceKm > 3.5 && netPerKm < 0.75) {
                return Category.POOR
            }
        }

        if (netProfit <= 0.0 || netPerKm < config.minAcceptableRatePerKm || hourly < (config.targetHourlyRate * 0.5)) {
            return Category.POOR
        }

        val baseCategory = when {
            netPerKm >= config.greenRatePerKm && hourly >= config.targetHourlyRate -> Category.GREAT
            netPerKm >= config.orangeRatePerKm && hourly >= (config.targetHourlyRate * 0.8) -> Category.GOOD
            netProfit > 0.0 && netPerKm >= config.minAcceptableRatePerKm && hourly >= (config.targetHourlyRate * 0.5) -> Category.ACCEPTABLE
            else -> Category.POOR
        }

        // Deadhead penalty: excessive unpaid pickup distance or time degrades the verdict
        var finalCategory = if (metrics.isLongPickup) {
            val isSevereDeadhead = metrics.pickupRatio >= 0.40 || metrics.pickupDurationMinutes >= 12
            when (baseCategory) {
                Category.GREAT -> if (isSevereDeadhead) Category.ACCEPTABLE else Category.GOOD
                Category.GOOD -> if (isSevereDeadhead) Category.POOR else Category.ACCEPTABLE
                Category.ACCEPTABLE -> if (isSevereDeadhead) Category.POOR else Category.ACCEPTABLE
                Category.POOR, Category.UNKNOWN -> baseCategory
            }
        } else {
            baseCategory
        }

        // Return deadhead trap penalty: destinations with low/zero return trips degrade to ACCEPTABLE (Orange)
        // Strict empirical veto: If trip is long (>= 10 km) into a valley/no-return zone and netRatePerKm < 0.45,
        // empty return burns all profits -> degrade directly to POOR (Reject)!
        if (safety?.isNoReturnZone == true) {
            if (metrics.totalDistanceKm >= 10.0 && netPerKm < 0.45) {
                finalCategory = Category.POOR
            } else if (finalCategory == Category.GREAT || finalCategory == Category.GOOD) {
                finalCategory = Category.ACCEPTABLE
            }
        }

        // Severe traffic congestion penalty: speed < 16 km/h (severe bottleneck)
        // Burns clutch and gas in 1st/2nd gear. Unless netPerKm >= 0.60 (premium compensation), degrades verdict
        if (metrics.isSevereTraffic && netPerKm < 0.60) {
            finalCategory = when (finalCategory) {
                Category.GREAT -> Category.GOOD
                Category.GOOD -> Category.ACCEPTABLE
                Category.ACCEPTABLE -> Category.POOR
                Category.POOR, Category.UNKNOWN -> finalCategory
            }
        }

        // Sweet spot boost: short gold trip (<= 3.5 km, pickup <= 4 min, netPerKm >= 0.50)
        // High density rotation trips in the core quadrant promote GOOD to GREAT
        if (metrics.isShortGoldTrip && finalCategory == Category.GOOD) {
            finalCategory = Category.GREAT
        }

        // Velocidad Mode: High hourly rotation boost (micro-vueltas in core quadrant)
        // Short trips (<= 3.5 km, <= 15 min) delivering high hourly velocity (>= targetHourlyRate) promote directly to GREAT
        if (config.activeOperationMode == OperationMode.VELOCIDAD && metrics.totalDistanceKm in 0.1..3.5 && metrics.totalDurationMinutes in 1..15 && hourly >= config.targetHourlyRate && netProfit > 0.0) {
            finalCategory = Category.GREAT
        }

        // Exclusive zone penalty: trips going outside user's active promotional zone degrade to POOR (Reject)
        if (safety?.isExclusiveZoneActive == true && safety.isOutsideExclusiveZone) {
            finalCategory = Category.POOR
        }

        return finalCategory
    }
}
