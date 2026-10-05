package com.uberprofit.calculator.domain

data class CalculationMetrics(
    val pay: Double,
    val totalDistanceKm: Double,
    val totalDurationMinutes: Int,
    val operatingCost: Double,
    val netProfit: Double,
    val profitMarginPercentage: Double,
    val grossRatePerKm: Double,
    val netRatePerKm: Double,
    val effectiveHourlyRate: Double,
    val distanceKm: Double = totalDistanceKm,
    val durationMinutes: Int = totalDurationMinutes,
    val ratePerKm: Double = netRatePerKm,
    val pickupDistanceKm: Double = 0.0,
    val pickupDurationMinutes: Int = 0,
    val pickupRatio: Double = if (totalDistanceKm > 0.0) pickupDistanceKm / totalDistanceKm else 0.0,
    val isLongPickup: Boolean = false,
    val pickupWarning: String? = null,
    val isNightTrip: Boolean = false,
    val estimatedSpeedKmH: Double = if (totalDurationMinutes > 0) (totalDistanceKm / (totalDurationMinutes / 60.0)) else 0.0,
    val isSevereTraffic: Boolean = (if (totalDurationMinutes > 0) (totalDistanceKm / (totalDurationMinutes / 60.0)) else 0.0) in 0.1..15.99,
    val isShortGoldTrip: Boolean = totalDistanceKm in 0.1..3.5 && pickupDurationMinutes <= 4 && netRatePerKm >= 0.50 && netProfit > 0.0
)
