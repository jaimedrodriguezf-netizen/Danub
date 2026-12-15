package com.uberprofit.calculator.domain.analytics

import java.util.Locale

enum class ZoneProfitTier(val label: String, val badge: String) {
    GOLD("Zona de Oro", "🟢"),
    MODERATE("Moderada", "🟠"),
    TRAP("Trampa", "🔴"),
    DANGER("Peligro", "⛔")
}

data class TripOfferSample(
    val id: Long = 0L,
    val fare: Double,
    val pickupDistanceKm: Double = 0.0,
    val pickupDurationMin: Int = 0,
    val tripDistanceKm: Double = 0.0,
    val tripDurationMin: Int = 0,
    val totalDistanceKm: Double,
    val totalDurationMin: Int,
    val rawText: String? = null,
    val category: String? = null,
    val timestampMillis: Long = 0L
)

data class ZoneProfitMetric(
    val zoneName: String,
    val offersCount: Int,
    val avgFare: Double,
    val avgRatePerKm: Double,
    val avgDistanceKm: Double,
    val avgDurationMin: Int,
    val avgSpeedKmH: Double,
    val tier: ZoneProfitTier,
    val advice: String
)

class ZoneProfitAnalytics(
    private val dangerZones: Set<String> = emptySet()
) {
    fun extractZone(text: String?): String {
        if (text.isNullOrBlank()) return "Otras Zonas"
        return OfferAddressParser.parse(text).destination?.zone ?: "Otras Zonas"
    }

    fun analyzeOffers(offers: List<TripOfferSample>): List<ZoneProfitMetric> {
        if (offers.isEmpty()) return emptyList()

        val validOffers = offers.filter {
            it.fare in 1.20..35.0 &&
            it.totalDistanceKm in 0.5..45.0 &&
            it.totalDurationMin in 3..90
        }
        val grouped = validOffers.groupBy { extractZone(it.rawText) }

        return grouped.filter { it.key != "Otras Zonas" }.map { (zone, list) ->
            val count = list.size
            val avgFare = list.map { it.fare }.average()
            val avgDist = list.map { it.totalDistanceKm }.average()
            val avgDur = list.map { it.totalDurationMin.toDouble() }.average().toInt()
            val avgRate = list.map { it.fare / it.totalDistanceKm }.average()
            val avgSpeed = if (avgDur > 0) (avgDist / (avgDur / 60.0)) else 0.0

            val normalizedZone = QuitoZoneCatalog.normalize(zone)
            val isDanger = dangerZones.any { danger ->
                val normalizedDanger = QuitoZoneCatalog.normalize(danger)
                normalizedDanger.isNotBlank() &&
                    (normalizedZone.contains(normalizedDanger) || normalizedDanger.contains(normalizedZone))
            }

            val tier = when {
                isDanger -> ZoneProfitTier.DANGER
                avgRate >= 0.45 && avgSpeed >= 20.0 -> ZoneProfitTier.GOLD
                avgRate >= 0.38 && avgSpeed >= 16.0 -> ZoneProfitTier.MODERATE
                else -> ZoneProfitTier.TRAP
            }

            val advice = when (tier) {
                ZoneProfitTier.GOLD -> "Zona de Oro: tarifa alta ($%.2f/k) y tráfico fluido (%d km/h). Priorizar.".format(Locale.US, avgRate, avgSpeed.toInt())
                ZoneProfitTier.MODERATE -> "Zona aceptable ($%.2f/k). Conviene solo si la recogida es menor a 1.2 km.".format(Locale.US, avgRate)
                ZoneProfitTier.TRAP -> "Zona trampa: paga poco ($%.2f/k) o tráfico muy pesado (%d km/h). Rechazar.".format(Locale.US, avgRate, avgSpeed.toInt())
                ZoneProfitTier.DANGER -> "Zona de peligro. Veto automático por seguridad."
            }

            ZoneProfitMetric(
                zoneName = zone,
                offersCount = count,
                avgFare = avgFare,
                avgRatePerKm = avgRate,
                avgDistanceKm = avgDist,
                avgDurationMin = avgDur,
                avgSpeedKmH = avgSpeed,
                tier = tier,
                advice = advice
            )
        }.sortedWith(compareByDescending<ZoneProfitMetric> { it.tier == ZoneProfitTier.GOLD }
            .thenByDescending { it.avgRatePerKm }
            .thenByDescending { it.offersCount })
    }
}
