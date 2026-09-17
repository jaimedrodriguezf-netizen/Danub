package com.uberprofit.calculator.data.repository

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.uberprofit.calculator.data.local.AppDatabase
import com.uberprofit.calculator.data.local.TripEntity
import com.uberprofit.calculator.data.sync.SupabaseSyncWorker
import com.uberprofit.calculator.domain.TripEvaluation
import com.uberprofit.calculator.domain.TripPersistencePolicy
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

    fun getAllTrips(): Flow<List<TripEntity>> = dao.getAllTripsFlow()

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
        scheduleCloudSync()
        insertedId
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
            ExistingWorkPolicy.KEEP,
            syncRequest
        )
    }

    companion object {
        const val TAG = "TripRepository"
        const val SYNC_WORK_NAME = "supabase_trip_sync"
        private val defaultPolicy = TripPersistencePolicy()
    }
}
