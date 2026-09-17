package com.uberprofit.calculator.data.remote

import com.google.gson.annotations.SerializedName

data class SupabaseFeedbackPayload(
    @SerializedName("app_version") val appVersion: String,
    @SerializedName("driver_notes") val driverNotes: String,
    @SerializedName("ocr_raw_text") val ocrRawText: String? = null,
    @SerializedName("calculated_pay") val calculatedPay: Double? = null,
    @SerializedName("calculated_distance_km") val calculatedDistanceKm: Double? = null,
    @SerializedName("calculated_duration_min") val calculatedDurationMin: Int? = null,
    @SerializedName("verdict") val verdict: String? = null,
    @SerializedName("screenshot_url") val screenshotUrl: String? = null,
    @SerializedName("device_info") val deviceInfo: String? = null,
    @SerializedName("screen_state") val screenState: String? = null,
    @SerializedName("error_category") val errorCategory: String? = null
)
