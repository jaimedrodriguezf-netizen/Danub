package com.uberprofit.calculator.domain.analytics

import java.util.Locale

data class ParsedOfferAddress(
    val rawBlock: String,
    val primaryStreet: String? = null,
    val secondaryStreet: String? = null,
    val houseNumber: String? = null,
    val sector: String? = null,
    val zone: String? = null
)

data class OfferAddresses(
    val origin: ParsedOfferAddress? = null,
    val destination: ParsedOfferAddress? = null
)

/**
 * Splits an Uber offer OCR text into origin and destination blocks using the metric lines
 * ("A X min ... de distancia" and "Viaje: X min ...") as anchors. Both blocks are then
 * decomposed into primary street, secondary street, house number, sector and canonical zone.
 * Missing pieces stay null instead of being invented.
 */
object OfferAddressParser {

    private val pickupMetricsRegex = Regex(
        """^\s*(?:[aA]\s*[0-9lI]{1,3}\s*min|recogida\b).*?""",
        RegexOption.IGNORE_CASE
    )
    private val tripMetricsRegex = Regex(
        """\bviaje\s*:?\s*[0-9lI]{1,3}\s*min|^\s*viaje\s*:\s*[0-9]""",
        RegexOption.IGNORE_CASE
    )
    private val houseNumberRegex = Regex(
        """\b(?:[NSEO][eE]?\s*[0-9]+[A-Za-z]?(?:\s*-\s*[0-9]+[A-Za-z]?)?|[0-9]+-[0-9]+)\b""",
        RegexOption.IGNORE_CASE
    )
    private val connectorRegex = Regex(
        """\s+(?:y|e|esq\.?|esquina|entre)\s+""",
        RegexOption.IGNORE_CASE
    )

    /** True when the OCR text has both offer-card leg lines; chat/settings/map captures lack them. */
    fun hasStructuredLegs(rawText: String?): Boolean {
        if (rawText.isNullOrBlank()) return false
        val lines = rawText.lines()
        val hasPickup = lines.any { pickupMetricsRegex.containsMatchIn(it) }
        val hasTrip = lines.any { tripMetricsRegex.containsMatchIn(it) }
        return hasPickup && hasTrip
    }

    fun parse(rawText: String?): OfferAddresses {
        if (rawText.isNullOrBlank()) return OfferAddresses()
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return OfferAddresses()

        val tripIndex = lines.indexOfFirst { tripMetricsRegex.containsMatchIn(it) }
        val pickupIndex = lines.indexOfFirst { pickupMetricsRegex.containsMatchIn(it) }

        var originLines: List<String> = emptyList()
        var destinationLines: List<String> = emptyList()

        if (pickupIndex >= 0 && (tripIndex < 0 || pickupIndex < tripIndex)) {
            val endExclusive = if (tripIndex > pickupIndex) tripIndex else lines.size
            originLines = lines.subList(pickupIndex + 1, endExclusive)
        }
        if (tripIndex >= 0) {
            val endExclusive = (tripIndex + 1 until lines.size)
                .firstOrNull { isActionButtonLine(lines[it]) } ?: lines.size
            destinationLines = lines.subList(tripIndex + 1, endExclusive)
        } else {
            val genericTripIndex = lines.indexOfFirst { line ->
                val lower = QuitoZoneCatalog.normalize(line)
                lower.startsWith("viaje a ") || lower.startsWith("viaje:") || lower.startsWith("destino ")
            }
            if (genericTripIndex >= 0) {
                val line = lines[genericTripIndex]
                val remainder = line.replace(Regex("""(?i)^\s*(?:viaje\s+a|viaje\s*:?|destino)\s*"""), "")
                destinationLines = listOf(remainder) + lines.drop(genericTripIndex + 1)
            } else if (pickupIndex < 0) {
                // Free-form test/legacy text without leg lines: keep the whole text as destination.
                destinationLines = lines
            }
        }

        val origin = parseBlock(cleanBlockLines(originLines))
        val destination = parseBlock(cleanBlockLines(destinationLines))
        return OfferAddresses(origin = origin, destination = destination)
    }

    private fun cleanBlockLines(lines: List<String>): List<String> {
        return lines.map { it.trim() }.filter { line ->
            line.isNotEmpty() && !isNoiseLine(line) && !isActionButtonLine(line)
        }
    }

    private fun parseBlock(lines: List<String>): ParsedOfferAddress? {
        if (lines.isEmpty()) return null
        val rawBlock = lines.joinToString(" ").replace(Regex("""\s+"""), " ").trim()
        if (rawBlock.isBlank()) return null

        val commaParts = rawBlock.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
        val streetPart: String
        val sector: String?
        if (commaParts.size >= 2) {
            streetPart = commaParts.dropLast(1).joinToString(", ")
            sector = commaParts.last()
        } else if (lines.size >= 2 &&
            QuitoZoneCatalog.matchZone(lines.last()) != "Otras Zonas" &&
            QuitoZoneCatalog.matchZone(lines.dropLast(1).joinToString(" ")) == "Otras Zonas"
        ) {
            streetPart = lines.dropLast(1).joinToString(" ")
            sector = lines.last()
        } else {
            streetPart = rawBlock
            sector = null
        }

        val fullZone = QuitoZoneCatalog.matchZone(sector ?: rawBlock)
        val zone = if (fullZone == "Otras Zonas") QuitoZoneCatalog.matchZone(rawBlock) else fullZone
        val normalizedSector = sector?.takeIf { it.isNotBlank() } ?: zone.takeIf { it != "Otras Zonas" }

        val houseNumber = houseNumberRegex.find(streetPart)?.value?.replace(" ", "")
        val withoutNumber = if (houseNumber != null) {
            streetPart.replace(houseNumberRegex.find(streetPart)!!.value, " ")
        } else {
            streetPart
        }.replace(Regex("""\s+"""), " ").trim().trim(',', '.', ';', '-')

        val connector = connectorRegex.find(withoutNumber)
        val primaryRaw: String
        val secondaryRaw: String?
        if (connector != null) {
            primaryRaw = withoutNumber.substring(0, connector.range.first).trim()
            secondaryRaw = withoutNumber.substring(connector.range.last + 1)
                .replace(Regex("""(?i)\b(?:esq\.?|esquina)\b.*$"""), "")
                .trim()
                .trim(',', '.', ';', '-')
                .takeIf { it.isNotEmpty() }
        } else {
            primaryRaw = withoutNumber.replace(Regex("""(?i)\s+(?:esq\.?|esquina)\s*$"""), "").trim()
            secondaryRaw = null
        }
        val primary = primaryRaw.trim(',', '.', ';', '-').takeIf { it.isNotEmpty() }

        return ParsedOfferAddress(
            rawBlock = rawBlock,
            primaryStreet = primary,
            secondaryStreet = secondaryRaw,
            houseNumber = houseNumber,
            sector = normalizedSector,
            zone = zone
        )
    }

    private fun isActionButtonLine(line: String): Boolean {
        val lower = QuitoZoneCatalog.normalize(line)
        return lower.contains("me interesa") ||
            lower.startsWith("aceptar") ||
            lower.startsWith("rechazar") ||
            lower.startsWith("ignorar") ||
            lower.contains("no gracias")
    }

    private fun isNoiseLine(line: String): Boolean {
        val lower = QuitoZoneCatalog.normalize(line)
        return lower == "google" ||
            lower == "coogle" ||
            lower == "verificado" ||
            lower == "exclusivo" ||
            lower == "exclusiva" ||
            lower.contains("viaje largo") ||
            lower.contains("% incluido") ||
            lower.contains(" incluido") ||
            lower.contains(" de distancia") ||
            Regex("""^\s*(?:[${'$'}]|[0-9]+[.,][0-9]+/km|[0-9]+[.,][0-9]+/h).*""").containsMatchIn(line) ||
            Regex("""^\s*[0-9lI]{1,3}\s*min\b""", RegexOption.IGNORE_CASE).containsMatchIn(line) ||
            lower.contains("aceptar") ||
            lower.contains("solicitud de viaje") ||
            lower.contains("radar") ||
            lower.contains("destino")
    }
}
