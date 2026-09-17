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

        return when {
            netPerKm >= config.greenRatePerKm && hourly >= config.targetHourlyRate -> Category.GREAT
            netPerKm >= config.orangeRatePerKm && hourly >= (config.targetHourlyRate * 0.8) -> Category.GOOD
            netProfit > 0.0 && netPerKm >= config.minAcceptableRatePerKm && hourly >= (config.targetHourlyRate * 0.5) -> Category.ACCEPTABLE
            else -> Category.POOR
        }
    }
}
