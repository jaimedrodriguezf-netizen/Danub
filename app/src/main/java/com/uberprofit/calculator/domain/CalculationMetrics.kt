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
    val isNightTrip: Boolean = false
)
