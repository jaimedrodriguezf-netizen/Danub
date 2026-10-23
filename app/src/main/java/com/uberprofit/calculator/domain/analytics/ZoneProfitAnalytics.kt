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
    val category: String? = null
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
        val lower = text.lowercase(Locale.ROOT)
        return when {
            lower.contains("carolina") -> "La Carolina"
            lower.contains("iñaquito") || lower.contains("inaquito") -> "Iñaquito"
            lower.contains("gonzalez suarez") || lower.contains("gonzález suárez") -> "González Suárez"
            lower.contains("mariscal") -> "La Mariscal"
            lower.contains("floresta") -> "La Floresta"
            lower.contains("pradera") -> "La Pradera"
            lower.contains("batan") || lower.contains("batán") -> "El Batán"
            lower.contains("bellavista") -> "Bellavista"
            lower.contains("monteserrin") || lower.contains("monteserrín") -> "Monteserrín"
            lower.contains("solanda") -> "Solanda"
            lower.contains("magdalena") -> "La Magdalena"
            lower.contains("recreo") -> "El Recreo"
            lower.contains("villaflora") -> "Villaflora"
            lower.contains("chimbacalle") -> "Chimbacalle"
            lower.contains("san bartolo") -> "San Bartolo"
            lower.contains("quitumbe") -> "Quitumbe"
            lower.contains("chillogallo") -> "Chillogallo"
            lower.contains("guamani") || lower.contains("guamaní") -> "Guamaní"
            lower.contains("ecuatoriana") -> "La Ecuatoriana"
            lower.contains("cumbaya") || lower.contains("cumbayá") -> "Cumbayá"
            lower.contains("tumbaco") -> "Tumbaco"
            lower.contains("conocoto") -> "Conocoto"
            lower.contains("los chillos") || lower.contains("valle de los chillos") -> "Valle de los Chillos"
            lower.contains("puengasi") || lower.contains("puengasí") -> "Puengasí"
            lower.contains("inca") -> "El Inca"
            lower.contains("carcelen") || lower.contains("carcelén") -> "Carcelén"
            lower.contains("ponceano") -> "Ponceano"
            lower.contains("cotocollao") -> "Cotocollao"
            lower.contains("san carlos") -> "San Carlos"
            lower.contains("bosque") -> "El Bosque"
            lower.contains("san roque") -> "San Roque"
            lower.contains("tejar") || lower.contains("marin") -> "Centro / La Marín"
            lower.contains("comite del pueblo") || lower.contains("comité del pueblo") -> "Comité del Pueblo"
            lower.contains("calderon") || lower.contains("calderón") -> "Calderón"
            else -> "Otras Zonas"
        }
    }

    fun analyzeOffers(offers: List<TripOfferSample>): List<ZoneProfitMetric> {
        if (offers.isEmpty()) return emptyList()

        val grouped = offers.filter { it.fare > 0 && it.totalDistanceKm > 0.4 }.groupBy { extractZone(it.rawText) }

        return grouped.map { (zone, list) ->
            val count = list.size
            val avgFare = list.map { it.fare }.average()
            val avgDist = list.map { it.totalDistanceKm }.average()
            val avgDur = list.map { it.totalDurationMin.toDouble() }.average().toInt()
            val avgRate = list.map { it.fare / it.totalDistanceKm }.average()
            val avgSpeed = if (avgDur > 0) (avgDist / (avgDur / 60.0)) else 0.0

            val isDanger = dangerZones.any { zone.contains(it, ignoreCase = true) }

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
