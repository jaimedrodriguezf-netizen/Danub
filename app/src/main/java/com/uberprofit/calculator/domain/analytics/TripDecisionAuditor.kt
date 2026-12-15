package com.uberprofit.calculator.domain.analytics

import com.uberprofit.calculator.domain.CostConfiguration
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class CompletedTripSample(
    val id: String,
    val estimatedPay: Double,
    val actualPay: Double,
    val estimatedDistanceKm: Double,
    val estimatedDurationMin: Int,
    val actualDurationMin: Int,
    val profitCategory: String? = null,
    val rawText: String? = null,
    val completedAtMillis: Long = 0L
)

data class AuditedTrip(
    val id: String,
    val pay: Double,
    val distanceKm: Double,
    val durationMin: Int,
    val netProfit: Double,
    val netHourlyRate: Double,
    val grossRatePerKm: Double,
    val trafficDelayMin: Int,
    val isGoodDecision: Boolean,
    val reason: String
)

data class DecisionAuditResult(
    val totalCompleted: Int,
    val goodDecisionsCount: Int,
    val badDecisionsCount: Int,
    val efficiencyScorePercent: Int,
    val totalGrossEarned: Double,
    val totalNetProfit: Double,
    val estimatedMoneyLostToTraps: Double,
    val auditedTrips: List<AuditedTrip>
)

class TripDecisionAuditor {

    fun filterForLocalDay(
        completedTrips: List<CompletedTripSample>,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<CompletedTripSample> {
        val calendar = Calendar.getInstance(timeZone)
        calendar.timeInMillis = nowMillis
        calendar.set(Calendar.HOUR_OF_DAY, 0)
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        val dayStart = calendar.timeInMillis
        calendar.add(Calendar.DAY_OF_YEAR, 1)
        val dayEnd = calendar.timeInMillis
        return completedTrips.filter { it.completedAtMillis in dayStart until dayEnd }
    }

    fun auditTrips(
        completedTrips: List<CompletedTripSample>,
        costConfig: CostConfiguration = CostConfiguration()
    ): DecisionAuditResult {
        if (completedTrips.isEmpty()) {
            return DecisionAuditResult(
                totalCompleted = 0,
                goodDecisionsCount = 0,
                badDecisionsCount = 0,
                efficiencyScorePercent = 0,
                totalGrossEarned = 0.0,
                totalNetProfit = 0.0,
                estimatedMoneyLostToTraps = 0.0,
                auditedTrips = emptyList()
            )
        }

        val audited = completedTrips.filter { it.actualPay > 0 && it.estimatedDistanceKm > 0 }.map { trip ->
            val pay = trip.actualPay
            val dist = trip.estimatedDistanceKm
            val actualDur = if (trip.actualDurationMin > 0) trip.actualDurationMin else trip.estimatedDurationMin
            val estDur = trip.estimatedDurationMin
            val trafficDelay = actualDur - estDur

            val operatingCost = dist * costConfig.totalOperatingCostPerKm
            val netProfit = pay - operatingCost
            val netHourly = if (actualDur > 0) (netProfit / actualDur) * 60.0 else 0.0
            val grossPerKm = if (dist > 0) pay / dist else 0.0

            val minGoodHourly = costConfig.targetHourlyRate * 0.8
            val isLowHourly = netHourly < minGoodHourly
            val isSevereTrafficTrap = trafficDelay >= 10
            val isMiserableRate = grossPerKm < costConfig.minAcceptableRatePerKm

            val isBad = isLowHourly || (isSevereTrafficTrap && netHourly < costConfig.targetHourlyRate) || (isMiserableRate && netProfit < 1.0)
            val isGood = !isBad

            val reason = when {
                isSevereTrafficTrap && isLowHourly -> "Trancón severo (+%d min de retraso). Rindió $%.2f/h.".format(Locale.US, trafficDelay, netHourly)
                isMiserableRate -> "Tarifa muy baja ($%.2f/km). Poco margen neto tras combustible.".format(Locale.US, grossPerKm)
                isLowHourly -> "Tiempo excesivo (%d min) para $%.2f. Rindió $%.2f/h.".format(Locale.US, actualDur, pay, netHourly)
                netHourly >= costConfig.targetHourlyRate * 1.25 -> "Excelente elección ($%.2f/h en mano). Alta velocidad.".format(Locale.US, netHourly)
                else -> "Buena carrera. Cumplió con los costos y meta horaria."
            }

            AuditedTrip(
                id = trip.id,
                pay = pay,
                distanceKm = dist,
                durationMin = actualDur,
                netProfit = netProfit,
                netHourlyRate = netHourly,
                grossRatePerKm = grossPerKm,
                trafficDelayMin = trafficDelay,
                isGoodDecision = isGood,
                reason = reason
            )
        }

        val total = audited.size
        val goodCount = audited.count { it.isGoodDecision }
        val badCount = total - goodCount
        val score = if (total > 0) ((goodCount.toDouble() / total) * 100).toInt() else 100

        val totalGross = audited.sumOf { it.pay }
        val totalNet = audited.sumOf { it.netProfit }
        // Money lost compares poor trips against the driver's configured hourly target.
        val lostMoney = audited.filter { !it.isGoodDecision }.sumOf { trip ->
            val expectedMinProfit = (trip.durationMin / 60.0) * costConfig.targetHourlyRate
            (expectedMinProfit - trip.netProfit).coerceAtLeast(0.0)
        }

        return DecisionAuditResult(
            totalCompleted = total,
            goodDecisionsCount = goodCount,
            badDecisionsCount = badCount,
            efficiencyScorePercent = score,
            totalGrossEarned = totalGross,
            totalNetProfit = totalNet,
            estimatedMoneyLostToTraps = lostMoney,
            auditedTrips = audited
        )
    }
}
