package com.uberprofit.calculator.domain.analytics

import java.util.Locale

/**
 * Extra bonus lines and stop count read from an Uber offer card's raw OCR text.
 * All values are parsed from what Uber printed on the card; nothing is inferred.
 */
data class OfferExtras(
    val turboPlus: Double = 0.0,
    val boostPlus: Double = 0.0,
    val tripStart: Double = 0.0,
    val otherIncluded: Double = 0.0,
    val stops: Int? = null,
    val hasUncountedStops: Boolean = false
) {
    val totalBonus: Double
        get() = turboPlus + boostPlus + tripStart + otherIncluded

    val hasBonus: Boolean
        get() = totalBonus > 0.0
}

object OfferExtrasParser {

    private const val AMOUNT = """([0-9lI|Oo][0-9lI|Oo.,]*)"""

    private val turboRegex = Regex(
        """(?:\+[ \t]*)?\$?[ \t]*$AMOUNT[ \t]*(?:Turbo|Tuurbo|Turbot)[ \t]*[+*]?[ \t]*incluid[oa]s?""",
        RegexOption.IGNORE_CASE
    )

    private val boostRegex = Regex(
        """(?:Boost[ \t]*\+?[ \t]*(?:de[ \t]*)?\$?[ \t]*$AMOUNT|(?:\+[ \t]*)?\$?[ \t]*$AMOUNT[ \t]*Boost[ \t]*\+?)""",
        RegexOption.IGNORE_CASE
    )

    private val tripStartRegex = Regex(
        """\+[ \t]*\$?[ \t]*$AMOUNT[ \t]*(?:incluido[ \t]+)?(?:para|por)[ \t]+inicio[ \t]+de(?:[ \t]+viaje)?""",
        RegexOption.IGNORE_CASE
    )

    private val otherIncludedRegex = Regex(
        """\+[ \t]*\$?[ \t]*$AMOUNT[ \t]*incluido\b(?!\s*(?:para|por)\s+inicio\s+de)""",
        RegexOption.IGNORE_CASE
    )

    private val stopsNumberFirstRegex = Regex(
        """\b([1-9]|[12][0-9])\s*(?:paradas?|destinos?|stops?)\b""",
        RegexOption.IGNORE_CASE
    )

    private val stopsNumberAfterRegex = Regex(
        """\b(?:paradas?|destinos?|stops?)\s*:?\s*([1-9]|[12][0-9])\b""",
        RegexOption.IGNORE_CASE
    )

    private val stopEntryRegex = Regex(
        """\bparada\s*(?:#\s*)?([1-9])\b""",
        RegexOption.IGNORE_CASE
    )

    private val uncountedStopsRegex = Regex(
        """\b(?:m[uú]ltiples|varias)\s+(?:paradas?|destinos?)\b|\b(?:paradas?|destinos?)\s+adicional(?:es)?\b|\bwith\s+stops?\b""",
        RegexOption.IGNORE_CASE
    )

    fun parse(rawText: String?): OfferExtras {
        if (rawText.isNullOrBlank()) return OfferExtras()

        val turbo = sumMatches(turboRegex, rawText) { it.groupValues[1] }
        val boost = sumMatches(boostRegex, rawText) { match ->
            match.groupValues[1].ifEmpty { match.groupValues[2] }
        }
        val tripStart = sumMatches(tripStartRegex, rawText) { it.groupValues[1] }
        val otherIncluded = sumMatches(otherIncludedRegex, rawText) { it.groupValues[1] }

        val stops = parseStops(rawText)
        val hasUncountedStops = stops == null && uncountedStopsRegex.containsMatchIn(rawText)

        return OfferExtras(
            turboPlus = turbo,
            boostPlus = boost,
            tripStart = tripStart,
            otherIncluded = otherIncluded,
            stops = stops,
            hasUncountedStops = hasUncountedStops
        )
    }

    /** Compact table cell: total on the first line and each component on the next. */
    fun formatCell(extras: OfferExtras): String {
        if (!extras.hasBonus) return "—"
        val parts = ArrayList<String>()
        if (extras.turboPlus > 0.0) parts.add("Turbo+ ${money(extras.turboPlus)}")
        if (extras.boostPlus > 0.0) parts.add("Boost+ ${money(extras.boostPlus)}")
        if (extras.tripStart > 0.0) parts.add("Inicio ${money(extras.tripStart)}")
        if (extras.otherIncluded > 0.0) parts.add("Extra ${money(extras.otherIncluded)}")
        return "+${money(extras.totalBonus)}\n${parts.joinToString(" · ")}"
    }

    fun formatStops(extras: OfferExtras): String = when {
        extras.stops != null -> extras.stops.toString()
        extras.hasUncountedStops -> "Sí"
        else -> "—"
    }

    private fun sumMatches(
        regex: Regex,
        text: String,
        amountSelector: (MatchResult) -> String
    ): Double {
        var total = 0.0
        var matches = 0
        for (match in regex.findAll(text)) {
            val value = parseOcrAmount(amountSelector(match)) ?: continue
            if (value > 0.0 && value <= 50.0) {
                total += value
                matches++
            }
        }
        return if (matches > 0) Math.round(total * 100.0) / 100.0 else 0.0
    }

    private fun parseStops(text: String): Int? {
        val explicit = stopsNumberFirstRegex.find(text)?.groupValues?.get(1)
        if (explicit != null) {
            return explicit.toIntOrNull()?.takeIf { it in 1..20 }
        }
        val labeled = stopEntryRegex.findAll(text)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .filter { it in 1..9 }
            .toList()
        if (labeled.isNotEmpty()) {
            return labeled.maxOrNull()
        }
        val after = stopsNumberAfterRegex.find(text)?.groupValues?.get(1)
        return after?.toIntOrNull()?.takeIf { it in 1..20 }
    }

    private fun parseOcrAmount(raw: String): Double? {
        val normalized = raw.trim()
            .replace(',', '.')
            .replace(Regex("""[lI|]"""), "1")
            .replace('O', '0')
            .replace('o', '0')
        return normalized.toDoubleOrNull()?.takeIf { it > 0.0 }
    }

    private fun money(value: Double): String = String.format(Locale.US, "$%.2f", value)
}
