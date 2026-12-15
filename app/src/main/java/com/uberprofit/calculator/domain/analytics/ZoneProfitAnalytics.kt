package com.uberprofit.calculator.domain.analytics

import java.text.Normalizer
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
        val destinationText = extractDestinationSegment(text)
        val lower = normalize(destinationText)
        return when {
            lower.contains("carolina") || lower.contains("shyris") -> "La Carolina"
            lower.contains("inaquito") || lower.contains("pereira") -> "Iñaquito"
            lower.contains("gonzalez suarez") -> "González Suárez"
            lower.contains("mariscal") || lower.contains("foch") || lower.contains("reina victoria") -> "La Mariscal"
            lower.contains("floresta") -> "La Floresta"
            lower.contains("pradera") -> "La Pradera"
            lower.contains("batan") -> "El Batán"
            lower.contains("bellavista") -> "Bellavista"
            lower.contains("monteserrin") -> "Monteserrín"
            lower.contains("jipijapa") -> "Jipijapa"
            lower.contains("rumipamba") || lower.contains("mariana de jesus") -> "Rumipamba"
            lower.contains("la paz") -> "La Paz"
            lower.contains("gasca") || lower.contains("las casas") || lower.contains("belisario") || lower.contains("santa clara") -> "Belisario / La Gasca"
            lower.contains("solanda") -> "Solanda"
            lower.contains("magdalena") || lower.contains("rodrigo de chavez") -> "La Magdalena"
            lower.contains("recreo") || lower.contains("maldonado") -> "El Recreo"
            lower.contains("villaflora") -> "Villaflora"
            lower.contains("chimbacalle") -> "Chimbacalle"
            lower.contains("san bartolo") -> "San Bartolo"
            lower.contains("quitumbe") -> "Quitumbe"
            lower.contains("chillogallo") -> "Chillogallo"
            lower.contains("guamani") -> "Guamaní"
            lower.contains("ecuatoriana") -> "La Ecuatoriana"
            lower.contains("cumbaya") -> "Cumbayá"
            lower.contains("tumbaco") -> "Tumbaco"
            lower.contains("conocoto") -> "Conocoto"
            lower.contains("los chillos") || lower.contains("valle de los chillos") -> "Valle de los Chillos"
            lower.contains("puengasi") -> "Puengasí"
            lower.contains("inca") -> "El Inca"
            lower.contains("carcelen") -> "Carcelén"
            lower.contains("ponceano") -> "Ponceano"
            lower.contains("cotocollao") -> "Cotocollao"
            lower.contains("san carlos") -> "San Carlos"
            lower.contains("bosque") -> "El Bosque"
            lower.contains("carapungo") -> "Carapungo"
            lower.contains("calderon") -> "Calderón"
            lower.contains("san roque") -> "San Roque"
            lower.contains("tejar") || lower.contains("marin") || lower.contains("centro historico") -> "Centro / La Marín"
            lower.contains("comite del pueblo") -> "Comité del Pueblo"
            lower.contains("vicentina") -> "La Vicentina"
            lower.contains("itchimbia") -> "Itchimbía"
            lower.contains("guapulo") -> "Guápulo"
            lower.contains("san juan") -> "San Juan"
            lower.contains("pomasqui") || lower.contains("san antonio") || lower.contains("mitad del mundo") -> "Pomasqui / Mitad del Mundo"
            lower.contains("sangolqui") || lower.contains("san rafael") || lower.contains("el tingo") -> "Valle (Sangolquí / S. Rafael)"
            lower.contains("aeropuerto") || lower.contains("tababela") -> "Aeropuerto / Tababela"
            else -> "Otras Zonas"
        }
    }

    private fun normalize(text: String): String {
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT)
    }

    /**
     * Uses only the destination portion of the card when the OCR text contains the
     * "Viaje:" line: pickup address and map labels above/below must not choose the sector.
     */
    private fun extractDestinationSegment(raw: String): String {
        val lines = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return raw
        val viajeIndex = lines.indexOfLast { line ->
            val normalized = normalize(line)
            normalized.startsWith("viaje") || normalized.startsWith("trip")
        }
        if (viajeIndex < 0) return raw
        val destinationLines = lines.drop(viajeIndex + 1)
            .takeWhile { line -> !isActionButtonLine(line) }
            .filterNot { isMetricNoiseLine(it) }
        return if (destinationLines.isNotEmpty()) destinationLines.joinToString(" ") else raw
    }

    private fun isActionButtonLine(line: String): Boolean {
        val lower = normalize(line)
        return lower.contains("me interesa") ||
            lower.startsWith("aceptar") ||
            lower.startsWith("rechazar") ||
            lower.startsWith("ignorar") ||
            lower.contains("no gracias")
    }

    private fun isMetricNoiseLine(line: String): Boolean {
        val lower = normalize(line)
        return lower.contains(" de distancia") ||
            lower.startsWith("viaje:") ||
            Regex("""^\d+\s*min\b""").containsMatchIn(lower) ||
            Regex("""^\d+[.,]\d+\s*km\b""").containsMatchIn(lower)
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

            val normalizedZone = normalize(zone)
            val isDanger = dangerZones.any { danger ->
                val normalizedDanger = normalize(danger)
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
