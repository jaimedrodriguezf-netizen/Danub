package com.uberprofit.calculator.service

import java.util.Locale

/**
 * Selects the OCR lines that belong to the Uber offer card, from its vehicle/price header
 * through its action button. This keeps map POIs above and below the card out of the border
 * bounds calculation.
 */
object OfferCardLinePolicy {

    private val priceRegex = Regex("""^(?:\$|US\$|USD)?\s*[0-9]+[.,][0-9]{2}""", RegexOption.IGNORE_CASE)

    private val vehicleTokens = listOf(
        "uber", "comfort", "confort", "flash", "moto", "black", "exclusivo",
        "exclusiva", "priority", "promo", "entrega"
    )

    fun isHeaderLine(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        val lower = trimmed.lowercase(Locale.US)
        if (lower.contains("/km") || lower.contains("/krm") || lower.contains("/h")) return false
        val hasVehicle = vehicleTokens.any { lower.contains(it) }
        val hasPrice = trimmed.startsWith("$") || trimmed.startsWith("US$") ||
            trimmed.startsWith("USD") || priceRegex.containsMatchIn(trimmed)
        return hasVehicle || hasPrice
    }

    fun isActionLine(text: String): Boolean {
        val lower = text.trim().lowercase(Locale.US)
        if (lower.isEmpty()) return false
        return lower.contains("me interesa") ||
            lower.startsWith("aceptar") ||
            lower.startsWith("rechazar") ||
            lower.contains("ignorar") ||
            lower.contains("no gracias")
    }

    /** Inclusive line range for the offer card, or null when there are no OCR lines. */
    fun cardLineRange(texts: List<String>): IntRange? {
        if (texts.isEmpty()) return null
        val header = texts.indexOfFirst { isHeaderLine(it) }
        val start = if (header >= 0) header else 0
        val action = texts.indexOfLast { isActionLine(it) }
        val end = if (action >= start) action else texts.lastIndex
        return start..end
    }
}
