package com.uberprofit.calculator.data.remote

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.uberprofit.calculator.domain.CompletedTripRecord
import com.uberprofit.calculator.domain.TripRating
import com.uberprofit.calculator.ui.MainActivity
import com.uberprofit.calculator.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private const val PENDING_RATINGS_KEY = "pending_trip_ratings_queue"
private const val TAG = "TRIP_RATING"

data class PendingTripRating(
    val startedAtMillis: Long,
    val completedAtMillis: Long,
    val rating: Int,
    val reasonCode: String? = null,
    val comment: String? = null,
    val paymentMatch: String = "UNKNOWN",
    val actualPayOverride: Double? = null
)

object TripRatingSync {

    private val lock = Any()
    private val gson = Gson()

    fun submitAndFlush(
        context: Context,
        record: CompletedTripRecord,
        rating: TripRating,
        scope: CoroutineScope
    ) {
        val appContext = context.applicationContext
        enqueue(
            appContext,
            PendingTripRating(
                startedAtMillis = record.startedAt,
                completedAtMillis = record.completedAt,
                rating = rating.stars,
                reasonCode = rating.reasonCode,
                comment = rating.comment,
                paymentMatch = rating.paymentMatch.name,
                actualPayOverride = rating.reportedActualPay
            )
        )
        scope.launch(Dispatchers.IO) {
            flush(appContext)
        }
    }

    private fun enqueue(context: Context, pending: PendingTripRating) {
        synchronized(lock) {
            try {
                val prefs = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
                val list = readQueue(prefs)
                list.removeAll {
                    it.startedAtMillis == pending.startedAtMillis &&
                        it.completedAtMillis == pending.completedAtMillis
                }
                list.add(pending)
                prefs.edit().putString(PENDING_RATINGS_KEY, gson.toJson(list)).apply()
            } catch (e: Exception) {
                AppLogger.e(TAG, "No se pudo encolar la calificación del viaje: ${e.message}")
            }
        }
    }

    suspend fun flush(context: Context) {
        val appContext = context.applicationContext
        val pendingList = synchronized(lock) {
            try {
                val prefs = appContext.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
                readQueue(prefs)
            } catch (_: Exception) {
                mutableListOf()
            }
        }
        if (pendingList.isEmpty()) return

        val remaining = ArrayList<PendingTripRating>()
        for (pending in pendingList) {
            val updated = runCatching { updateTrip(appContext, pending) }.getOrDefault(false)
            if (!updated) remaining.add(pending)
        }
        synchronized(lock) {
            try {
                val prefs = appContext.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(PENDING_RATINGS_KEY, gson.toJson(remaining)).apply()
            } catch (_: Exception) {}
        }
    }

    private suspend fun updateTrip(context: Context, pending: PendingTripRating): Boolean {
        val privateStart = Instant.ofEpochMilli(pending.startedAtMillis).toString()
        val privateCompleted = Instant.ofEpochMilli(pending.completedAtMillis).toString()
        val runtime = DriverHistoryRuntimeHolder.current()
        if (runtime != null) {
            val res = runtime.rateCompletedTrip(
                startedAtIso = privateStart,
                completedAtIso = privateCompleted,
                rating = pending.rating,
                reason = pending.reasonCode,
                comment = pending.comment,
                paymentMatch = pending.paymentMatch,
                actualPay = pending.actualPayOverride
            )
            if (res.getOrNull() == true) {
                AppLogger.i(TAG, "Calificación guardada en historial privado (${pending.rating}★)")
                return true
            }
        }

        val prefs = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        val supabaseUrl = prefs.getString(MainActivity.KEY_SUPABASE_URL, null)
            .takeUnless { it.isNullOrBlank() } ?: MainActivity.DEFAULT_SUPABASE_URL
        val supabaseKey = prefs.getString(MainActivity.KEY_SUPABASE_KEY, null)
            .takeUnless { it.isNullOrBlank() } ?: MainActivity.DEFAULT_SUPABASE_KEY
        val client = SupabaseClient(SupabaseConfig(supabaseUrl, supabaseKey))
        val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val publicRes = client.rateCompletedTrip(
            startedAtIso = isoFormat.format(Date(pending.startedAtMillis)),
            completedAtIso = isoFormat.format(Date(pending.completedAtMillis)),
            rating = pending.rating,
            reason = pending.reasonCode,
            comment = pending.comment,
            paymentMatch = pending.paymentMatch,
            actualPay = pending.actualPayOverride
        )
        if (publicRes.getOrNull() == true) {
            AppLogger.i(TAG, "Calificación guardada en viaje público (${pending.rating}★)")
            return true
        }
        return false
    }

    private fun readQueue(prefs: android.content.SharedPreferences): MutableList<PendingTripRating> {
        val raw = prefs.getString(PENDING_RATINGS_KEY, null) ?: return mutableListOf()
        val type = object : TypeToken<MutableList<PendingTripRating>>() {}.type
        return gson.fromJson<MutableList<PendingTripRating>>(raw, type) ?: mutableListOf()
    }
}
