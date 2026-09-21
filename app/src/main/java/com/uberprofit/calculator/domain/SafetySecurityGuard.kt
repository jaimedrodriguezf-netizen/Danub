package com.uberprofit.calculator.domain

import java.text.Normalizer
import java.util.Locale

enum class SafetyFlag {
    LOW_RATING,
    LOW_TRIPS_COUNT,
    CASH_PAYMENT,
    MULTIPLE_STOPS,
    DANGER_ZONE,
    OUTSIDE_EXCLUSIVE_ZONE
}

data class SafetyEvaluation(
    val isSafe: Boolean,
    val flags: List<SafetyFlag>,
    val warningMessage: String? = null,
    val detectedRating: Double? = null,
    val detectedTripsCount: Int? = null,
    val isCash: Boolean = false,
    val hasMultipleStops: Boolean = false,
    val matchedDangerZone: String? = null,
    val matchedGoodZone: String? = null,
    val matchedMountainZone: String? = null,
    val matchedNoReturnZone: String? = null,
    val matchedExclusiveZone: String? = null,
    val isExclusiveZoneActive: Boolean = false,
    val isOutsideExclusiveZone: Boolean = false,
    val isGoodDestination: Boolean = matchedGoodZone != null && matchedNoReturnZone == null && matchedDangerZone == null,
    val isMountainTerrain: Boolean = matchedMountainZone != null,
    val isNoReturnZone: Boolean = matchedNoReturnZone != null
)

/**
 * Domain guard evaluating safety risks on Uber trip offers:
 * 1. Passenger rating threshold (e.g. >= 4.80★)
 * 2. Passenger trips count threshold (e.g. >= 25 trips, avoiding burner/fake accounts)
 * 3. Cash payment detection (high theft risk in LatAm)
 * 4. Multiple stops detection (hijack/delay risk)
 * 5. Dangerous sectors/zones (Quito blacklist ⚠️)
 * 6. Favorable destination zones (Quito whitelist ⭐)
 * 7. Mountain/steep slope topography zones (Quito high grades ⛰️)
 * 8. No-return / deadhead risk zones (Quito suburbs 🟠)
 * 9. Exclusive target zone mode (Quito Turbo+ promo polygon 🎯)
 */
class SafetySecurityGuard(
    val minPassengerRating: Double = DEFAULT_MIN_RATING,
    val minPassengerTrips: Int = DEFAULT_MIN_TRIPS,
    val rejectCash: Boolean = true,
    val rejectMultipleStops: Boolean = true,
    val dangerZones: Set<String> = DEFAULT_QUITO_DANGER_ZONES,
    val goodZones: Set<String> = DEFAULT_QUITO_GOOD_ZONES,
    val mountainZones: Set<String> = DEFAULT_QUITO_MOUNTAIN_ZONES,
    val noReturnZones: Set<String> = DEFAULT_QUITO_NO_RETURN_ZONES,
    val exclusiveZoneEnabled: Boolean = false,
    val exclusiveZones: Set<String> = DEFAULT_QUITO_EXCLUSIVE_ZONES
) {

    private val ratingRegex = Regex("""(?:[★⭐*]\s*([4-5](?:[.,][0-9]{1,2})))\b|\b([4-5](?:[.,][0-9]{1,2}))\s*[★⭐*]""")

    private val tripsCountRegex = Regex(
        """(?:[★⭐*Xx][ \t]*([4-5](?:[.,][0-9]{1,2}))|([4-5](?:[.,][0-9]{1,2}))[ \t]*[★⭐*Xx]?)[ \t\r\n]*\(\s*([0-9]+)\+?\s*(?:viajes?)?\s*\)|\b([0-9]+)\s+viajes\b""",
        RegexOption.IGNORE_CASE
    )

    private val cashRegex = Regex(
        """\b(?:efectivo|cash|cobro\s+en\s+efectivo|cobrar\s+en\s+efectivo|pagar\s+en\s+efectivo)\b""",
        RegexOption.IGNORE_CASE
    )

    private val multiStopRegex = Regex(
        """\b(?:m[úu]ltiples\s+paradas|paradas\s+m[úu]ltiples|\+?[0-9]+\s+paradas?|parada\s+adicional|multiple\s+stops?)\b""",
        RegexOption.IGNORE_CASE
    )

    fun evaluate(text: String): SafetyEvaluation {
        val flags = mutableListOf<SafetyFlag>()
        val warnings = mutableListOf<String>()

        // 1. Check Passenger Rating & Trip Count
        var detectedRating: Double? = null
        var detectedTripsCount: Int? = null

        val ratingMatch = ratingRegex.find(text)
        if (ratingMatch != null) {
            val rawNumber = (ratingMatch.groups[1]?.value ?: ratingMatch.groups[2]?.value)?.replace(',', '.')
            val parsedRating = rawNumber?.toDoubleOrNull()
            if (parsedRating != null && parsedRating in 3.0..5.0) {
                detectedRating = parsedRating
                if (parsedRating < minPassengerRating) {
                    flags.add(SafetyFlag.LOW_RATING)
                    warnings.add(String.format(Locale.US, "%.2f★ BAJA NOTA", parsedRating))
                }
            }
        }

        val tripsMatch = tripsCountRegex.find(text)
        if (tripsMatch != null) {
            val rawRatingFromTrips = (tripsMatch.groups[1]?.value ?: tripsMatch.groups[2]?.value)?.replace(',', '.')
            if (detectedRating == null && rawRatingFromTrips != null) {
                val r = rawRatingFromTrips.toDoubleOrNull()
                if (r != null && r in 3.0..5.0) {
                    detectedRating = r
                    if (r < minPassengerRating) {
                        flags.add(SafetyFlag.LOW_RATING)
                        warnings.add(String.format(Locale.US, "%.2f★ BAJA NOTA", r))
                    }
                }
            }

            val rawTrips = tripsMatch.groups[3]?.value ?: tripsMatch.groups[4]?.value
            val parsedTrips = rawTrips?.toIntOrNull()
            if (parsedTrips != null && parsedTrips >= 0) {
                detectedTripsCount = parsedTrips
                if (minPassengerTrips > 0 && parsedTrips < minPassengerTrips) {
                    flags.add(SafetyFlag.LOW_TRIPS_COUNT)
                    warnings.add("POCOS VIAJES: ($parsedTrips)")
                }
            }
        }

        // 2. Check Cash Payment
        val isCash = cashRegex.containsMatchIn(text)
        if (isCash && rejectCash) {
            flags.add(SafetyFlag.CASH_PAYMENT)
            warnings.add("PAGO EN EFECTIVO 💵")
        }

        // 3. Check Multiple Stops
        val hasMultipleStops = multiStopRegex.containsMatchIn(text)
        if (hasMultipleStops && rejectMultipleStops) {
            flags.add(SafetyFlag.MULTIPLE_STOPS)
            warnings.add("MÚLTIPLES PARADAS 🛑")
        }

        // 4. Check Danger Zones (Quito)
        val normalizedText = normalize(text)
        val destinationText = extractDestinationText(text)
        val normalizedDestination = destinationText?.let { normalize(it) }

        var matchedZone: String? = null
        for (zone in dangerZones.sortedByDescending { it.length }) {
            val normalizedZone = normalize(zone)
            if (normalizedZone.isNotBlank()) {
                val pattern = Regex("\\b" + Regex.escape(normalizedZone) + "\\b")
                if (pattern.containsMatchIn(normalizedText)) {
                    matchedZone = zone
                    flags.add(SafetyFlag.DANGER_ZONE)
                    warnings.add("ZONA DE RIESGO: ${zone.uppercase(Locale.US)} ⚠️")
                    break
                }
            }
        }

        // 5. Check Favorable / High-Demand Return Destination Zones (⭐ Destinos Buenos)
        var matchedGoodZone: String? = null
        if (matchedZone == null) {
            val targetGoodText = normalizedDestination ?: normalizedText
            for (zone in goodZones.sortedByDescending { it.length }) {
                val normalizedZone = normalize(zone)
                if (normalizedZone.isNotBlank()) {
                    val pattern = Regex("\\b" + Regex.escape(normalizedZone) + "\\b")
                    if (pattern.containsMatchIn(targetGoodText)) {
                        matchedGoodZone = zone
                        break
                    }
                }
            }
        }

        // 6. Check Steep Mountain Incline Zones (⛰️ Pendientes de Quito para Groove 1.5L)
        var matchedMountainZone: String? = null
        for (zone in mountainZones.sortedByDescending { it.length }) {
            val normalizedZone = normalize(zone)
            if (normalizedZone.isNotBlank()) {
                val pattern = Regex("\\b" + Regex.escape(normalizedZone) + "\\b")
                if (pattern.containsMatchIn(normalizedText)) {
                    matchedMountainZone = zone
                    break
                }
            }
        }

        // 7. Check No-Return / Deadhead Trap Zones (🟠 Sectores Sin Retorno / Kilómetros Muertos)
        var matchedNoReturnZone: String? = null
        val targetNoReturnText = normalizedDestination ?: normalizedText
        for (zone in noReturnZones.sortedByDescending { it.length }) {
            val normalizedZone = normalize(zone)
            if (normalizedZone.isNotBlank()) {
                val pattern = Regex("\\b" + Regex.escape(normalizedZone) + "\\b")
                if (pattern.containsMatchIn(targetNoReturnText)) {
                    matchedNoReturnZone = zone
                    break
                }
            }
        }

        // 8. Check Exclusive Target Zone Mode (🎯 Modo Zona Exclusiva / Turbo+)
        var matchedExclusiveZone: String? = null
        var isOutsideExclusiveZone = false
        if (exclusiveZoneEnabled) {
            val targetExclusiveText = normalizedDestination ?: normalizedText
            for (zone in exclusiveZones.sortedByDescending { it.length }) {
                val normalizedZone = normalize(zone)
                if (normalizedZone.isNotBlank()) {
                    val pattern = Regex("\\b" + Regex.escape(normalizedZone) + "\\b")
                    if (pattern.containsMatchIn(targetExclusiveText)) {
                        matchedExclusiveZone = zone
                        break
                    }
                }
            }
            if (matchedExclusiveZone == null) {
                isOutsideExclusiveZone = true
                flags.add(SafetyFlag.OUTSIDE_EXCLUSIVE_ZONE)
                warnings.add("FUERA DE ZONA TURBO 🔵")
            }
        }

        val isSafe = flags.isEmpty()
        val warningMsg = if (warnings.isNotEmpty()) warnings.joinToString(" · ") else null
        val effectiveGoodZone = if (matchedZone != null || matchedNoReturnZone != null || isOutsideExclusiveZone) null else matchedGoodZone

        return SafetyEvaluation(
            isSafe = isSafe,
            flags = flags,
            warningMessage = warningMsg,
            detectedRating = detectedRating,
            detectedTripsCount = detectedTripsCount,
            isCash = isCash,
            hasMultipleStops = hasMultipleStops,
            matchedDangerZone = matchedZone,
            matchedGoodZone = effectiveGoodZone,
            matchedMountainZone = matchedMountainZone,
            matchedNoReturnZone = matchedNoReturnZone,
            matchedExclusiveZone = matchedExclusiveZone,
            isExclusiveZoneActive = exclusiveZoneEnabled,
            isOutsideExclusiveZone = isOutsideExclusiveZone
        )
    }

    fun withAdditionalZones(newZones: Collection<String>): SafetySecurityGuard {
        return SafetySecurityGuard(
            minPassengerRating = this.minPassengerRating,
            minPassengerTrips = this.minPassengerTrips,
            rejectCash = this.rejectCash,
            rejectMultipleStops = this.rejectMultipleStops,
            dangerZones = this.dangerZones + newZones.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotBlank() },
            goodZones = this.goodZones,
            mountainZones = this.mountainZones,
            noReturnZones = this.noReturnZones,
            exclusiveZoneEnabled = this.exclusiveZoneEnabled,
            exclusiveZones = this.exclusiveZones
        )
    }

    private fun normalize(str: String): String {
        return Normalizer.normalize(str, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[ \\t\\r\\n]+"), " ")
            .lowercase(Locale.ROOT)
            .trim()
    }

    companion object {
        const val DEFAULT_MIN_RATING = 4.80
        const val DEFAULT_MIN_TRIPS = 25

        val DEFAULT_QUITO_DANGER_ZONES = setOf(
            "san roque",
            "comite del pueblo",
            "la bota",
            "la argelia",
            "pisuli",
            "roldos",
            "jaime roldos",
            "carcelen bajo",
            "san jose de moran",
            "guamani",
            "la ferroviaria",
            "solanda",
            "la marin",
            "el tejar",
            "monjas",
            "san martin",
            "la ecuatoriana",
            "ecuatoriana",
            "chillogallo"
        )

        val DEFAULT_QUITO_GOOD_ZONES = setOf(
            "la carolina",
            "inaquito",
            "gonzalez suarez",
            "cumbaya",
            "el batan",
            "bellavista",
            "la mariscal",
            "plaza foch",
            "quicentro norte",
            "el bosque",
            "granda centeno",
            "monteserrin",
            "la tola",
            "la floresta",
            "floresta",
            "itchimbia",
            "ichimbia",
            "ponceano",
            "ponceano alto",
            "ponceano bajo",
            "carcelen",
            "carcelen alto",
            "condado shopping",
            "solca"
        )

        val DEFAULT_QUITO_NO_RETURN_ZONES = setOf(
            "aeropuerto",
            "tababela",
            "puembo",
            "pifo",
            "checa",
            "yaruqui",
            "el quinche",
            "quinche",
            "amaguana",
            "tambillo",
            "aloag",
            "machachi",
            "mitad del mundo",
            "calacali",
            "san antonio de pichincha",
            "valle de los chillos",
            "los chillos",
            "conocoto",
            "sangolqui",
            "san rafael",
            "tumbaco",
            "el tingo",
            "alangasi",
            "valle"
        )

        val DEFAULT_QUITO_MOUNTAIN_ZONES = setOf(
            "san juan",
            "el panecillo",
            "guapulo",
            "atucucho",
            "toctiuco",
            "nono",
            "lloa",
            "puengasi",
            "libertad",
            "san diego",
            "mena del hierro",
            "pichincha",
            "miraflores"
        )

        fun parseZones(input: String?): Set<String> {
            if (input.isNullOrBlank()) return DEFAULT_QUITO_DANGER_ZONES
            val parsed = input.split(',', '\n', ';')
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotBlank() }
                .toSet()
            return if (parsed.isEmpty()) DEFAULT_QUITO_DANGER_ZONES else parsed
        }

        fun parseGoodZones(input: String?): Set<String> {
            if (input.isNullOrBlank()) return DEFAULT_QUITO_GOOD_ZONES
            val parsed = input.split(',', '\n', ';')
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotBlank() }
                .toSet()
            return if (parsed.isEmpty()) DEFAULT_QUITO_GOOD_ZONES else parsed
        }

        fun parseMountainZones(input: String?): Set<String> {
            if (input.isNullOrBlank()) return DEFAULT_QUITO_MOUNTAIN_ZONES
            val parsed = input.split(',', '\n', ';')
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotBlank() }
                .toSet()
            return if (parsed.isEmpty()) DEFAULT_QUITO_MOUNTAIN_ZONES else parsed
        }

        fun parseNoReturnZones(input: String?): Set<String> {
            if (input.isNullOrBlank()) return DEFAULT_QUITO_NO_RETURN_ZONES
            val parsed = input.split(',', '\n', ';')
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotBlank() }
                .toSet()
            return if (parsed.isEmpty()) DEFAULT_QUITO_NO_RETURN_ZONES else parsed
        }

        val DEFAULT_QUITO_EXCLUSIVE_ZONES = setOf(
            "ponceano",
            "ponceano alto",
            "ponceano bajo",
            "carcelen",
            "carcelen alto",
            "cotocollao",
            "el condado",
            "condado",
            "condado shopping",
            "solca",
            "parque ingles",
            "bicentenario",
            "san isidro del inca",
            "la concepcion",
            "cochapamba",
            "el pinar",
            "el pinar alto",
            "pinar alto",
            "san carlos"
        )

        fun extractDestinationText(text: String): String? {
            val lines = text.lines().map { it.trim() }.filter { it.isNotBlank() }
            val nonAddressKeywords = listOf(
                "uber", "exclusivo", "tarjeta", "verificada", "identidad",
                "inicio de viaje", "estimado", "aceptar", "rechazar", "desafío",
                "radar", "solicitud", "conéctate", "ganancia", "viaje:", "viaje :"
            )

            // Look for explicit street address lines containing commas (e.g. "Bartolomé Sánchez, Ponceano", "Pichincha 2221, Llano Chico")
            val addressLines = lines.filter { line ->
                val lower = line.lowercase(Locale.ROOT)
                line.contains(',') &&
                !nonAddressKeywords.any { lower.contains(it) } &&
                !lower.startsWith("$") &&
                !lower.startsWith("★") &&
                !lower.startsWith("*")
            }

            // In Uber offers with two comma-delimited addresses, the first is ALWAYS pickup, the second is ALWAYS destination
            if (addressLines.size >= 2) {
                return addressLines.last()
            } else if (addressLines.size == 1) {
                val viajeIdx = text.indexOf("Viaje:", ignoreCase = true)
                val lineIdx = text.indexOf(addressLines[0])
                if (viajeIdx != -1 && lineIdx > viajeIdx) {
                    return addressLines[0]
                }
            }

            // Fallback 1: substring after Viaje:
            val viajeIdx = text.indexOf("Viaje:", ignoreCase = true)
            if (viajeIdx != -1) {
                return text.substring(viajeIdx + 6).trim()
            }
            val viajeNoColon = text.indexOf("Viaje :", ignoreCase = true)
            if (viajeNoColon != -1) {
                return text.substring(viajeNoColon + 7).trim()
            }
            val destinoRegex = Regex("""\b(?:destino|hacia|dropoff)\s*[:·-]?\s*""", RegexOption.IGNORE_CASE)
            val match = destinoRegex.find(text)
            if (match != null) {
                return text.substring(match.range.last + 1).trim()
            }
            return null
        }

        fun parseExclusiveZones(input: String?): Set<String> {
            if (input.isNullOrBlank()) return DEFAULT_QUITO_EXCLUSIVE_ZONES
            val parsed = input.split(',', '\n', ';')
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotBlank() }
                .toSet()
            return if (parsed.isEmpty()) DEFAULT_QUITO_EXCLUSIVE_ZONES else parsed
        }
    }
}

