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

enum class ZoneTier {
    COMMERCIAL_BARS, // Green 🟢: High rotation, commercial, dining, bars
    RESIDENTIAL,     // Orange 🟠: Residential, valley, slower return demand
    DANGER           // Red 🔴: Crime hazard, high risk
}

data class SafetyLockInfo(
    val isLocked: Boolean,
    val reasonCode: String? = null,
    val shortReason: String? = null,
    val pill1Text: String = "🔒\nROJO",
    val pill2Text: String = "🔒\nVETO",
    val pill3Text: String = "🔒\nBLOQ"
)

fun buildSafetyLockInfo(
    isSafe: Boolean,
    flags: List<SafetyFlag>,
    matchedDangerZone: String? = null,
    detectedRating: Double? = null,
    detectedTripsCount: Int? = null,
    isCash: Boolean = false,
    hasMultipleStops: Boolean = false,
    isOutsideExclusiveZone: Boolean = false
): SafetyLockInfo {
    if (isSafe && flags.isEmpty()) {
        return SafetyLockInfo(isLocked = false)
    }

    return when {
        matchedDangerZone != null || flags.contains(SafetyFlag.DANGER_ZONE) -> {
            val z = (matchedDangerZone ?: "PELIGRO").take(5).uppercase(Locale.US)
            SafetyLockInfo(
                isLocked = true,
                reasonCode = "DANGER_ZONE",
                shortReason = matchedDangerZone ?: "ZONA ROJA",
                pill1Text = "🔒\nZONA",
                pill2Text = "🔒\n$z",
                pill3Text = "🔒\nROJA"
            )
        }
        isCash || flags.contains(SafetyFlag.CASH_PAYMENT) -> {
            SafetyLockInfo(
                isLocked = true,
                reasonCode = "CASH_PAYMENT",
                shortReason = "EFECTIVO",
                pill1Text = "🔒\nEFEC",
                pill2Text = "🔒\nTIVO",
                pill3Text = "🔒\nBLOQ"
            )
        }
        detectedRating != null && flags.contains(SafetyFlag.LOW_RATING) -> {
            val ratingStr = String.format(Locale.US, "%.1f★", detectedRating)
            SafetyLockInfo(
                isLocked = true,
                reasonCode = "LOW_RATING",
                shortReason = ratingStr,
                pill1Text = "🔒\nNOTA",
                pill2Text = "🔒\n$ratingStr",
                pill3Text = "🔒\nBAJA"
            )
        }
        hasMultipleStops || flags.contains(SafetyFlag.MULTIPLE_STOPS) -> {
            SafetyLockInfo(
                isLocked = true,
                reasonCode = "MULTIPLE_STOPS",
                shortReason = "PARADAS",
                pill1Text = "🔒\nMULT",
                pill2Text = "🔒\nPARA",
                pill3Text = "🔒\nDAS"
            )
        }
        detectedTripsCount != null && flags.contains(SafetyFlag.LOW_TRIPS_COUNT) -> {
            SafetyLockInfo(
                isLocked = true,
                reasonCode = "LOW_TRIPS_COUNT",
                shortReason = "${detectedTripsCount}v",
                pill1Text = "🔒\nCUEN",
                pill2Text = "🔒\nNUEV",
                pill3Text = "🔒\n${detectedTripsCount}v"
            )
        }
        isOutsideExclusiveZone || flags.contains(SafetyFlag.OUTSIDE_EXCLUSIVE_ZONE) -> {
            SafetyLockInfo(
                isLocked = true,
                reasonCode = "OUTSIDE_EXCLUSIVE_ZONE",
                shortReason = "FUERA ZONA",
                pill1Text = "🔒\nFUER",
                pill2Text = "🔒\nZONA",
                pill3Text = "🔒\nTURB"
            )
        }
        else -> {
            SafetyLockInfo(
                isLocked = true,
                reasonCode = "UNKNOWN_RISK",
                shortReason = "INSEGURO",
                pill1Text = "🔒\nRIES",
                pill2Text = "🔒\nGO",
                pill3Text = "🔒\nBLOQ"
            )
        }
    }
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
    val matchedResidentialZone: String? = null,
    val matchedMountainZone: String? = null,
    val matchedNoReturnZone: String? = null,
    val matchedExclusiveZone: String? = null,
    val isExclusiveZoneActive: Boolean = false,
    val isOutsideExclusiveZone: Boolean = false,
    val isCiclopaseoCorridor: Boolean = false,
    val isGoodDestination: Boolean = matchedGoodZone != null && matchedNoReturnZone == null && matchedDangerZone == null,
    val isMountainTerrain: Boolean = matchedMountainZone != null,
    val isNoReturnZone: Boolean = matchedNoReturnZone != null,
    val zoneTier: ZoneTier = when {
        matchedDangerZone != null -> ZoneTier.DANGER
        matchedGoodZone != null && matchedNoReturnZone == null && !isOutsideExclusiveZone -> ZoneTier.COMMERCIAL_BARS
        else -> ZoneTier.RESIDENTIAL
    },
    val safetyLock: SafetyLockInfo = buildSafetyLockInfo(
        isSafe = isSafe,
        flags = flags,
        matchedDangerZone = matchedDangerZone,
        detectedRating = detectedRating,
        detectedTripsCount = detectedTripsCount,
        isCash = isCash,
        hasMultipleStops = hasMultipleStops,
        isOutsideExclusiveZone = isOutsideExclusiveZone
    )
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
    val residentialZones: Set<String> = DEFAULT_QUITO_RESIDENTIAL_ZONES,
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

    private val sortedDangerZones by lazy {
        dangerZones.map { it to normalize(it) }.filter { it.second.isNotBlank() }.sortedByDescending { it.second.length }
    }
    private val sortedGoodZones by lazy {
        goodZones.map { it to normalize(it) }.filter { it.second.isNotBlank() }.sortedByDescending { it.second.length }
    }
    private val sortedMountainZones by lazy {
        mountainZones.map { it to normalize(it) }.filter { it.second.isNotBlank() }.sortedByDescending { it.second.length }
    }
    private val sortedNoReturnZones by lazy {
        noReturnZones.map { it to normalize(it) }.filter { it.second.isNotBlank() }.sortedByDescending { it.second.length }
    }
    private val sortedExclusiveZones by lazy {
        exclusiveZones.map { it to normalize(it) }.filter { it.second.isNotBlank() }.sortedByDescending { it.second.length }
    }
    private val sortedResidentialZones by lazy {
        residentialZones.map { it to normalize(it) }.filter { it.second.isNotBlank() }.sortedByDescending { it.second.length }
    }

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
        val pickupText = extractPickupText(text)
        val normalizedDestination = destinationText?.let { normalize(it) }

        // Scope danger evaluation to the actual trip route (pickup + destination) if identified,
        // preventing background map POIs (e.g. "EL INCA" in Google Maps background) from triggering false danger locks.
        val targetDangerText = when {
            destinationText != null && pickupText != null -> normalize("$pickupText $destinationText")
            destinationText != null -> normalize(destinationText)
            pickupText != null -> normalize(pickupText)
            else -> normalizedText
        }

        var matchedZone: String? = null
        for ((original, normZone) in sortedDangerZones) {
            if (containsWord(targetDangerText, normZone)) {
                matchedZone = original
                flags.add(SafetyFlag.DANGER_ZONE)
                warnings.add("ZONA DE RIESGO: ${original.uppercase(Locale.US)} ⚠️")
                break
            }
        }

        // 5. Check Favorable / High-Demand Return Destination Zones (⭐ Destinos Buenos)
        var matchedGoodZone: String? = null
        if (matchedZone == null) {
            val targetGoodText = normalizedDestination ?: normalizedText
            for ((original, normZone) in sortedGoodZones) {
                if (containsWord(targetGoodText, normZone)) {
                    matchedGoodZone = original
                    break
                }
            }
        }

        // 6. Check Steep Mountain Incline Zones (⛰️ Pendientes de Quito para Groove 1.5L)
        var matchedMountainZone: String? = null
        for ((original, normZone) in sortedMountainZones) {
            if (containsWord(normalizedText, normZone)) {
                matchedMountainZone = original
                break
            }
        }

        // 7. Check No-Return / Deadhead Trap Zones (🟠 Sectores Sin Retorno / Kilómetros Muertos)
        var matchedNoReturnZone: String? = null
        val targetNoReturnText = normalizedDestination ?: normalizedText
        for ((original, normZone) in sortedNoReturnZones) {
            if (containsWord(targetNoReturnText, normZone)) {
                matchedNoReturnZone = original
                break
            }
        }

        // 8. Check Exclusive Target Zone Mode (🎯 Modo Zona Exclusiva / Turbo+)
        var matchedExclusiveZone: String? = null
        var isOutsideExclusiveZone = false
        if (exclusiveZoneEnabled) {
            val targetExclusiveText = normalizedDestination ?: normalizedText
            for ((original, normZone) in sortedExclusiveZones) {
                if (containsWord(targetExclusiveText, normZone)) {
                    matchedExclusiveZone = original
                    break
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

        // 8b. Check Residential Zone (🟠 Residencial / Demanda Moderada)
        var matchedResidentialZone: String? = null
        if (matchedZone == null && effectiveGoodZone == null) {
            val targetResText = normalizedDestination ?: normalizedText
            for ((original, normZone) in sortedResidentialZones) {
                if (containsWord(targetResText, normZone)) {
                    matchedResidentialZone = original
                    break
                }
            }
        }

        val zoneTier = when {
            matchedZone != null -> ZoneTier.DANGER
            effectiveGoodZone != null -> ZoneTier.COMMERCIAL_BARS
            else -> ZoneTier.RESIDENTIAL
        }

        val safetyLock = buildSafetyLockInfo(
            isSafe = isSafe,
            flags = flags,
            matchedDangerZone = matchedZone,
            detectedRating = detectedRating,
            detectedTripsCount = detectedTripsCount,
            isCash = isCash,
            hasMultipleStops = hasMultipleStops,
            isOutsideExclusiveZone = isOutsideExclusiveZone
        )

        val isCiclopaseo = QuitoCiclopaseoGuard.isCiclopaseoActive() && QuitoCiclopaseoGuard.touchesCiclopaseoCorridor(text)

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
            matchedResidentialZone = matchedResidentialZone,
            matchedMountainZone = matchedMountainZone,
            matchedNoReturnZone = matchedNoReturnZone,
            matchedExclusiveZone = matchedExclusiveZone,
            isExclusiveZoneActive = exclusiveZoneEnabled,
            isOutsideExclusiveZone = isOutsideExclusiveZone,
            isCiclopaseoCorridor = isCiclopaseo,
            zoneTier = zoneTier,
            safetyLock = safetyLock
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
            residentialZones = this.residentialZones,
            mountainZones = this.mountainZones,
            noReturnZones = this.noReturnZones,
            exclusiveZoneEnabled = this.exclusiveZoneEnabled,
            exclusiveZones = this.exclusiveZones
        )
    }

    private fun normalize(str: String): String {
        return Normalizer.normalize(str, Normalizer.Form.NFD)
            .replace(DIACRITICAL_MARKS_REGEX, "")
            .replace(WHITESPACE_REGEX, " ")
            .lowercase(Locale.ROOT)
            .trim()
    }

    companion object {
        private val DIACRITICAL_MARKS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
        private val WHITESPACE_REGEX = Regex("[ \\t\\r\\n]+")

        fun containsWord(text: String, word: String): Boolean {
            var startIndex = 0
            while (startIndex < text.length) {
                val index = text.indexOf(word, startIndex)
                if (index < 0) return false
                val startBoundary = index == 0 || !text[index - 1].isLetterOrDigit()
                val endIndex = index + word.length
                val endBoundary = endIndex == text.length || !text[endIndex].isLetterOrDigit()
                if (startBoundary && endBoundary) {
                    return true
                }
                startIndex = index + 1
            }
            return false
        }
        const val DEFAULT_MIN_RATING = 4.80
        const val DEFAULT_MIN_TRIPS = 25

        val DEFAULT_QUITO_DANGER_ZONES = setOf(
            "san roque",
            "comite del pueblo",
            "la bota",
            "la argelia",
            "oriente quiteno",
            "la lucha de los pobres",
            "pisuli",
            "roldos",
            "jaime roldos",
            "carcelen bajo",
            "san jose de moran",
            "guamani",
            "la ferroviaria",
            "la marin",
            "el tejar",
            "monjas",
            "san martin",
            "chimbacalle",
            "la ecuatoriana",
            "ecuatoriana",
            "martha bucaram",
            "chillogallo alto",
            "buenaventura",
            "la libertad",
            "cima de la libertad",
            "libertad",
            "san diego",
            "toctiuco",
            "la colmena",
            "el inca",
            "inca",
            "san isidro del inca",
            "puengasi",
            "puengasí",
            "cumbaya",
            "cumbayá",
            "valle",
            "el valle",
            "valles",
            "valle de los chillos"
        )

        val DEFAULT_QUITO_GOOD_ZONES = setOf(
            "la carolina",
            "inaquito",
            "iñaquito",
            "gonzalez suarez",
            "el batan",
            "batan",
            "bellavista",
            "la mariscal",
            "mariscal sucre",
            "plaza foch",
            "la floresta",
            "la pradera",
            "quicentro norte",
            "quicentro",
            "granda centeno",
            "monteserrin",
            "la tola",
            "itchimbia",
            "ichimbia",
            "la concepcion",
            "ponceano alto",
            "carcelen alto"
        )

        val DEFAULT_QUITO_RESIDENTIAL_ZONES = setOf(
            "solanda",
            "solanda baja",
            "chillogallo",
            "quitumbe",
            "turubamba",
            "san bartolo",
            "la magdalena",
            "magdalena",
            "el recreo",
            "villaflora",
            "el calzado",
            "la mena",
            "mena",
            "chilibulo",
            "ponceano",
            "ponceano bajo",
            "el bosque",
            "san carlos",
            "cotocollao",
            "carcelen",
            "la florida",
            "san juan",
            "cochapamba",
            "conocoto",
            "san rafael",
            "los chillos",
            "tumbaco"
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
            "alangasi"
        )

        val DEFAULT_QUITO_MOUNTAIN_ZONES = setOf(
            "san juan",
            "el panecillo",
            "guapulo",
            "atucucho",
            "toctiuco",
            "nono",
            "lloa",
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

        fun parseResidentialZones(input: String?): Set<String> {
            if (input.isNullOrBlank()) return DEFAULT_QUITO_RESIDENTIAL_ZONES
            val parsed = input.split(',', '\n', ';')
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotBlank() }
                .toSet()
            return if (parsed.isEmpty()) DEFAULT_QUITO_RESIDENTIAL_ZONES else parsed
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
            "la concepcion",
            "cochapamba",
            "el pinar",
            "el pinar alto",
            "pinar alto",
            "san carlos"
        )

        fun extractPickupText(text: String): String? {
            val lines = text.lines().map { it.trim() }.filter { it.isNotBlank() }
            val nonAddressKeywords = listOf(
                "uber", "exclusivo", "tarjeta", "verificada", "identidad",
                "inicio de viaje", "estimado", "aceptar", "rechazar", "desafío",
                "radar", "solicitud", "conéctate", "ganancia", "viaje:", "viaje :",
                "compatibilidad", "me interesa"
            )

            val addressLineIndices = lines.mapIndexedNotNull { idx, line ->
                val lower = line.lowercase(Locale.ROOT)
                val isAddress = line.contains(',') &&
                    !nonAddressKeywords.any { lower.contains(it) } &&
                    !lower.startsWith("$") &&
                    !lower.startsWith("★") &&
                    !lower.startsWith("*")
                if (isAddress) idx else null
            }

            if (addressLineIndices.isNotEmpty()) {
                val pickupIdx = if (addressLineIndices.size >= 2) {
                    addressLineIndices.first()
                } else {
                    val viajeIdx = text.indexOf("Viaje:", ignoreCase = true)
                    val lineIdx = text.indexOf(lines[addressLineIndices[0]])
                    if (viajeIdx == -1 || lineIdx < viajeIdx) addressLineIndices[0] else null
                }

                if (pickupIdx != null) {
                    val pickupLines = mutableListOf<String>()
                    for (i in pickupIdx until lines.size) {
                        val line = lines[i]
                        val lower = line.lowercase(Locale.ROOT)
                        if (pickupLines.isNotEmpty() && (lower.startsWith("viaje") || nonAddressKeywords.any { lower.contains(it) })) {
                            break
                        }
                        if (addressLineIndices.size >= 2 && i == addressLineIndices.last()) {
                            break
                        }
                        pickupLines.add(line)
                    }
                    return pickupLines.joinToString("\n")
                }
            }

            val pickupRegex = Regex("""\b[aA]\s*[0-9]+\s*min[^\n]*\n+([^\n]+)""", RegexOption.IGNORE_CASE)
            val pickupMatch = pickupRegex.find(text)
            if (pickupMatch != null) {
                val candidate = pickupMatch.groupValues[1].trim()
                if (!nonAddressKeywords.any { candidate.lowercase(Locale.ROOT).contains(it) }) {
                    return candidate
                }
            }

            return null
        }

        fun extractDestinationText(text: String): String? {
            val destinoRegex = Regex("""\b(?:destino|hacia|dropoff)\s*[:·-]?\s*([^\n]+)""", RegexOption.IGNORE_CASE)
            val destinoMatch = destinoRegex.find(text)
            if (destinoMatch != null) {
                return destinoMatch.groupValues[1].trim()
            }

            val lines = text.lines().map { it.trim() }.filter { it.isNotBlank() }
            val nonAddressKeywords = listOf(
                "uber", "exclusivo", "tarjeta", "verificada", "identidad",
                "inicio de viaje", "estimado", "aceptar", "rechazar", "desafío",
                "radar", "solicitud", "conéctate", "ganancia", "viaje:", "viaje :",
                "compatibilidad", "me interesa"
            )

            // Look for explicit street address lines containing commas (e.g. "Bartolomé Sánchez, Ponceano", "Pichincha 2221, Llano Chico")
            val addressLineIndices = lines.mapIndexedNotNull { idx, line ->
                val lower = line.lowercase(Locale.ROOT)
                val isAddress = line.contains(',') &&
                    !nonAddressKeywords.any { lower.contains(it) } &&
                    !lower.startsWith("$") &&
                    !lower.startsWith("★") &&
                    !lower.startsWith("*")
                if (isAddress) idx else null
            }

            if (addressLineIndices.isNotEmpty()) {
                val destIdx = if (addressLineIndices.size >= 2) {
                    addressLineIndices.last()
                } else {
                    val viajeIdx = text.indexOf("Viaje:", ignoreCase = true)
                    val lineIdx = text.indexOf(lines[addressLineIndices[0]])
                    if (viajeIdx != -1 && lineIdx > viajeIdx) addressLineIndices[0] else null
                }

                if (destIdx != null) {
                    val destLines = mutableListOf<String>()
                    for (i in destIdx until lines.size) {
                        val line = lines[i]
                        val lower = line.lowercase(Locale.ROOT)
                        if (destLines.isNotEmpty() && (nonAddressKeywords.any { lower == it || lower.startsWith(it) } || line.length <= 2)) {
                            break
                        }
                        destLines.add(line)
                    }
                    return destLines.joinToString("\n")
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

