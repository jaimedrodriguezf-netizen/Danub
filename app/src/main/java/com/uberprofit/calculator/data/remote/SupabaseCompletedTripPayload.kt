package com.uberprofit.calculator.data.remote

import com.google.gson.annotations.SerializedName

data class SupabaseCompletedTripPayload(
    @SerializedName("started_at") val startedAt: String? = null,
    @SerializedName("completed_at") val completedAt: String? = null,
    @SerializedName("estimated_pay") val estimatedPay: Double? = null,
    @SerializedName("actual_pay") val actualPay: Double? = null,
    @SerializedName("estimated_distance_km") val estimatedDistanceKm: Double? = null,
    @SerializedName("estimated_duration_min") val estimatedDurationMin: Int? = null,
    @SerializedName("actual_duration_min") val actualDurationMin: Int? = null,
    @SerializedName("profit_category") val profitCategory: String? = null,
    @SerializedName("driver_verdict") val driverVerdict: String = "OK",
    @SerializedName("driver_notes") val driverNotes: String? = null,
    @SerializedName("offer_raw_text") val offerRawText: String? = null,
    @SerializedName("app_version") val appVersion: String? = null,
    @SerializedName("device_info") val deviceInfo: String? = null
)
