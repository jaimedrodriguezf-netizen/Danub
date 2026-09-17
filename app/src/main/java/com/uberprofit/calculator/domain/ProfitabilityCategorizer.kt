package com.uberprofit.calculator.domain

class ProfitabilityCategorizer {

    fun categorize(
        metrics: CalculationMetrics,
        config: CostConfiguration = CostConfiguration()
    ): Category {
        if (metrics.totalDistanceKm <= 0.0 && metrics.totalDurationMinutes <= 0) {
            return Category.UNKNOWN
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
        if (metrics.isLongPickup) {
            val isSevereDeadhead = metrics.pickupRatio >= 0.40 || metrics.pickupDurationMinutes >= 12
            return when (baseCategory) {
                Category.GREAT -> if (isSevereDeadhead) Category.ACCEPTABLE else Category.GOOD
                Category.GOOD -> if (isSevereDeadhead) Category.POOR else Category.ACCEPTABLE
                Category.ACCEPTABLE -> if (isSevereDeadhead) Category.POOR else Category.ACCEPTABLE
                Category.POOR, Category.UNKNOWN -> baseCategory
            }
        }

        return baseCategory
    }
}
