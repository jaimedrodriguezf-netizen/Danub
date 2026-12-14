package com.uberprofit.calculator.data.export

import java.util.Locale

/**
 * One currency amount mentioned on a promo-related OCR line.
 *
 * The amount is an OCR mention estimate, not a verified payout, and callers must not sum
 * these values into an authoritative promo total.
 */
data class PromoOcrAmount(
    val rawText: String,
    val estimatedValue: Double?,
    val isEstimate: Boolean = true
)

/** One OCR line that mentions a promotion, bonus, incentive, surge recargo or challenge. */
data class PromoOcrMention(
    val rawLine: String,
    val keyword: String,
    val amounts: List<PromoOcrAmount>
)

/**
 * Conservative, deterministic extractor for OCR promo/bonus mentions.
 *
 * It only looks at the caller-supplied raw OCR text. It never queries storage and never sums
 * amounts: every mention keeps its own line and every currency amount stays an individual
 * estimate. Lines without a promo keyword are ignored even when they contain money (fare, unit
 * rate, tips, etc.).
 */
object PromoOcrExtractor {

    private val keywordRegex = Regex(
        """promo(?:ci[oóOÓ]n|cion)?|bonificaci[oóOÓ]n|bonificacion|bono|bonus|incentivo|""" +
            """desaf[iíIÍ][oóOÓ]|recompensa|recargo|surge|tarifa\s+de\s+inicio|""" +
            """inicio\s+de\s+viaje""",
        RegexOption.IGNORE_CASE
    )

    private val amountRegex = Regex(
        """(?:\+\s*)?(?:(?:USD|US\$|S/\.|\$)\s*)(\d+(?:[.,]\d+)*)""",
        RegexOption.IGNORE_CASE
    )

    fun extract(rawText: String?): List<PromoOcrMention> {
        if (rawText.isNullOrBlank()) return emptyList()

        val mentions = mutableListOf<PromoOcrMention>()
        rawText.replace("\r\n", "\n").replace('\r', '\n').lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach

            val keywordMatch = keywordRegex.find(line) ?: return@forEach
            val amounts = amountRegex.findAll(line).map { match ->
                PromoOcrAmount(
                    rawText = match.value.trim(),
                    estimatedValue = parseAmount(match.groupValues[1]),
                    isEstimate = true
                )
            }.toList()

            mentions += PromoOcrMention(
                rawLine = line,
                keyword = keywordMatch.value.lowercase(Locale.ROOT),
                amounts = amounts
            )
        }
        return mentions
    }

    private fun parseAmount(raw: String): Double? {
        val lastComma = raw.lastIndexOf(',')
        val lastDot = raw.lastIndexOf('.')
        val normalized = when {
            lastComma >= 0 && lastDot >= 0 -> {
                if (lastComma > lastDot) raw.replace(".", "").replace(',', '.')
                else raw.replace(",", "")
            }
            lastComma >= 0 -> raw.replace(',', '.')
            else -> raw
        }
        return normalized.toDoubleOrNull()?.takeIf { it.isFinite() }
    }
}
