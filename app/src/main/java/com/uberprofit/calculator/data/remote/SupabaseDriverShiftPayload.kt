package com.uberprofit.calculator.data.remote

import com.google.gson.annotations.SerializedName

data class SupabaseDriverShiftPayload(
    @SerializedName("date") val date: String? = null,
    @SerializedName("initial_odometer_km") val initialOdometerKm: Double? = null,
    @SerializedName("fuel_expense_cash") val fuelExpenseCash: Double? = null,
    @SerializedName("notes") val notes: String? = null,
    @SerializedName("app_version") val appVersion: String? = null,
    @SerializedName("device_info") val deviceInfo: String? = null
)
