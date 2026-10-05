package com.uberprofit.calculator.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CompletedTripDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCompletedTrip(trip: CompletedTripEntity): Long

    @Query("SELECT * FROM completed_trips ORDER BY completedAt DESC")
    fun getAllCompletedTripsFlow(): Flow<List<CompletedTripEntity>>

    @Query("SELECT * FROM completed_trips WHERE completedAt >= :sinceTimestamp ORDER BY completedAt DESC")
    fun getCompletedTripsSinceFlow(sinceTimestamp: Long): Flow<List<CompletedTripEntity>>

    @Query("SELECT * FROM completed_trips WHERE completedAt >= :sinceTimestamp ORDER BY completedAt DESC")
    suspend fun getCompletedTripsSince(sinceTimestamp: Long): List<CompletedTripEntity>

    @Query("SELECT COUNT(*) FROM completed_trips WHERE completedAt >= :sinceTimestamp")
    fun getCompletedTripsCountSinceFlow(sinceTimestamp: Long): Flow<Int>

    @Query("SELECT COALESCE(SUM(actualPay), 0.0) FROM completed_trips WHERE completedAt >= :sinceTimestamp")
    fun getTotalActualPaySinceFlow(sinceTimestamp: Long): Flow<Double>

    @Query("SELECT * FROM completed_trips WHERE isSyncedToSupabase = 0")
    suspend fun getUnsyncedCompletedTrips(): List<CompletedTripEntity>

    @Query("UPDATE completed_trips SET isSyncedToSupabase = 1 WHERE id IN (:ids)")
    suspend fun markCompletedTripsAsSynced(ids: List<Long>)

    @Query("DELETE FROM completed_trips WHERE completedAt >= :sinceTimestamp")
    suspend fun deleteCompletedTripsSince(sinceTimestamp: Long)

    @Query("DELETE FROM completed_trips")
    suspend fun clearAll()
}
