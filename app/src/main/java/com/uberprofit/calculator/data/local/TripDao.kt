package com.uberprofit.calculator.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TripDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrip(trip: TripEntity): Long

    @Query("SELECT * FROM trips ORDER BY timestamp DESC")
    fun getAllTripsFlow(): Flow<List<TripEntity>>

    @Query("SELECT COUNT(*) FROM trips")
    fun getTotalTripsCountFlow(): Flow<Int>

    @Query("SELECT COUNT(*) FROM trips WHERE isSyncedToSupabase = 1")
    fun getSyncedTripsCountFlow(): Flow<Int>

    @Query("SELECT * FROM trips ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentTrips(limit: Int = 50): List<TripEntity>

    @Query("SELECT * FROM trips WHERE isSyncedToSupabase = 0")
    suspend fun getUnsyncedTrips(): List<TripEntity>

    @Query("UPDATE trips SET isSyncedToSupabase = 1 WHERE id IN (:ids)")
    suspend fun markTripsAsSynced(ids: List<Long>)

    @Query("DELETE FROM trips")
    suspend fun clearAll()
}
