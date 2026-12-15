package com.uberprofit.calculator.domain

/** Extracts the final paid amount from Uber's trip-completion screen OCR text. */
object CompletionPayParser {

    private val keywordPayRegex = Regex(
        """(?is)\b(?:ganaste|ganancia(?:s)?|cobro(?:\s+al\s+usuario|\s+en\s+efectivo)?|cobraste|pago(?:\s+total)?|total\s+a\s+recibir|tarifa\s+final|monto\s+(?:total|final))\b.{0,40}?(?:\$|US\$|USD)\s*([0-9]{1,3}(?:[.,][0-9]{1,2})?)"""
    )
    private val cashAmountRegex = Regex(
        """(?i)(?:\$|US\$|USD)\s*([0-9]{1,3}(?:[.,][0-9]{1,2})?)\s*(?:en\s+)?efectivo\b|\b([0-9]{1,3}(?:[.,][0-9]{1,2})?)\s*(?:en\s+)?efectivo\b"""
    )

    fun parse(text: String?): Double? {
        if (text.isNullOrBlank()) return null
        keywordPayRegex.find(text)?.groupValues?.getOrNull(1)?.let { return toAmount(it) }
        cashAmountRegex.find(text)?.let { match ->
            val raw = match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() }
                ?: match.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() }
            if (raw != null) return toAmount(raw)
        }
        return null
    }

    private fun toAmount(raw: String): Double? {
        return raw.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 }
    }
}
