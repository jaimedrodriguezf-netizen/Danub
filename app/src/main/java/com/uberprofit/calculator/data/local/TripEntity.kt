package com.uberprofit.calculator.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.uberprofit.calculator.domain.TripEvaluation

@Entity(tableName = "trips")
data class TripEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val rawText: String,
    val fare: Double,
    val pickupDistanceKm: Double,
    val pickupDurationMinutes: Int,
    val tripDistanceKm: Double,
    val tripDurationMinutes: Int,
    val totalDistanceKm: Double,
    val totalDurationMinutes: Int,
    val operatingCost: Double,
    val netProfit: Double,
    val profitMarginPercentage: Double,
    val grossRatePerKm: Double,
    val netRatePerKm: Double,
    val effectiveHourlyRate: Double,
    val category: String,
    val isProfitable: Boolean,
    val isSyncedToSupabase: Boolean = false
) {
    companion object {
        fun fromEvaluation(evaluation: TripEvaluation): TripEntity {
            return TripEntity(
                rawText = evaluation.offer.rawText,
                fare = evaluation.offer.pay,
                pickupDistanceKm = evaluation.offer.pickupDistanceKm,
                pickupDurationMinutes = evaluation.offer.pickupDurationMinutes,
                tripDistanceKm = evaluation.offer.tripDistanceKm,
                tripDurationMinutes = evaluation.offer.tripDurationMinutes,
                totalDistanceKm = evaluation.metrics.totalDistanceKm,
                totalDurationMinutes = evaluation.metrics.totalDurationMinutes,
                operatingCost = evaluation.metrics.operatingCost,
                netProfit = evaluation.metrics.netProfit,
                profitMarginPercentage = evaluation.metrics.profitMarginPercentage,
                grossRatePerKm = evaluation.metrics.grossRatePerKm,
                netRatePerKm = evaluation.metrics.netRatePerKm,
                effectiveHourlyRate = evaluation.metrics.effectiveHourlyRate,
                category = evaluation.category.name,
                isProfitable = evaluation.isProfitable,
                isSyncedToSupabase = false
            )
        }
    }
}
