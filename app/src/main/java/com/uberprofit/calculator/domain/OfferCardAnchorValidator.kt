package com.uberprofit.calculator.domain

class OfferCardAnchorValidator {

    private val actionButtonRegex = Regex(
        """\b(?:aceptar|me\s+interesa|accept|toca\s+para\s+aceptar|rechazar)\b""",
        RegexOption.IGNORE_CASE
    )

    private val vehicleCategoryRegex = Regex(
        """\b(?:uberx|priority|flash|comfort|confort|moto|black|promo|entrega|exclusivo)\b""",
        RegexOption.IGNORE_CASE
    )

    private val distanceRegex = Regex(
        """\b[0-9]+(?:[.,][0-9]+)?\s*(?:km|kms|mi|mis|millas|kilómetros)\b""",
        RegexOption.IGNORE_CASE
    )

    private val durationRegex = Regex(
        """\b[0-9]+\s*(?:min|mins|minutos|minutes|h|hr|hrs|hora|horas)\b""",
        RegexOption.IGNORE_CASE
    )

    private val currencyRegex = Regex(
        """(?:[${'$'}€£¥]|USD|US${'$'}|S\/\.?|COP|MXN)""",
        RegexOption.IGNORE_CASE
    )

    private val tripKeywordsRegex = Regex(
        """\b(?:viaje|trip|recogida|pickup|destino|dropoff|estimad[oa]|seguridad|tarjeta|efectivo|exclusivo|parada|paradas|calificaci[oó]n|pasajero)\b""",
        RegexOption.IGNORE_CASE
    )

    fun isOfferCardPresent(text: String): Boolean {
        if (text.isBlank()) return false

        val hasAction = actionButtonRegex.containsMatchIn(text)
        val hasVehicle = vehicleCategoryRegex.containsMatchIn(text)
        val hasDistance = distanceRegex.containsMatchIn(text)
        val hasDuration = durationRegex.containsMatchIn(text)
        val hasTripMetrics = hasDistance && hasDuration
        val hasCurrency = currencyRegex.containsMatchIn(text)
        val hasTripKeyword = tripKeywordsRegex.containsMatchIn(text)

        val distanceCount = distanceRegex.findAll(text).count()
        val durationCount = durationRegex.findAll(text).count()
        val hasMultipleLegs = distanceCount >= 2 || durationCount >= 2

        // 1. Explicit action button ("Aceptar", "Me interesa") with at least one trip metric or vehicle category
        if (hasAction && (hasTripMetrics || hasVehicle || hasDistance || hasDuration)) {
            return true
        }

        // 2. Vehicle category combined with full trip metrics (distance and time)
        if (hasVehicle && hasTripMetrics) {
            return true
        }

        // 3. Resilient OCR/Accessibility fallback: Currency + full trip metrics + trip keywords or multiple legs
        // (handles real-world cards where "Aceptar" or "UberX" badge wasn't captured due to OCR crop, dark theme or contrast)
        if (hasCurrency && hasTripMetrics && (hasTripKeyword || hasMultipleLegs)) {
            return true
        }

        return false
    }
}
