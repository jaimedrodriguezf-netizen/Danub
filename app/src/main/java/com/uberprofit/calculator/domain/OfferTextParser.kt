package com.uberprofit.calculator.domain

import kotlin.math.roundToInt

class OfferTextParser {

    // Supported currency prefixes and suffixes (word boundaries prevent Spanish words like 'El', 'del' matching 'L')
    private val currencyPrefixPattern = """(?:[${'$'}€£¥₡₲]|\b(?:USD|PEN|COL|MXN|MEX|CLP|ARS|BOB|VES|CRC|PYG|DOP|GTQ|HNL|NIO|BRL)\b|\b(?:US${'$'}|U${'$'}S|S\/\.?|COP${'$'}|MX${'$'}|CL${'$'}|AR${'$'}|Bs\.?|RD${'$'}|Q\.|L\.|C${'$'}|R${'$'}))"""

    // Regex to strip driver daily earnings, balance, and stats shown in the top header
    private val topBarStatsRegex = Regex(
        """(?:hoy\b|today\b|ganancias?\s+de\s+hoy|saldo|balance|billetera|wallet|esta\s+semana)\s*:?\s*(?:[${'$'}€£¥]|USD|US${'$'}|S\/\.?|PEN|COP${'$'}?|MXN|ARS|Bs\.?)?\s*[0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?|""" +
        """(?:[${'$'}€£¥]|USD|US${'$'}|S\/\.?|PEN|COP${'$'}?|MXN|ARS|Bs\.?)?\s*[0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?\s*(?:hoy\b|today\b|en\s+el\s+d[íi]a)|""" +
        """(?:tiempo\s+conectado|tiempo\s+en\s+l[íi]nea|en\s+l[íi]nea)\s*:?\s*[0-9]+\s*(?:h|hr|hrs|min|horas?)|""" +
        """[0-9]+\s*viajes?\s*(?:hoy|completados?)""",
        RegexOption.IGNORE_CASE
    )

    // Regex to strip quest/challenge promo cards and points (e.g. "Desafío", "$31 adicionales por realizar 60 soli...", "30/60", "1010 puntos")
    private val questChallengeRegex = Regex(
        """\b(?:desaf[íi]o|adicionales\s+por\s+realizar|nivel\s+diamante|nivel\s+platino|nivel\s+oro|socio\s+de\s+la\s+app)\b[^\n]*|""" +
        """\b[0-9]+\/[0-9]+\s*(?:solicitudes?|viajes?)?\b|""" +
        """\b[0-9]+\s*puntos\b|""" +
        """\b[${'$'}€£¥]\s*[0-9]+(?:\.[0-9]+)?\s*adicionales?\b[^\n]*""",
        RegexOption.IGNORE_CASE
    )

    // Regex for pay with explicit currency indicators (restricted to horizontal whitespace to avoid newline bridging)
    private val explicitPayRegex = Regex(
        """(?:$currencyPrefixPattern[ \t]*([0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?|[0-9]+(?:[.,][0-9]{1,2})?))|""" +
        """([0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?|[0-9]+(?:[.,][0-9]{1,2})?)[ \t]*(?:$currencyPrefixPattern)""",
        RegexOption.IGNORE_CASE
    )

    // Regex for contextual pay (e.g., "Tarifa estimada 15.50", "Gana 12.00", "Total: 18.00")
    // Enforces word boundary and rejects numbers followed by duration or distance units so ") Total: 24 min (4.3 km)" is not parsed as $24.0 pay
    private val contextualPayRegex = Regex(
        """(?:tarifa(?:\s+estimada|\s+total)?|fare|gana(?:ncia)?(?:\s+estimada)?|ganarás|precio|pago(?:\s+estimado)?|total|estimad[oa]|est\.?|monto|cobro|ingreso|valor)\s*:?[ \t]*(?:$currencyPrefixPattern[ \t]*)?([0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?|[0-9]+(?:[.,][0-9]{1,2})?)\b(?![\t ]*(?:min|mins|minutos|minutes|h|hr|hrs|hora|horas|km|kms|mi|mis|miles|millas|m\b|metros?))""",
        RegexOption.IGNORE_CASE
    )

    // Unified regex for distance in km, miles, and meters in natural order of appearance
    private val unifiedDistanceRegex = Regex(
        """\b([0-9]+(?:[.,][0-9]+)?)\s*(km|kms|kilometers|kilómetros|mi|mis|miles|millas|metros?|mts?|m)\b(?!in)""",
        RegexOption.IGNORE_CASE
    )

    // Unified regex for duration matching hours+minutes or minutes alone without double counting
    // Uses negative lookbehind (?<![a-zA-Z0-9.,$]) to prevent matching Ecuadorian street nomenclature (e.g. E2H, Oe4) or currency cents (.17) as hours
    // Allows optional Spanish preposition 'A' for pickup times like 'A3 min' or 'A 3 min'
    private val unifiedDurationRegex = Regex(
        """(?:(?<![a-zA-Z0-9.,$])([0-9]+)\s*(?:h|hr|hrs|hora|horas)\b(?:\s*([0-9]+)\s*(?:min|mins|minutos|minutes)\b)?)|""" +
        """(?:(?:\b|[aA])([0-9]+)\s*(?:min|mins|minutos|minutes)\b)""",
        RegexOption.IGNORE_CASE
    )

    // Regex to strip our own floating HUD overlay card text so it never creates a feedback loop
    private val hudSignatureRegex = Regex(
        """\b(?:OFERTA DETECTADA|EN ESPERA|DESCONECTADO)\b[^\n]*|""" +
        """\bEN LÍNEA\s*-\s*Buscando[^\n]*|""" +
        """\bGanancia:\s*[+-]?\$?[0-9]+[^\n]*|""" +
        """\bNeto:\s*\$?[0-9.]+[^\n]*|""" +
        """\bRitmo:\s*\$?[0-9.]+[^\n]*|""" +
        """\b[+-]?\$?[0-9.]+\s*\([0-9]+%\)[^\n]*|""" +
        """(?:[${'$'}€£¥]|USD)?\s*[0-9]+(?:[.,][0-9]{1,2})?\s*tarifa\b[^\n]*|""" +
        """\btarifa\s*[:·-]?\s*(?:[${'$'}€£¥]|USD)?\s*[0-9]+(?:[.,][0-9]{1,2})?[^\n]*|""" +
        """\bRecorrido:[^\n]*|""" +
        """\b(?:ACEPTAR|RECHAZAR|EVALUAR)\s*(?:🟢|🔴|🟡|⚪)?\s*\((?:EXCELENTE|BUENO|REGULAR|PÉRDIDA|INSEGURO)\)[^\n]*|""" +
        """\b(?:OFERTA|VENTANA|ASISTENTE)\s*(?:OCR|ACC|PANTALLA|NOTIF)\b[^\n]*|""" +
        """\bZONA\s+DE\s+RIESGO\b[^\n]*|""" +
        """\bAsistente listo\b[^\n]*|""" +
        """\bMonitoreando solicitudes\b[^\n]*""",
        RegexOption.IGNORE_CASE
    )

    // Regex to ignore unit rates like "$0.22/km" or "$15/h" so they are never confused with total trip pay
    private val unitRateRegex = Regex(
        """(?:$currencyPrefixPattern\s*[0-9]+(?:[.,][0-9]+)?|[0-9]+(?:[.,][0-9]+)?\s*$currencyPrefixPattern)\s*\/\s*(?:km|kms|kmn|mi|mis|h|hr|hrs|hora|horas)""",
        RegexOption.IGNORE_CASE
    )

    // Regex for system status bar (clock times, VPN, battery % and charging indicators)
    private val statusBarRegex = Regex(
        """\b[0-9]{1,2}:[0-9]{2}(?:\s*(?:am|pm))?\b|""" +
        """\b(?:VPN|LTE|5G|4G|3G|VoLTE|WiFi|HSPA\+?)[ \t]*(?:$currencyPrefixPattern[ \t]*)?[0-9]{1,3}\b|""" +
        """\b(?:$currencyPrefixPattern[ \t]*)?[0-9]{1,3}[ \t]*%\b|""" +
        """\b(?:bater[íi]a|battery)[ \t]*:?[ \t]*[0-9]{1,3}[ \t]*%?\b""",
        RegexOption.IGNORE_CASE
    )

    // Regex for rating or stars including optional trip count (to avoid confusing with pay/distances)
    // Matches: "★ 4.82 (69)", "★ 5.00 (3)", "4.92 ★", "rating 4.85", "* 4.93 (110)"
    // Uses horizontal whitespace [ \t]* to prevent bridging across newlines and eating fares
    private val ratingRegex = Regex(
        """(?:[★⭐*]|rating)[ \t]*([0-9]+[.,][0-9]+)(?:[ \t]*\([0-9]+\))?|([0-9]+[.,][0-9]+)[ \t]*(?:[★⭐*]|estrellas?)(?:[ \t]*\([0-9]+\))?""",
        RegexOption.IGNORE_CASE
    )

    // Regex for standalone parenthetical trip counts that may be orphaned by OCR from rating blocks
    // Matches: "(69)", "(3)", "(142)" — only bare numbers in parentheses
    private val ratingTripCountRegex = Regex(
        """\(\s*[0-9]{1,4}\s*\)"""
    )

    // Regex for countdown timer seconds (to avoid confusing with numbers)
    private val secondsRegex = Regex(
        """\b[0-9]+\s*(?:s|seg|segs|segundos|seconds)\b""",
        RegexOption.IGNORE_CASE
    )

    // Regex for street addresses, Ecuadorian municipal nomenclature (Oe2-113, S37-110, S35 835)
    // and misread dollar signs on street codes like "$37-110"
    private val addressRegex = Regex(
        """(?:(?:av|avenida|calle|pasaje|pje|autopista|jr|jirón|carrera|cra|diagonal|diag|transversal)\b[^\n,·]*)|""" +
        """(?:[#$§]?[NSEoeOE]{1,2}\s*[0-9]+[a-zA-Z]?(?:\s*[-#]\s*[0-9]+)?\b)|""" +
        """(?:\b[0-9]+-[0-9]+\b)|""" +
        """(?:\b[${'$'}€£¥]\s*[0-9]+-[0-9]+\b)""",
        RegexOption.IGNORE_CASE
    )

    // Regex to extract unit rate numbers like "$0.39/km" or "0.29$/km" before stripping
    private val unitRateExtractionRegex = Regex(
        """(?:$currencyPrefixPattern\s*([0-9]+(?:[.,][0-9]+)?)|([0-9]+(?:[.,][0-9]+)?)\s*$currencyPrefixPattern)\s*\/\s*(?:km|kms|kmn|mi|mis)""",
        RegexOption.IGNORE_CASE
    )

    // Regex for new Uber summary line at top: e.g. "22 min 9.2 km • $0.22/km est.", "21 min • 7.0 km• $0.31/kmn est."
    private val uberSummaryLineRegex = Regex(
        """(?:(?<![a-zA-Z0-9.,$])([0-9]+)\s*(?:h|hr|hrs|hora|horas)\b(?:\s*([0-9]+)\s*(?:min|mins|minutos)\b)?|(?:\b|[aA])([0-9]+)\s*(?:min|mins|minutos)\b)\s*[•·-]?\s*([0-9]+(?:[.,][0-9]+)?)\s*(?:km|kms)\s*[•·-]?\s*(?:$currencyPrefixPattern[ \t]*)?[0-9]+(?:[.,][0-9]+)?\s*\/\s*(?:km|kms|kmn|mi)\s*est\.?""",
        RegexOption.IGNORE_CASE
    )

    // Regex to identify additive surge/bonus lines like "+$0.34 por inicio de viaje" or "+$1.10"
    private val surgeBonusRegex = Regex(
        """(?:\+\s*(?:$currencyPrefixPattern\s*)?[0-9]+(?:[.,][0-9]+)?(?:\s*(?:por\s+[^\n·]+|incentivo|tarifa\s+de\s+inicio|extra|incluido))?)|""" +
        """(?:\b[0-9]+(?:[.,][0-9]{1,2})?\s*Turbo\+\s*incluido\b)|""" +
        """(?:\bTurbo\+\s*incluido\b)""",
        RegexOption.IGNORE_CASE
    )

    fun parse(text: String): OfferData {
        // Strip out our own floating HUD overlay text first so it never creates a self-detection loop
        var cleanedText = text.replace(hudSignatureRegex, " ")

        // Strip out driver daily earnings, balance, and stats so they never contaminate trip calculations
        cleanedText = cleanedText.replace(topBarStatsRegex, " ")

        // Strip out quest/challenge promo cards (e.g. Desafío $31 por 60 viajes)
        cleanedText = cleanedText.replace(questChallengeRegex, " ")

        // Strip out background map traffic range bubbles and ETA surge chips:
        // e.g. "a 1-18 min", "G1-6 min", "1-10 min", "1-6 min", "^ 1-9 min", "a 1-7min", "1-12 min"
        // Uses negative lookbehind (?<![.,0-9$]) so standard hyphenated formats like "$18.50 - 25 min" are never touched
        cleanedText = cleanedText.replace(trafficRangeRegex, " ")

        // Strip out system status bar (clock, battery, VPN, etc.)
        cleanedText = cleanedText.replace(statusBarRegex, " ")

        // Normalize OCR artifacts right after currency symbols:
        // 1. Multi-digit currency with 'l', 'I', '|', or 'i': e.g. "$1l.88" -> "$ 11.88", "$2l.50" -> "$ 21.50"
        cleanedText = cleanedText.replace(currencyMultiDigitL1, "$1 $21")
        cleanedText = cleanedText.replace(currencyMultiDigitL2, "$1 1$2")
        cleanedText = cleanedText.replace(currencyMultiDigitL3, "$1 11")

        // 2. Single-digit currency with 'l', 'I', '|', or 'i': e.g. "$l.77" -> "$ 1.77", "$|.89" -> "$ 1.89"
        cleanedText = cleanedText.replace(currencySingleDigitL, " 1")

        // 3. Missing leading digit before decimal after currency: e.g. "$.89" -> "$ 1.89"
        cleanedText = cleanedText.replace(currencyMissingLeadingDigit, "$1 1.$2")

        // 3. Digit '1' misrecognized as 'l' or 'I' after preposition 'A' in pickup duration:
        // e.g. "Almin", "Al min", "A l min", "A I min" -> "A 1 min"
        cleanedText = cleanedText.replace(pickupDurationL1, "A 1 ")
        cleanedText = cleanedText.replace(pickupDurationA, "A $1 ")

        // Digit '1' misrecognized as 'l', 'I', '|', or '!' before hours:
        // e.g. "Viaje:l h", "Viaje: l h", "l h", "I h", "| h", "lh" -> "1 h"
        cleanedText = cleanedText.replace(hourL, "1 ")
        cleanedText = cleanedText.replace(hourNumber, "$1 ")

        // Multi-digit numbers with misrecognized '1' before duration units:
        // e.g. "1l min" -> "11 min", "2l min" -> "21 min", "ll min" -> "11 min", "l5 min" -> "15 min"
        cleanedText = cleanedText.replace(durationNumberL1, "$11")
        cleanedText = cleanedText.replace(durationNumberL2, "1$1")
        cleanedText = cleanedText.replace(durationNumberL3, "11")

        // 4. Trailing OCR characters on numbers before distance/duration units:
        // e.g. "21,1l km" -> "21.1 km", "5,6l km" -> "5.6 km"
        cleanedText = cleanedText.replace(distanceTrailingL1, "$1")
        // e.g. "21,l km" -> "21.1 km", "5,l km" -> "5.1 km"
        cleanedText = cleanedText.replace(distanceTrailingL2, "$1.1")
        // e.g. "l.5 km" -> "1.5 km"
        cleanedText = cleanedText.replace(distanceLeadingL, "1.$1")

        // 5. Normalizaciones avanzadas de caracteres (enderezado estilo DrvBot):
        // 5.1 OCR confusiones de unidades: "kmn", "kmr", "kn" -> "km"
        cleanedText = cleanedText.replace(misreadKmUnitRegex, "$1 km")
        // 5.2 OCR confusiones de minutos: "nlin", "mln", "minutos" dañados -> "min"
        cleanedText = cleanedText.replace(misreadMinUnitRegex, "$1 min")
        // 5.3 Ceros leídos como 'o' o 'O' entre dígitos en distancias/duraciones (e.g. "1o min" -> "10 min", "2o.5 km" -> "20.5 km")
        cleanedText = cleanedText.replace(ocrLetterOAsZeroLeading, "${'$'}10")
        cleanedText = cleanedText.replace(ocrLetterOAsZeroTrailing, "0${'$'}1")

        // Extract estimated unit rate ($0.39/km) before stripping, useful for fallback pay recovery
        val unitRateMatch = unitRateExtractionRegex.find(cleanedText)
        val estimatedRatePerKm = unitRateMatch?.let { match ->
            val raw = match.groupValues[1].ifEmpty { match.groupValues[2] }
            parseAmount(raw)
        }

        // Text without unit rates, surge bonuses, rating blocks, and addresses for safe pay extraction
        val paySearchText = cleanedText
            .replace(unitRateRegex, " ")
            .replace(surgeBonusRegex, " ")
            .replace(ratingRegex, " ")
            .replace(ratingTripCountRegex, " ")
            .replace(addressRegex, " ")

        // 1. Extract explicit currency pay (e.g. "$ 14.50", "S/. 18.20") - most authoritative
        val explicitPayValues = explicitPayRegex.findAll(paySearchText).mapNotNull { match ->
            val rawNum = match.groupValues[1].ifEmpty { match.groupValues[2] }
            parseAmount(rawNum)
        }.filter { it > 0.0 }.toList()

        // 2. Extract contextual pay (e.g. "Tarifa estimada 15.50", "Gana 12.00") when currency symbol was missing in OCR
        val contextualPayValues = contextualPayRegex.findAll(paySearchText).mapNotNull { match ->
            parseAmount(match.groupValues[1])
        }.filter { it > 0.0 }.toList()

        var pay = if (explicitPayValues.isNotEmpty()) {
            explicitPayValues.first()
        } else if (contextualPayValues.isNotEmpty()) {
            contextualPayValues.first()
        } else {
            0.0
        }

        // 3. Extract distances in text order
        val allDistances = unifiedDistanceRegex.findAll(cleanedText).mapNotNull { match ->
            val numStr = match.groupValues[1].replace(',', '.')
            val num = numStr.toDoubleOrNull() ?: return@mapNotNull null
            val unit = match.groupValues[2].lowercase()
            when {
                unit.startsWith("mi") -> num * 1.60934
                unit in listOf("m", "mt", "mts", "metro", "metros") -> if (num >= 15.0) num / 1000.0 else num
                else -> num
            }
        }.toList()

        // Deduplicate consecutive identical distances (e.g. from repeated view renderings [5.2, 5.2] -> [5.2])
        val distinctDistances = ArrayList<Double>()
        for (d in allDistances) {
            if (distinctDistances.isEmpty() || Math.abs(distinctDistances.last() - d) > 0.05) {
                distinctDistances.add(d)
            }
        }

        // 4. Extract durations in text order
        val allDurations = unifiedDurationRegex.findAll(cleanedText).mapNotNull { match ->
            if (match.groupValues[1].isNotEmpty()) {
                val hours = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                val mins = match.groupValues[2].toIntOrNull() ?: 0
                if (hours > 8) return@mapNotNull null
                hours * 60 + mins
            } else if (match.groupValues[3].isNotEmpty()) {
                match.groupValues[3].toIntOrNull()
            } else {
                null
            }
        }.toList()

        // Deduplicate consecutive identical durations (e.g. [14, 14] -> [14])
        // BUT preserve two equal durations when there are distinct legs/distances (e.g. 7 min (1.9km) + 7 min (1.4km))
        val distinctDurations = ArrayList<Int>()
        if (allDurations.size == 2 && distinctDistances.size >= 2) {
            distinctDurations.addAll(allDurations)
        } else {
            for (t in allDurations) {
                if (distinctDurations.isEmpty() || Math.abs(distinctDurations.last() - t) > 0) {
                    distinctDurations.add(t)
                }
            }
        }

        // Sanitize distances for OCR missing decimal point errors (e.g. 19.0 km in 7 min -> 1.9 km)
        val sanitizedDistances = sanitizeDistances(distinctDistances, distinctDurations, pay, estimatedRatePerKm)

        var pickupDistance = 0.0
        var tripDistance = 0.0

        if (sanitizedDistances.size >= 3) {
            val d0 = sanitizedDistances[0]
            val d1 = sanitizedDistances[1]
            val d2 = sanitizedDistances[2]
            when {
                // Case A: Total is first (New Uber interface layout: d0 ≈ d1 + d2)
                Math.abs((d1 + d2) - d0) < 0.35 -> {
                    val tripMatch = tripLegPrefixRegex.find(cleanedText)?.range?.first ?: -1
                    val pickupMatch = pickupLegPrefixRegex.find(cleanedText)?.range?.first ?: -1
                    if (tripMatch in 0 until pickupMatch) {
                        tripDistance = d1
                        pickupDistance = d2
                    } else {
                        pickupDistance = d1
                        tripDistance = d2
                    }
                }
                // Case B: Total is last (Classic Uber interface layout: d2 ≈ d0 + d1)
                Math.abs((d0 + d1) - d2) < 0.35 -> {
                    pickupDistance = d0
                    tripDistance = d1
                }
                else -> {
                    pickupDistance = d0
                    tripDistance = sanitizedDistances.drop(1).sum()
                }
            }
        } else if (sanitizedDistances.size == 2) {
            val d0 = sanitizedDistances[0]
            val d1 = sanitizedDistances[1]
            val tripMatch = tripLegPrefixRegex.find(cleanedText)?.range?.first ?: -1
            val pickupMatch = pickupLegPrefixRegex.find(cleanedText)?.range?.first ?: -1
            if (tripMatch in 0 until pickupMatch) {
                pickupDistance = d1
                tripDistance = d0
            } else {
                pickupDistance = d0
                tripDistance = d1
            }
        } else if (sanitizedDistances.isNotEmpty()) {
            tripDistance = sanitizedDistances[0]
        }

        var pickupDuration = 0
        var tripDuration = 0

        if (distinctDurations.size >= 3) {
            val t0 = distinctDurations[0]
            val t1 = distinctDurations[1]
            val t2 = distinctDurations[2]
            when {
                // Case A: Total is first (New Uber interface layout: t0 ≈ t1 + t2)
                Math.abs((t1 + t2) - t0) <= 3 -> {
                    val tripMatch = tripLegPrefixRegex.find(cleanedText)?.range?.first ?: -1
                    val pickupMatch = pickupLegPrefixRegex.find(cleanedText)?.range?.first ?: -1
                    if (tripMatch in 0 until pickupMatch) {
                        tripDuration = t1
                        pickupDuration = t2
                    } else {
                        pickupDuration = t1
                        tripDuration = t2
                    }
                }
                // Case B: Total is last (Classic Uber interface layout: t2 ≈ t0 + t1)
                Math.abs((t0 + t1) - t2) <= 3 -> {
                    pickupDuration = t0
                    tripDuration = t1
                }
                else -> {
                    pickupDuration = t0
                    tripDuration = distinctDurations.drop(1).sum()
                }
            }
        } else if (distinctDurations.size == 2) {
            val t0 = distinctDurations[0]
            val t1 = distinctDurations[1]
            val tripMatch = tripLegPrefixRegex.find(cleanedText)?.range?.first ?: -1
            val pickupMatch = pickupLegPrefixRegex.find(cleanedText)?.range?.first ?: -1
            if (tripMatch in 0 until pickupMatch) {
                pickupDuration = t1
                tripDuration = t0
            } else {
                pickupDuration = t0
                tripDuration = t1
            }
        } else if (distinctDurations.isNotEmpty()) {
            tripDuration = distinctDurations[0]
        }

        // Extract total distance and duration, prioritizing explicit Uber summary line if present
        val summaryMatch = uberSummaryLineRegex.find(cleanedText)
        var summaryTotalDist = summaryMatch?.groupValues?.get(4)?.replace(',', '.')?.toDoubleOrNull()
        val summaryTotalDur = summaryMatch?.let { m ->
            if (m.groupValues[1].isNotEmpty()) {
                val h = m.groupValues[1].toIntOrNull() ?: 0
                val min = m.groupValues[2].toIntOrNull() ?: 0
                h * 60 + min
            } else if (m.groupValues[3].isNotEmpty()) {
                m.groupValues[3].toIntOrNull()
            } else {
                null
            }
        }

        // Sanitize and cross-validate summaryTotalDist against individual legs (pickup + trip)
        if (summaryTotalDist != null) {
            val sumOfLegs = if (pickupDistance > 0.0 && tripDistance > 0.0) pickupDistance + tripDistance else 0.0
            if (sumOfLegs > 0.0) {
                // If summary distance missed a decimal point (e.g. 78.0 vs 2.4 + 5.4 = 7.8, or 71.0 vs 7.1)
                if (summaryTotalDist >= 10.0 && Math.abs((summaryTotalDist / 10.0) - sumOfLegs) < 0.35) {
                    summaryTotalDist = Math.round((summaryTotalDist / 10.0) * 10.0) / 10.0
                } else if (Math.abs(summaryTotalDist - sumOfLegs) > 0.35) {
                    if (Math.abs((summaryTotalDist / 10.0) - sumOfLegs) < 1.0) {
                        summaryTotalDist = Math.round((summaryTotalDist / 10.0) * 10.0) / 10.0
                    } else {
                        // Individual legs are explicit and less prone to multi-metric OCR merging
                        summaryTotalDist = sumOfLegs
                    }
                }
            } else if (summaryTotalDist >= 10.0) {
                val effectiveDur = summaryTotalDur ?: distinctDurations.firstOrNull() ?: 0
                if (effectiveDur in 1..40) {
                    val speed = summaryTotalDist / (effectiveDur / 60.0)
                    val candidate = summaryTotalDist / 10.0
                    val candidateSpeed = candidate / (effectiveDur / 60.0)
                    if (speed > 80.0 && candidateSpeed in 6.0..65.0) {
                        summaryTotalDist = Math.round(candidate * 10.0) / 10.0
                    }
                }
                if (summaryTotalDist >= 10.0 && pay > 0.0 && estimatedRatePerKm != null && estimatedRatePerKm > 0.0) {
                    val expectedDist = pay / estimatedRatePerKm
                    val candidate = summaryTotalDist / 10.0
                    if (Math.abs(candidate - expectedDist) < Math.abs(summaryTotalDist - expectedDist) / 2.0) {
                        summaryTotalDist = Math.round(candidate * 10.0) / 10.0
                    }
                }
            }
        }

        var totalDist = summaryTotalDist
            ?: if (sanitizedDistances.size >= 3 && Math.abs((sanitizedDistances[1] + sanitizedDistances[2]) - sanitizedDistances[0]) < 0.35) {
                sanitizedDistances[0]
            } else if (sanitizedDistances.size >= 3 && Math.abs((sanitizedDistances[0] + sanitizedDistances[1]) - sanitizedDistances[2]) < 0.35) {
                sanitizedDistances[2]
            } else if (sanitizedDistances.size >= 2) {
                pickupDistance + tripDistance
            } else {
                sanitizedDistances.firstOrNull() ?: 0.0
            }

        var totalDur = summaryTotalDur
            ?: if (distinctDurations.size >= 3 && Math.abs((distinctDurations[1] + distinctDurations[2]) - distinctDurations[0]) <= 3) {
                distinctDurations[0]
            } else if (distinctDurations.size >= 3 && Math.abs((distinctDurations[0] + distinctDurations[1]) - distinctDurations[2]) <= 3) {
                distinctDurations[2]
            } else if (distinctDurations.size >= 2) {
                pickupDuration + tripDuration
            } else {
                distinctDurations.firstOrNull() ?: 0
            }

        // 5. Intelligent Partial Metric Inference (assuming ~25 km/h average city speed)
        if (totalDist > 0.0 && totalDur == 0) {
            totalDur = ((totalDist / 25.0) * 60.0).roundToInt().coerceAtLeast(3)
        } else if (totalDur > 0 && totalDist <= 0.0) {
            totalDist = ((totalDur / 60.0) * 25.0).coerceAtLeast(0.5)
        } else if (distinctDurations.size > sanitizedDistances.size && estimatedRatePerKm != null && estimatedRatePerKm > 0.0 && pay > 0.0) {
            val impliedTotalDist = Math.round((pay / estimatedRatePerKm) * 10.0) / 10.0
            if (impliedTotalDist > totalDist) {
                totalDist = impliedTotalDist
                if (pickupDistance > 0.0) {
                    tripDistance = (totalDist - pickupDistance).coerceAtLeast(0.0)
                }
            }
        }

        // 6. Fallback Pay Extraction: If pay is still 0.0, look for plausible number candidates
        if (pay <= 0.0 && (distinctDistances.isNotEmpty() || distinctDurations.isNotEmpty())) {
            val candidateText = cleanedText
                .replace(ratingRegex, " ")
                .replace(ratingTripCountRegex, " ")
                .replace(secondsRegex, " ")
                .replace(addressRegex, " ")
                .replace(unifiedDistanceRegex, " ")
                .replace(unifiedDurationRegex, " ")

            val candidateMatches = candidateNumberRegex.findAll(candidateText).map { it.groupValues[1] }.toList()

            val candidateNumbers = candidateMatches.mapNotNull { raw ->
                val parsed = parseAmount(raw) ?: return@mapNotNull null
                raw to parsed
            }.filter { (raw, num) ->
                num >= 0.50 &&
                !distinctDistances.any { Math.abs(it - num) < 0.01 } &&
                !distinctDurations.any { it.toDouble() == num } &&
                // A bare integer without decimals (e.g. 110, 113, 252) cannot exceed $25 without explicit currency
                (raw.contains('.') || raw.contains(',') || num <= 25.0)
            }

            val preferredCandidates = candidateNumbers.filter { (raw, _) ->
                raw.contains('.') || raw.contains(',')
            }.map { it.second }

            pay = if (preferredCandidates.isNotEmpty()) {
                preferredCandidates.first()
            } else if (estimatedRatePerKm != null && totalDist > 0.0) {
                // If OCR omitted the entire pay number, recover pay using the estimated unit rate ($0.39/km * 3.1km)
                Math.round(totalDist * estimatedRatePerKm * 100.0) / 100.0
            } else {
                candidateNumbers.map { it.second }.filter { it <= 25.0 }.firstOrNull() ?: 0.0
            }
        }

        // 7. Sanity Check against Estimated Unit Rate:
        // Uber explicitly prints the estimated rate (e.g. $0.35/km) on the card.
        // If parsed pay is wildly inflated (e.g. $77.0 or $89.0 when distance is 5km and expected fare is ~$1.75):
        if (estimatedRatePerKm != null && estimatedRatePerKm > 0.0 && totalDist > 0.0) {
            val isMissingDistanceLeg = distinctDurations.size > sanitizedDistances.size
            val expectedPay = totalDist * estimatedRatePerKm
            if (!isMissingDistanceLeg && (pay > expectedPay * 3.5 || pay < expectedPay * 0.25)) {
                val isExplicitPay = explicitPayValues.isNotEmpty()
                if (isExplicitPay && totalDist >= 10.0 && Math.abs((totalDist / 10.0) * estimatedRatePerKm - pay) < expectedPay * 0.5) {
                    totalDist = Math.round((totalDist / 10.0) * 10.0) / 10.0
                } else {
                    pay = Math.round(expectedPay * 100.0) / 100.0
                }
            }
        }

        // Must have a valid pay and at least one metric (or inferred metric)
        if (pay <= 0.0 || (totalDist <= 0.0 && totalDur <= 0)) {
            throw IllegalArgumentException("Could not parse offer values from input: '$text'")
        }

        return OfferData(
            pay = pay,
            pickupDistanceKm = pickupDistance,
            pickupDurationMinutes = pickupDuration,
            tripDistanceKm = tripDistance,
            tripDurationMinutes = tripDuration,
            distanceKm = totalDist,
            estimatedDurationMinutes = totalDur,
            rawText = text
        )
    }

    internal fun parseAmount(raw: String): Double? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        // If both '.' and ',' are present
        if (trimmed.contains('.') && trimmed.contains(',')) {
            val lastDot = trimmed.lastIndexOf('.')
            val lastComma = trimmed.lastIndexOf(',')
            return if (lastDot > lastComma) {
                // US format: 1,250.50 -> remove commas
                trimmed.replace(",", "").toDoubleOrNull()
            } else {
                // EU / LatAm format: 1.250,50 -> remove dots, replace comma with dot
                trimmed.replace(".", "").replace(',', '.').toDoubleOrNull()
            }
        }

        // Only ',' present
        if (trimmed.contains(',')) {
            val parts = trimmed.split(',')
            return if (parts.size == 2 && parts[1].length == 3 && parts[0].length in 1..3) {
                // Thousands comma: 4,500 -> 4500
                trimmed.replace(",", "").toDoubleOrNull()
            } else {
                // Decimal comma: 14,50 -> 14.50
                trimmed.replace(',', '.').toDoubleOrNull()
            }
        }

        // Only '.' present
        if (trimmed.contains('.')) {
            val parts = trimmed.split('.')
            return if (parts.size == 2 && parts[1].length == 3 && parts[0].length in 1..3) {
                // Thousands dot (LatAm/EU): 4.500 -> 4500
                trimmed.replace(".", "").toDoubleOrNull()
            } else {
                // Decimal dot: 18.50 -> 18.50
                trimmed.toDoubleOrNull()
            }
        }

        return trimmed.toDoubleOrNull()
    }

    /**
     * Validador matemático de plausibilidad física (patrón distanciaCreible de DrvBot):
     * Valida la relación física entre kilómetros y minutos. Si la velocidad excede 100 km/h en ciudad
     * (e.g. 78 km en 20 min = 234 km/h), evalúa si dividiendo por 10 resulta en una velocidad urbana
     * realista (entre 3 y 90 km/h), recuperando el punto decimal perdido por OCR.
     */
    internal fun distanciaCreible(km: Double, minutos: Int): Double {
        if (minutos <= 0 || km <= 0.0) return km
        val kmh = (km * 60.0) / minutos.toDouble()
        if (kmh <= 100.0) {
            return km
        }
        val candidato = km / 10.0
        val kmhCandidato = (candidato * 60.0) / minutos.toDouble()
        if (kmhCandidato in 3.0..90.0) {
            return Math.round(candidato * 10.0) / 10.0
        }
        return km
    }

    private fun sanitizeDistances(
        distances: List<Double>,
        durations: List<Int>,
        pay: Double,
        estimatedRatePerKm: Double?
    ): List<Double> {
        if (distances.isEmpty()) return distances

        return distances.mapIndexed { index, dist ->
            val pairedDuration = durations.getOrNull(index) ?: durations.firstOrNull() ?: 0
            var correctedDist = distanciaCreible(dist, pairedDuration)

            // Check with estimatedRatePerKm from the card (e.g. $0.45/km)
            if (correctedDist >= 10.0 && pay > 0.0 && estimatedRatePerKm != null && estimatedRatePerKm > 0.0) {
                val expectedDist = pay / estimatedRatePerKm
                val effectiveTotal = when {
                    distances.size >= 3 && Math.abs((distances[1] + distances[2]) - distances[0]) < 0.5 -> distances[0]
                    distances.size >= 3 && Math.abs((distances[0] + distances[1]) - distances[2]) < 0.5 -> distances[2]
                    else -> distances.sum()
                }
                val candidateTotal = (effectiveTotal - correctedDist) + (correctedDist / 10.0)
                if (Math.abs(candidateTotal - expectedDist) < Math.abs(effectiveTotal - expectedDist) / 2.0) {
                    correctedDist = Math.round((correctedDist / 10.0) * 10.0) / 10.0
                }
            }
            correctedDist
        }
    }

    companion object {
        private val tripLegPrefixRegex = Regex("""\bviaje\s*:\s*[0-9]|\bviaje\s+[0-9]+\s*min""", RegexOption.IGNORE_CASE)
        private val pickupLegPrefixRegex = Regex("""\b[aA]\s*[0-9]+\s*min|\brecogida\b""", RegexOption.IGNORE_CASE)
        private val trafficRangeRegex = Regex("""(?<![.,0-9$])(?:[a-zA-Z^~]\s*)?[0-9]{1,2}\s*[-–—]\s*[0-9]{1,2}\s*(?:min|mins|minutos|m)\b""", RegexOption.IGNORE_CASE)
        private val currencyMultiDigitL1 = Regex("""([$€£¥]|USD)\s*([0-9])[l|I!i](?=[.,][0-9])""")
        private val currencyMultiDigitL2 = Regex("""([$€£¥]|USD)\s*[l|I!i]([0-9])(?=[.,][0-9])""")
        private val currencyMultiDigitL3 = Regex("""([$€£¥]|USD)\s*[l|I!i]{2}(?=[.,][0-9])""")
        private val currencySingleDigitL = Regex("""(?<=[$€£¥]|USD)\s*[l|I!i](?=[.,][0-9])""")
        private val currencyMissingLeadingDigit = Regex("""([$€£¥]|USD)\s*[.,]([0-9]{2})\b""")
        private val pickupDurationL1 = Regex("""\b[aA]\s*[l|I!i]\s*(?=min|mins|minutos)""", RegexOption.IGNORE_CASE)
        private val pickupDurationA = Regex("""\b[aA]([0-9]+)\s*(?=min|mins|minutos)""", RegexOption.IGNORE_CASE)
        private val hourL = Regex("""(?<=[:\s]|^)[lI!|]\s*(?=(?:h|hr|hrs|hora|horas)\b)""", RegexOption.IGNORE_CASE)
        private val hourNumber = Regex("""\b([0-9]+)\s*(?=(?:h|hr|hrs|hora|horas)\b)""", RegexOption.IGNORE_CASE)
        private val durationNumberL1 = Regex("""\b([0-9]+)[l|I!i]\b(?=\s*(?:min|mins|minutos|minutes))""", RegexOption.IGNORE_CASE)
        private val durationNumberL2 = Regex("""\b[l|I!i]([0-9]+)\b(?=\s*(?:min|mins|minutos|minutes))""", RegexOption.IGNORE_CASE)
        private val durationNumberL3 = Regex("""\b[l|I!i]{2}\b(?=\s*(?:min|mins|minutos|minutes))""", RegexOption.IGNORE_CASE)
        private val distanceTrailingL1 = Regex("""\b([0-9]+[.,][0-9]+)[l|I!i](?=\s*(?:km|kms|kil|mi|mis|min|mins|h|hr))""", RegexOption.IGNORE_CASE)
        private val distanceTrailingL2 = Regex("""\b([0-9]+)[.,][l|I!i](?=\s*(?:km|kms|kil|mi|mis|min|mins|h|hr))""", RegexOption.IGNORE_CASE)
        private val distanceLeadingL = Regex("""\b[l|I!i][.,]([0-9]+)(?=\s*(?:km|kms|kil|mi|mis|min|mins|h|hr))""", RegexOption.IGNORE_CASE)
        private val misreadKmUnitRegex = Regex("""([0-9]+(?:[.,][0-9]+)?)\s*k[mnr]{1,2}\b""", RegexOption.IGNORE_CASE)
        private val misreadMinUnitRegex = Regex("""([0-9]+)\s*[nm]{1,2}[il1]n\b""", RegexOption.IGNORE_CASE)
        private val ocrLetterOAsZeroLeading = Regex("""(\b[0-9]{1,2})[oO](?=[0-9.,\s]|$)""")
        private val ocrLetterOAsZeroTrailing = Regex("""(?<=\b[0-9]{1,2})[oO]([0-9.,]+)""")
        private val candidateNumberRegex = Regex("""\b([0-9]{1,3}(?:[.,][0-9]{3})*(?:[.,][0-9]{1,2})?|[0-9]+(?:[.,][0-9]{1,2})?)\b""")
    }
}
