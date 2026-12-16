package com.uberprofit.calculator.domain

class OfferCardAnchorValidator {

    private val actionButtonRegex = Regex(
        """\b(?:aceptar|me\s+interesa|accept|toca\s+para\s+aceptar|rechazar)\b""",
        RegexOption.IGNORE_CASE
    )

    private val vehicleCategoryRegex = Regex(
        """\b(?:uber|uberx|priority|flash|comfort|confort|moto|black|promo|entrega|exclusivo|uberxl|planet|green|rideshare)\b""",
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
        """\b(?:viaje|viajes|trip|recogida|pickup|destino|dropoff|estimad[oa]|seguridad|tarjeta|efectivo|exclusivo|parada|paradas|calificaci[oó]n|pasajero|solicitud|solicitudes|oferta|ofertas|carrera|carreras|pedido|pedidos)\b""",
        RegexOption.IGNORE_CASE
    )

    private val radarPhraseRegex = Regex("""\bradar\s+de\s+solicitud\s+de\s+viaje\b""", RegexOption.IGNORE_CASE)

    private val incomingRequestRegex = Regex(
        """\b(?:nueva\s+solicitud|nuevo\s+viaje|nueva\s+oferta|solicitud\s+de\s+viaje|oferta\s+de\s+viaje|nuevo\s+pedido|tienes\s+una\s+solicitud|solicitud\s+entrante|new\s+request|new\s+trip\s+request|trip\s+request)\b""",
        RegexOption.IGNORE_CASE
    )

    private val clockTimeRegex = Regex(
        """\b\d{1,2}:\d{2}\s*(?:a\.?\s?m\.?|p\.?\s?m\.?)\b""",
        RegexOption.IGNORE_CASE
    )

    private val priorityFeeRowRegex = Regex("""\btarifa\s+de\s+prioridad\b""", RegexOption.IGNORE_CASE)

    private val tripStructureRegex = Regex(
        """(?:\ba\s+\d+\s*(?:min|mins|minutos)\b|\bviaje\s*:|\bde\s+distancia\b|\b(?:recogida|pickup|destino|dropoff)\b|\b\d+\s*(?:min|mins|minutos)\s*\([^)]*\bkm\b)""",
        RegexOption.IGNORE_CASE
    )

    private val perKmRateRegex = Regex(
        """(?:[${'$'}€£¥]|USD|US${'$'}|S\/\.?|COP|MXN)\s*[0-9]+(?:[.,][0-9]+)?\s*/\s*(?:km|kms|mi|mis)\b""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Screens that are structurally not an Uber offer card: Danub's own analytics/update UI,
     * Android ANR dialogs, chat/AI apps, Waze-style navigation lists, and earnings history lists
     * whose header may be scrolled away but still show repeated trip rows with clock times.
     */
    private fun isNonOfferScreen(text: String): Boolean {
        val lower = text.lowercase()
        if (lower.contains("estás desconectado") || lower.contains("estas desconectado") ||
            (lower.contains("desconectado") && !actionButtonRegex.containsMatchIn(text))) {
            return true
        }
        if (lower.contains("danub no responde") ||
            (lower.contains("no responde") && lower.contains("esperar"))) {
            return true
        }
        if (lower.contains("historial de ganancias") || lower.contains("selector de fecha") ||
            (lower.contains("ganancias") && lower.contains("filtro") && lower.contains("característica")) ||
            lower.contains("billetera") && !actionButtonRegex.containsMatchIn(text)) {
            return true
        }
        if (lower.contains("auditoría de decisiones") || lower.contains("auditoria de decisiones") ||
            lower.contains("carreras trampa") ||
            lower.contains("top zonas rentables") ||
            lower.contains("tarifa mediana") ||
            lower.contains("asistente escaneando ofertas") ||
            lower.contains("bot activado")) {
            return true
        }
        if (lower.contains("próximos giros") || lower.contains("proximos giros") ||
            lower.contains("reportes por delante") ||
            lower.contains("ingreso túnel") || lower.contains("ingreso tunel")) {
            return true
        }
        if ((lower.contains("favoritos") && (lower.contains("archivados") || lower.contains("no leídos") || lower.contains("no leidos"))) ||
            lower.contains("herramientas utilizadas") ||
            lower.contains("+ mensaje")) {
            return true
        }
        // Earnings history row list without the visible header: several clock times or repeated
        // "Tarifa de prioridad" rows. A real offer card has one fare and no clock-time list.
        if (!actionButtonRegex.containsMatchIn(text) &&
            (clockTimeRegex.findAll(text).count() >= 2 || priorityFeeRowRegex.findAll(text).count() >= 2)) {
            return true
        }
        return false
    }

    // Regex to filter out map surge incentive bubbles (e.g. "+$1", "+$0.60", "+ $0.40")
    private val mapSurgeRegex = Regex(
        """\+\s*[${'$'}€£¥]\s*[0-9]+(?:[.,][0-9]{1,2})?"""
    )

    private val hudCompactChipsRegex = Regex(
        """\b[0-9]+(?:[.,][0-9]+)?k\s+[0-9]+m\b""",
        RegexOption.IGNORE_CASE
    )

    private val hourlyRateRegex = Regex(
        """(?:[${'$'}€£¥]|USD|US${'$'}|S\/\.?|COP|MXN)?\s*[0-9]+(?:[.,][0-9]+)?\s*\/\s*(?:h|hr|hrs|hora|horas)\b""",
        RegexOption.IGNORE_CASE
    )

    private val nonEstUnitRateRegex = Regex(
        """(?:(?:[${'$'}€£¥]|USD|US${'$'}|S\/\.?|COP|MXN)\s*[0-9]+(?:[.,][0-9]+)?|[0-9]+(?:[.,][0-9]+)?\s*(?:[${'$'}€£¥]|USD|US${'$'}|S\/\.?|COP|MXN))\s*\/\s*(?:km|kms|kmn|krm|mi|mis)(?!\s*(?:est\.?|\(estimado\)|estimado))""",
        RegexOption.IGNORE_CASE
    )

    private val trafficRangeRegex = Regex(
        """(?<![.,0-9$])(?:[a-zA-Z^~]\s*)?[0-9]{1,2}\s*[-–—]\s*[0-9]{1,2}\s*(?:min|mins|minutos|m)\b""",
        RegexOption.IGNORE_CASE
    )

    fun isOfferCardPresent(text: String): Boolean {
        if (text.isBlank()) return false
        if (isNonOfferScreen(text)) return false
        val lower = text.lowercase()

        // Reject map quest/challenge cards or idle searching screens without an explicit action button
        val isQuestOrChallenge = lower.contains("desafío") || lower.contains("desafio") ||
                                 lower.contains("adicionales por realizar") ||
                                 lower.contains("ganancia adicional") ||
                                 lower.contains("promoción") || lower.contains("promocion") ||
                                 lower.contains("ver detalles")
        val isIdleSearching = (lower.contains("buscando solicitud") || lower.contains("buscando viajes"))
        val isZeroRadar = (lower.contains("radar de solicitud de viaje 0") || lower.contains("radar de solicitud de viaje o"))
        if ((isQuestOrChallenge || isIdleSearching || isZeroRadar) && !actionButtonRegex.containsMatchIn(text)) {
            return false
        }

        // Clean out map surge bonuses, HUD compact/hourly chips, and map traffic ranges.
        // Preserve per-km rates in cleanText so legitimate rate-only offers remain valid.
        val cleanText = text
            .replace(mapSurgeRegex, " ")
            .replace(hudCompactChipsRegex, " ")
            .replace(hourlyRateRegex, " ")
            .replace(trafficRangeRegex, " ")

        val hasAction = actionButtonRegex.containsMatchIn(cleanText)
        val hasVehicle = vehicleCategoryRegex.containsMatchIn(cleanText)
        val hasDistance = distanceRegex.containsMatchIn(cleanText)
        val hasDuration = durationRegex.containsMatchIn(cleanText)
        val hasTripMetrics = hasDistance && hasDuration
        val hasCurrency = currencyRegex.containsMatchIn(cleanText)
        val hasTripKeyword = tripKeywordsRegex.containsMatchIn(cleanText)
        val hasIncoming = incomingRequestRegex.containsMatchIn(cleanText.replace(radarPhraseRegex, " "))

        val distanceCount = distanceRegex.findAll(cleanText).count()
        val durationCount = durationRegex.findAll(cleanText).count()
        val hasMultipleLegs = distanceCount >= 2 || durationCount >= 2

        // On radar screens without action/vehicle, require full trip metrics AND non-overlay currency (fare or Uber est.)
        if (radarPhraseRegex.containsMatchIn(text) && !hasAction && !hasVehicle) {
            val radarCleanText = cleanText.replace(nonEstUnitRateRegex, " ")
            return hasTripMetrics && currencyRegex.containsMatchIn(radarCleanText) && (hasTripKeyword || hasMultipleLegs)
        }

        // 1. Explicit action button ("Aceptar", "Me interesa") with at least one trip metric or vehicle category
        if (hasAction && (hasTripMetrics || hasVehicle || hasDistance || hasDuration)) {
            return true
        }

        // 2. Vehicle category combined with full trip metrics (distance and time) or currency + at least one metric
        if (hasVehicle && (hasTripMetrics || (hasCurrency && (hasDistance || hasDuration)))) {
            return true
        }

        // 3. Resilient OCR/Accessibility fallback: currency plus full trip metrics (distance and
        // duration) AND at least one piece of trip-card structure (labeled legs, estimated per-km
        // rate, or multiple legs). This keeps cropped cards working while rejecting unrelated
        // screens that merely mention a price and a distance/duration pair.
        if (hasCurrency && hasTripMetrics) {
            return tripStructureRegex.containsMatchIn(cleanText) ||
                perKmRateRegex.containsMatchIn(cleanText) ||
                hasMultipleLegs
        }

        // 4. Incoming trip notification banner / alert:
        // Explicit incoming request phrase ("Nueva solicitud", "Solicitud de viaje", etc.) + currency + at least one metric
        if (hasIncoming && hasCurrency && (hasDistance || hasDuration)) {
            return true
        }

        return false
    }

    fun isNotificationOffer(text: String): Boolean {
        if (text.isBlank() || isNonOfferScreen(text)) return false
        val hasCurrency = currencyRegex.containsMatchIn(text)
        val hasAnyMetric = distanceRegex.containsMatchIn(text) || durationRegex.containsMatchIn(text)
        val hasIncoming = incomingRequestRegex.containsMatchIn(text.replace(radarPhraseRegex, " "))
        val hasVehicle = vehicleCategoryRegex.containsMatchIn(text) || text.contains("Uber", ignoreCase = true)
        val isCompactBanner = text.trim().length <= 240 &&
            !actionButtonRegex.containsMatchIn(text) &&
            !tripStructureRegex.containsMatchIn(text)
        return hasCurrency && hasAnyMetric && (hasIncoming || (hasVehicle && isCompactBanner))
    }
}
