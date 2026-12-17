package com.uberprofit.calculator.data.remote

import com.google.gson.annotations.SerializedName

data class SupabaseTripDiagnosticPayload(
    @SerializedName("app_version") val appVersion: String,
    @SerializedName("device_info") val deviceInfo: String,
    @SerializedName("source") val source: String,
    @SerializedName("event_type") val eventType: String,
    @SerializedName("old_state") val oldState: String? = null,
    @SerializedName("new_state") val newState: String? = null,
    @SerializedName("is_uber_foreground") val isUberForeground: Boolean? = null,
    @SerializedName("screen_text") val screenText: String? = null,
    @SerializedName("extra") val extra: String? = null
)
