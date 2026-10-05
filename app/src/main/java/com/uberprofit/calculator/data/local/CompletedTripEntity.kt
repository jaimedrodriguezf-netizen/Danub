package com.uberprofit.calculator.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.uberprofit.calculator.domain.CompletedTripRecord
import java.util.UUID

@Entity(tableName = "completed_trips")
data class CompletedTripEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val uuid: String = UUID.randomUUID().toString(),
    val startedAt: Long,
    val completedAt: Long,
    val estimatedPay: Double,
    val actualPay: Double,
    val estimatedDistanceKm: Double,
    val estimatedDurationMin: Int,
    val actualDurationMin: Int,
    val profitCategory: String,
    val driverVerdict: String = "OK",
    val driverNotes: String? = null,
    val offerRawText: String? = null,
    val isSyncedToSupabase: Boolean = false
) {
    companion object {
        fun fromRecord(record: CompletedTripRecord, isSynced: Boolean = false): CompletedTripEntity {
            return CompletedTripEntity(
                startedAt = record.startedAt,
                completedAt = record.completedAt,
                estimatedPay = record.estimatedPay,
                actualPay = record.actualPay,
                estimatedDistanceKm = record.estimatedDistanceKm,
                estimatedDurationMin = record.estimatedDurationMin,
                actualDurationMin = record.actualDurationMin,
                profitCategory = record.profitCategory,
                driverVerdict = record.driverVerdict,
                driverNotes = record.driverNotes,
                offerRawText = record.offerRawText,
                isSyncedToSupabase = isSynced
            )
        }
    }
}
