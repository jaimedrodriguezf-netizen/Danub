package com.uberprofit.calculator.data.remote

import com.google.gson.Gson
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import com.uberprofit.calculator.domain.analytics.CompletedTripSample
import com.uberprofit.calculator.domain.analytics.TripOfferSample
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
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val gson: Gson = Gson()
) {
    companion object {
        /** Shared pool/dispatcher: constructing a new OkHttpClient per request leaks idle threads. */
        private val sharedHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .build()
        }

        fun defaultHttpClient(): OkHttpClient = sharedHttpClient
    }

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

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

    suspend fun sendTripDiagnostic(payload: SupabaseTripDiagnosticPayload): Result<Unit> = withContext(Dispatchers.IO) {
        if (!config.isConfigured) {
            return@withContext Result.failure(IllegalStateException("Supabase URL or Anon Key is missing"))
        }
        val endpoint = "${config.supabaseUrl.trimEnd('/')}/rest/v1/trip_lifecycle_diagnostics"
        val request = Request.Builder()
            .url(endpoint)
            .addHeader("apikey", config.supabaseAnonKey)
            .addHeader("Authorization", "Bearer ${config.supabaseAnonKey}")
            .addHeader("Content-Type", "application/json")
            .addHeader("Prefer", "return=minimal")
            .post(gson.toJson(payload).toRequestBody(jsonMediaType))
            .build()
        try {
            httpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) Result.success(Unit)
                else Result.failure(IOException("Supabase HTTP Error: ${response.code} - ${response.message}"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun rateCompletedTrip(
        startedAtIso: String,
        completedAtIso: String,
        rating: Int,
        reason: String?,
        comment: String?,
        paymentMatch: String,
        actualPay: Double? = null
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        if (!config.isConfigured) {
            return@withContext Result.failure(IllegalStateException("Supabase URL or Anon Key is missing"))
        }
        val endpoint = "${config.supabaseUrl.trimEnd('/')}/rest/v1/rpc/rate_completed_trip_with_pay"
        val jsonBody = JsonObject().apply {
            addProperty("p_started_at", startedAtIso)
            addProperty("p_completed_at", completedAtIso)
            addProperty("p_rating", rating)
            if (reason == null) add("p_reason", JsonNull.INSTANCE) else addProperty("p_reason", reason)
            if (comment == null) add("p_comment", JsonNull.INSTANCE) else addProperty("p_comment", comment)
            addProperty("p_payment_match", paymentMatch)
            if (actualPay == null) add("p_actual_pay", JsonNull.INSTANCE) else addProperty("p_actual_pay", actualPay)
        }.toString()
        val request = Request.Builder()
            .url(endpoint)
            .addHeader("apikey", config.supabaseAnonKey)
            .addHeader("Authorization", "Bearer ${config.supabaseAnonKey}")
            .addHeader("Content-Type", "application/json")
            .post(jsonBody.toRequestBody(jsonMediaType))
            .build()
        try {
            httpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val count = response.body?.string()?.trim()?.toIntOrNull() ?: 0
                    Result.success(count > 0)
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

    suspend fun recordDriverShift(payload: SupabaseDriverShiftPayload): Result<Unit> = withContext(Dispatchers.IO) {
        if (!config.isConfigured) {
            return@withContext Result.failure(IllegalStateException("Supabase URL or Anon Key is missing"))
        }

        val endpoint = "${config.supabaseUrl.trimEnd('/')}/rest/v1/driver_shifts?on_conflict=date,device_info"
        val jsonBody = gson.toJson(payload)

        val request = Request.Builder()
            .url(endpoint)
            .addHeader("apikey", config.supabaseAnonKey)
            .addHeader("Authorization", "Bearer ${config.supabaseAnonKey}")
            .addHeader("Content-Type", "application/json")
            .addHeader("Prefer", "resolution=merge-duplicates,return=minimal")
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

    suspend fun fetchTrips(limit: Int = 200): Result<List<TripOfferSample>> = withContext(Dispatchers.IO) {
        if (!config.isConfigured) return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val endpoint = "${config.supabaseUrl.trimEnd('/')}/rest/v1/trips?select=id,timestamp,fare,pickup_distance_km,pickup_duration_min,trip_distance_km,trip_duration_min,total_distance_km,total_duration_min,raw_text,category&order=id.desc&limit=$limit"
        val request = Request.Builder()
            .url(endpoint)
            .addHeader("apikey", config.supabaseAnonKey)
            .addHeader("Authorization", "Bearer ${config.supabaseAnonKey}")
            .build()
        try {
            httpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string().orEmpty()
                    val type = object : TypeToken<List<SupabaseTripDto>>() {}.type
                    val list: List<SupabaseTripDto> = gson.fromJson(body, type) ?: emptyList()
                    Result.success(list.map { it.toDomain() })
                } else {
                    Result.failure(IOException("HTTP ${response.code}: ${response.message}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchCompletedTrips(limit: Int = 100): Result<List<CompletedTripSample>> = withContext(Dispatchers.IO) {
        if (!config.isConfigured) return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val endpoint = "${config.supabaseUrl.trimEnd('/')}/rest/v1/completed_trips?select=id,started_at,completed_at,estimated_pay,actual_pay,estimated_distance_km,estimated_duration_min,actual_duration_min,profit_category,offer_raw_text&order=created_at.desc&limit=$limit"
        val request = Request.Builder()
            .url(endpoint)
            .addHeader("apikey", config.supabaseAnonKey)
            .addHeader("Authorization", "Bearer ${config.supabaseAnonKey}")
            .build()
        try {
            httpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string().orEmpty()
                    val type = object : TypeToken<List<SupabaseCompletedTripDto>>() {}.type
                    val list: List<SupabaseCompletedTripDto> = gson.fromJson(body, type) ?: emptyList()
                    Result.success(list.map { it.toDomain() })
                } else {
                    Result.failure(IOException("HTTP ${response.code}: ${response.message}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    data class SupabaseTripDto(
        val id: Long = 0L,
        val timestamp: Long? = null,
        val fare: Double = 0.0,
        val pickup_distance_km: Double = 0.0,
        val pickup_duration_min: Int = 0,
        val trip_distance_km: Double = 0.0,
        val trip_duration_min: Int = 0,
        val total_distance_km: Double = 0.0,
        val total_duration_min: Int = 0,
        val raw_text: String? = null,
        val category: String? = null
    ) {
        fun toDomain() = TripOfferSample(
            id = id,
            fare = fare,
            pickupDistanceKm = pickup_distance_km,
            pickupDurationMin = pickup_duration_min,
            tripDistanceKm = trip_distance_km,
            tripDurationMin = trip_duration_min,
            totalDistanceKm = total_distance_km,
            totalDurationMin = total_duration_min,
            rawText = raw_text,
            category = category,
            timestampMillis = timestamp ?: 0L
        )
    }

    data class SupabaseCompletedTripDto(
        val id: String = "",
        val started_at: String? = null,
        val completed_at: String? = null,
        val estimated_pay: Double? = null,
        val actual_pay: Double? = null,
        val estimated_distance_km: Double? = null,
        val estimated_duration_min: Int? = null,
        val actual_duration_min: Int? = null,
        val profit_category: String? = null,
        val offer_raw_text: String? = null
    ) {
        fun toDomain() = CompletedTripSample(
            id = id,
            estimatedPay = estimated_pay ?: 0.0,
            actualPay = actual_pay ?: estimated_pay ?: 0.0,
            estimatedDistanceKm = estimated_distance_km ?: 0.0,
            estimatedDurationMin = estimated_duration_min ?: 0,
            actualDurationMin = actual_duration_min ?: estimated_duration_min ?: 0,
            profitCategory = profit_category,
            rawText = offer_raw_text,
            completedAtMillis = parseIsoMillis(completed_at) ?: parseIsoMillis(started_at) ?: 0L
        )
    }
}

private fun parseIsoMillis(raw: String?): Long? {
    if (raw.isNullOrBlank()) return null
    val normalized = raw.trim().replace(' ', 'T')
    val withOffset = if (Regex(""".*[+-]\d{2}$""").matches(normalized)) "$normalized:00" else normalized
    return runCatching { java.time.OffsetDateTime.parse(withOffset).toInstant().toEpochMilli() }
        .recoverCatching { java.time.Instant.parse(normalized).toEpochMilli() }
        .getOrNull()
}

