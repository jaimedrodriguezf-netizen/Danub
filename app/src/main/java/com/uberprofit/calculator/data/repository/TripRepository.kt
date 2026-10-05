package com.uberprofit.calculator.data.repository

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.uberprofit.calculator.data.local.AppDatabase
import com.uberprofit.calculator.data.local.CompletedTripEntity
import com.uberprofit.calculator.data.local.TripEntity
import com.uberprofit.calculator.data.remote.SupabaseClient
import com.uberprofit.calculator.data.remote.SupabaseConfig
import com.uberprofit.calculator.data.remote.SupabaseTripPayload
import com.uberprofit.calculator.data.sync.SupabaseSyncWorker
import com.uberprofit.calculator.domain.CompletedTripRecord
import com.uberprofit.calculator.domain.TripEvaluation
import com.uberprofit.calculator.domain.TripPersistencePolicy
import com.uberprofit.calculator.ui.MainActivity
import com.uberprofit.calculator.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class TripRepository(
    private val context: Context,
    private val persistencePolicy: TripPersistencePolicy = defaultPolicy
) {

    private val db = AppDatabase.getInstance(context)
    private val dao = db.tripDao()
    private val completedDao = db.completedTripDao()

    fun getAllTrips(): Flow<List<TripEntity>> = dao.getAllTripsFlow()

    suspend fun saveCompletedTrip(record: CompletedTripRecord, isSynced: Boolean = false): Long = withContext(Dispatchers.IO) {
        val entity = CompletedTripEntity.fromRecord(record, isSynced)
        val insertedId = completedDao.insertCompletedTrip(entity)
        AppLogger.i(TAG, "💾 Viaje completado guardado en base de datos local: ID=$insertedId, Tarifa=$${record.actualPay}, Cat=${record.profitCategory}")
        insertedId
    }

    fun getCompletedTripsTodayFlow(sinceTimestamp: Long): Flow<List<CompletedTripEntity>> =
        completedDao.getCompletedTripsSinceFlow(sinceTimestamp)

    suspend fun getCompletedTripsToday(sinceTimestamp: Long): List<CompletedTripEntity> = withContext(Dispatchers.IO) {
        completedDao.getCompletedTripsSince(sinceTimestamp)
    }

    fun getTodayGrossEarnedFlow(sinceTimestamp: Long): Flow<Double> =
        completedDao.getTotalActualPaySinceFlow(sinceTimestamp)

    suspend fun markCompletedTripAsSynced(id: Long) = withContext(Dispatchers.IO) {
        completedDao.markCompletedTripsAsSynced(listOf(id))
    }

    /**
     * Attempts to persist a trip evaluation.
     * Evaluates whether the trip qualifies (GREAT, GOOD, ACCEPTABLE)
     * and performs global deduplication across services.
     * Returns the inserted row ID if accepted, or null if filtered out / duplicate.
     */
    suspend fun saveEvaluation(evaluation: TripEvaluation): Long? = withContext(Dispatchers.IO) {
        if (!persistencePolicy.tryAcceptForPersistence(evaluation)) {
            AppLogger.d(TAG, "Oferta no califica o duplicada para persistencia: Veredicto=${evaluation.category}")
            return@withContext null
        }

        val entity = TripEntity.fromEvaluation(evaluation)
        val insertedId = dao.insertTrip(entity)
        AppLogger.i(TAG, "💾 Viaje persistido en base de datos: ID=$insertedId, Tarifa=$${evaluation.offer.pay}, Cat=${evaluation.category}")
        
        // Attempt immediate direct cloud sync so offers are never lost to background OS throttling
        val syncedDirectly = tryDirectCloudSync(insertedId, entity)
        if (!syncedDirectly) {
            scheduleCloudSync()
        }
        insertedId
    }

    private suspend fun tryDirectCloudSync(insertedId: Long, entity: TripEntity): Boolean {
        return try {
            val prefs = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
            val supabaseUrl = prefs.getString(MainActivity.KEY_SUPABASE_URL, null).takeUnless { it.isNullOrBlank() } ?: MainActivity.DEFAULT_SUPABASE_URL
            val supabaseKey = prefs.getString(MainActivity.KEY_SUPABASE_KEY, null).takeUnless { it.isNullOrBlank() } ?: MainActivity.DEFAULT_SUPABASE_KEY
            val config = SupabaseConfig(supabaseUrl, supabaseKey)

            if (!config.isConfigured) {
                AppLogger.d(TAG, "Supabase no configurado para sync directo")
                return false
            }

            val client = SupabaseClient(config)
            val payload = SupabaseTripPayload.fromEntity(entity.copy(id = insertedId))
            val result = client.syncTrips(listOf(payload))
            if (result.isSuccess) {
                dao.markTripsAsSynced(listOf(insertedId))
                AppLogger.i(TAG, "☁️ Oferta sincronizada directamente con Supabase: ID=$insertedId, Tarifa=$${entity.fare}")
                true
            } else {
                AppLogger.w(TAG, "⚠️ Falló sync directo de oferta (ID=$insertedId): ${result.exceptionOrNull()?.message}")
                false
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Excepción en sync directo de oferta: ${e.message}")
            false
        }
    }

    fun scheduleCloudSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val syncRequest = OneTimeWorkRequestBuilder<SupabaseSyncWorker>()
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            SYNC_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            syncRequest
        )
    }

    companion object {
        const val TAG = "TripRepository"
        const val SYNC_WORK_NAME = "supabase_trip_sync"
        private val defaultPolicy = TripPersistencePolicy()
    }
}
