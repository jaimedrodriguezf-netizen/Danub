package com.uberprofit.calculator.data

import android.content.Context
import com.uberprofit.calculator.ui.MainActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Persistent per-local-day counter of trips completed by the driver. */
object TripDayCountStore {

    private const val KEY_DAY = "trip_count_day"
    private const val KEY_COUNT = "trip_count"

    fun incrementAndGet(
        context: Context,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Int = synchronized(this) {
        val prefs = context.applicationContext
            .getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        val today = dayKey(nowMillis, timeZone)
        val current = if (prefs.getString(KEY_DAY, null) == today) prefs.getInt(KEY_COUNT, 0) else 0
        val next = current + 1
        prefs.edit().putString(KEY_DAY, today).putInt(KEY_COUNT, next).apply()
        next
    }

    fun seed(
        context: Context,
        count: Int,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ) = synchronized(this) {
        if (count < 0) return@synchronized
        val prefs = context.applicationContext
            .getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        val today = dayKey(nowMillis, timeZone)
        val current = if (prefs.getString(KEY_DAY, null) == today) prefs.getInt(KEY_COUNT, 0) else 0
        if (prefs.getString(KEY_DAY, null) != today || count > current) {
            prefs.edit().putString(KEY_DAY, today).putInt(KEY_COUNT, count).apply()
        }
    }

    fun get(
        context: Context,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Int = synchronized(this) {
        val prefs = context.applicationContext
            .getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getString(KEY_DAY, null) == dayKey(nowMillis, timeZone)) prefs.getInt(KEY_COUNT, 0) else 0
    }

    fun dayKey(millis: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { this.timeZone = timeZone }.format(Date(millis))
    }
}
