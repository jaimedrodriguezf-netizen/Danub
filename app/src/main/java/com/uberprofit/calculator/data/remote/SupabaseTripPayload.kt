package com.uberprofit.calculator.data.remote

import com.google.gson.annotations.SerializedName
import com.uberprofit.calculator.data.local.TripEntity

data class SupabaseTripPayload(
    @SerializedName("local_id") val localId: Long,
    @SerializedName("timestamp") val timestamp: Long,
    @SerializedName("raw_text") val rawText: String,
    @SerializedName("fare") val fare: Double,
    @SerializedName("pickup_distance_km") val pickupDistanceKm: Double,
    @SerializedName("pickup_duration_min") val pickupDurationMin: Int,
    @SerializedName("trip_distance_km") val tripDistanceKm: Double,
    @SerializedName("trip_duration_min") val tripDurationMin: Int,
    @SerializedName("total_distance_km") val totalDistanceKm: Double,
    @SerializedName("total_duration_min") val totalDurationMin: Int,
    @SerializedName("operating_cost") val operatingCost: Double,
    @SerializedName("net_profit") val netProfit: Double,
    @SerializedName("margin_percentage") val marginPercentage: Double,
    @SerializedName("net_rate_per_km") val netRatePerKm: Double,
    @SerializedName("hourly_rate") val hourlyRate: Double,
    @SerializedName("category") val category: String,
    @SerializedName("is_profitable") val isProfitable: Boolean
) {
    companion object {
        fun fromEntity(entity: TripEntity): SupabaseTripPayload {
            return SupabaseTripPayload(
                localId = entity.id,
                timestamp = entity.timestamp,
                rawText = entity.rawText,
                fare = entity.fare,
                pickupDistanceKm = entity.pickupDistanceKm,
                pickupDurationMin = entity.pickupDurationMinutes,
                tripDistanceKm = entity.tripDistanceKm,
                tripDurationMin = entity.tripDurationMinutes,
                totalDistanceKm = entity.totalDistanceKm,
                totalDurationMin = entity.totalDurationMinutes,
                operatingCost = entity.operatingCost,
                netProfit = entity.netProfit,
                marginPercentage = entity.profitMarginPercentage,
                netRatePerKm = entity.netRatePerKm,
                hourlyRate = entity.effectiveHourlyRate,
                category = entity.category,
                isProfitable = entity.isProfitable
            )
        }
    }
}
