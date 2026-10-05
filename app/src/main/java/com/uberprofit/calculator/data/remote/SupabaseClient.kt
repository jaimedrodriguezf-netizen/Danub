package com.uberprofit.calculator.data.remote

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class SupabaseClient(
    private val config: SupabaseConfig,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build(),
    private val gson: Gson = Gson()
) {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun syncTrips(trips: List<SupabaseTripPayload>): Result<Unit> = withContext(Dispatchers.IO) {
        if (!config.isConfigured) {
            return@withContext Result.failure(IllegalStateException("Supabase URL or Anon Key is missing"))
        }

        if (trips.isEmpty()) {
            return@withContext Result.success(Unit)
        }

        val endpoint = "${config.supabaseUrl.trimEnd('/')}/rest/v1/trips"
        val jsonBody = gson.toJson(trips)

        val request = Request.Builder()
            .url(endpoint)
            .addHeader("apikey", config.supabaseAnonKey)
            .addHeader("Authorization", "Bearer ${config.supabaseAnonKey}")
            .addHeader("Content-Type", "application/json")
            .addHeader("Prefer", "return=minimal")
            .post(jsonBody.toRequestBody(jsonMediaType))
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    Result.success(Unit)
                } else {
                    Result.failure(IOException("Supabase HTTP Error: ${response.code} - ${response.message}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun uploadScreenshot(
        fileName: String,
        imageBytes: ByteArray,
        contentType: String = "image/jpeg"
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!config.isConfigured) {
            return@withContext Result.failure(IllegalStateException("Supabase URL or Anon Key is missing"))
        }

        val cleanUrl = config.supabaseUrl.trimEnd('/')
        val endpoint = "$cleanUrl/storage/v1/object/feedback_screenshots/$fileName"

        val request = Request.Builder()
            .url(endpoint)
            .addHeader("apikey", config.supabaseAnonKey)
            .addHeader("Authorization", "Bearer ${config.supabaseAnonKey}")
            .addHeader("Content-Type", contentType)
            .addHeader("x-upsert", "true")
            .post(imageBytes.toRequestBody(contentType.toMediaType()))
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val publicUrl = "$cleanUrl/storage/v1/object/public/feedback_screenshots/$fileName"
                    Result.success(publicUrl)
                } else {
                    Result.failure(IOException("Supabase Storage Error: ${response.code} - ${response.message}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun sendFeedback(payload: SupabaseFeedbackPayload): Result<Unit> = withContext(Dispatchers.IO) {
        if (!config.isConfigured) {
            return@withContext Result.failure(IllegalStateException("Supabase URL or Anon Key is missing"))
        }

        val endpoint = "${config.supabaseUrl.trimEnd('/')}/rest/v1/feedback_reports"
        val jsonBody = gson.toJson(payload)

        val request = Request.Builder()
            .url(endpoint)
            .addHeader("apikey", config.supabaseAnonKey)
            .addHeader("Authorization", "Bearer ${config.supabaseAnonKey}")
            .addHeader("Content-Type", "application/json")
            .addHeader("Prefer", "return=minimal")
            .post(jsonBody.toRequestBody(jsonMediaType))
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    Result.success(Unit)
                } else {
                    Result.failure(IOException("Supabase HTTP Error: ${response.code} - ${response.message}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun recordCompletedTrip(payload: SupabaseCompletedTripPayload): Result<Unit> = withContext(Dispatchers.IO) {
        if (!config.isConfigured) {
            return@withContext Result.failure(IllegalStateException("Supabase URL or Anon Key is missing"))
        }

        val endpoint = "${config.supabaseUrl.trimEnd('/')}/rest/v1/completed_trips"
        val jsonBody = gson.toJson(payload)

        val request = Request.Builder()
            .url(endpoint)
            .addHeader("apikey", config.supabaseAnonKey)
            .addHeader("Authorization", "Bearer ${config.supabaseAnonKey}")
            .addHeader("Content-Type", "application/json")
            .addHeader("Prefer", "return=minimal")
            .post(jsonBody.toRequestBody(jsonMediaType))
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    Result.success(Unit)
                } else {
                    Result.failure(IOException("Supabase HTTP Error: ${response.code} - ${response.message}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchCompletedTripsSince(sinceIso: String): Result<List<SupabaseCompletedTripRemoteDto>> = withContext(Dispatchers.IO) {
        if (!config.isConfigured) {
            return@withContext Result.failure(IllegalStateException("Supabase URL or Anon Key is missing"))
        }

        val endpoint = "${config.supabaseUrl.trimEnd('/')}/rest/v1/completed_trips?created_at=gte.$sinceIso&order=started_at.asc"

        val request = Request.Builder()
            .url(endpoint)
            .addHeader("apikey", config.supabaseAnonKey)
            .addHeader("Authorization", "Bearer ${config.supabaseAnonKey}")
            .addHeader("Accept", "application/json")
            .get()
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string() ?: "[]"
                    val listType = object : com.google.gson.reflect.TypeToken<List<SupabaseCompletedTripRemoteDto>>() {}.type
                    val list: List<SupabaseCompletedTripRemoteDto> = gson.fromJson(body, listType) ?: emptyList()
                    Result.success(list)
                } else {
                    Result.failure(IOException("Supabase HTTP Error: ${response.code} - ${response.message}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

data class SupabaseCompletedTripRemoteDto(
    val id: String,
    @SerializedName("started_at") val startedAt: String? = null,
    @SerializedName("completed_at") val completedAt: String? = null,
    @SerializedName("estimated_pay") val estimatedPay: Double = 0.0,
    @SerializedName("actual_pay") val actualPay: Double = 0.0,
    @SerializedName("estimated_distance_km") val estimatedDistanceKm: Double = 0.0,
    @SerializedName("estimated_duration_min") val estimatedDurationMin: Int = 0,
    @SerializedName("actual_duration_min") val actualDurationMin: Int = 0,
    @SerializedName("profit_category") val profitCategory: String = "UNKNOWN",
    @SerializedName("driver_verdict") val driverVerdict: String = "OK",
    @SerializedName("driver_notes") val driverNotes: String? = null,
    @SerializedName("offer_raw_text") val offerRawText: String? = null
)

