package com.uberprofit.calculator.data.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.uberprofit.calculator.data.local.AppDatabase
import com.uberprofit.calculator.data.remote.SupabaseClient
import com.uberprofit.calculator.data.remote.SupabaseConfig
import com.uberprofit.calculator.data.remote.SupabaseTripPayload
import com.uberprofit.calculator.ui.MainActivity

class SupabaseSyncWorker(
    context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        val database = AppDatabase.getInstance(applicationContext)
        val dao = database.tripDao()

        val unsyncedTrips = dao.getUnsyncedTrips()
        if (unsyncedTrips.isEmpty()) {
            return Result.success()
        }

        val prefs = applicationContext.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        val supabaseUrl = prefs.getString(MainActivity.KEY_SUPABASE_URL, null).takeUnless { it.isNullOrBlank() } ?: MainActivity.DEFAULT_SUPABASE_URL
        val supabaseKey = prefs.getString(MainActivity.KEY_SUPABASE_KEY, null).takeUnless { it.isNullOrBlank() } ?: MainActivity.DEFAULT_SUPABASE_KEY

        val config = SupabaseConfig(supabaseUrl, supabaseKey)
        if (!config.isConfigured) {
            // If Supabase is not configured, do not retry indefinitely and waste battery.
            // Trips remain in local database (isSyncedToSupabase = false) until configured.
            return Result.success()
        }

        val client = SupabaseClient(config)
        val payloads = unsyncedTrips.map { SupabaseTripPayload.fromEntity(it) }

        val syncResult = client.syncTrips(payloads)
        return if (syncResult.isSuccess) {
            dao.markTripsAsSynced(unsyncedTrips.map { it.id })
            Result.success()
        } else {
            Result.retry()
        }
    }
}
