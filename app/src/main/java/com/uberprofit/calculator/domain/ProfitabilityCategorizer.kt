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
        if (safety?.isNoReturnZone == true) {
            if (finalCategory == Category.GREAT || finalCategory == Category.GOOD) {
                finalCategory = Category.ACCEPTABLE
            }
        }

        // Exclusive zone penalty: trips going outside user's active promotional zone degrade to POOR (Reject)
        if (safety?.isExclusiveZoneActive == true && safety.isOutsideExclusiveZone) {
            finalCategory = Category.POOR
        }

        return finalCategory
    }
}
