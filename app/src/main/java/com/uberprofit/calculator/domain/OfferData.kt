package com.uberprofit.calculator.domain

data class OfferData(
    val pay: Double = 0.0,
    val pickupDistanceKm: Double = 0.0,
    val pickupDurationMinutes: Int = 0,
    val tripDistanceKm: Double = 0.0,
    val tripDurationMinutes: Int = 0,
    val distanceKm: Double = 0.0,
    val estimatedDurationMinutes: Int = 0,
    val rawText: String = ""
) {
    val totalDistanceKm: Double
        get() = if (distanceKm > 0.0) distanceKm else (pickupDistanceKm + tripDistanceKm)

    val totalDurationMinutes: Int
        get() = if (estimatedDurationMinutes > 0) estimatedDurationMinutes else (pickupDurationMinutes + tripDurationMinutes)
}
