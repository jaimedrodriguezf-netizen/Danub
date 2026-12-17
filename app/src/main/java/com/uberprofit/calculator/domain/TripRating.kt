package com.uberprofit.calculator.domain

import java.util.Locale
import kotlin.math.abs

enum class PaymentMatch {
    SAME,
    MORE,
    LESS,
    UNKNOWN
}

data class TripRating(
    val stars: Int,
    val reasonCode: String? = null,
    val comment: String? = null,
    val paymentMatch: PaymentMatch = PaymentMatch.UNKNOWN,
    val reportedActualPay: Double? = null
)

data class RatingReasonOption(
    val code: String,
    val label: String
)

object TripRatingPolicy {

    const val MAX_COMMENT_LENGTH = 300

    val REASONS: List<RatingReasonOption> = listOf(
        RatingReasonOption("ZONA_SEGURA", "Zona segura"),
        RatingReasonOption("ZONA_INSEGURA", "Zona insegura"),
        RatingReasonOption("FUERA_DE_ZONA", "Fuera de zona"),
        RatingReasonOption("SIN_RETORNO", "Sin retorno"),
        RatingReasonOption("RETORNO_CON_TRAFICO", "Retorno con tráfico"),
        RatingReasonOption("PAGO_NO_COINCIDE", "Pago no coincidió"),
        RatingReasonOption("APP_FALLO", "App falló al leer"),
        RatingReasonOption("APP_BIEN", "App calculó bien"),
        RatingReasonOption("TRAFICO_DEMORA", "Tráfico o demora"),
        RatingReasonOption("RECOGIDA_LEJOS", "Recogida lejos"),
        RatingReasonOption("OTRO", "Otro")
    )

    /** Four quick negative reasons shown after the thumbs-down tap, ordered by real usage. */
    val QUICK_REASONS: List<RatingReasonOption> = listOf(
        RatingReasonOption("PAGO_NO_COINCIDE", "Pago no coincidió"),
        RatingReasonOption("ZONA_INSEGURA", "Zona insegura"),
        RatingReasonOption("FUERA_DE_ZONA", "Fuera de zona"),
        RatingReasonOption("SIN_RETORNO", "Sin retorno")
    )

    fun paymentMatch(estimatedPay: Double, actualPay: Double): PaymentMatch {
        if (estimatedPay <= 0.0 || actualPay <= 0.0) return PaymentMatch.UNKNOWN
        val diff = actualPay - estimatedPay
        return when {
            abs(diff) <= 0.01 -> PaymentMatch.SAME
            diff > 0.0 -> PaymentMatch.MORE
            else -> PaymentMatch.LESS
        }
    }

    fun isValidStars(stars: Int?): Boolean = stars != null && stars in 1..5

    fun requiresReason(stars: Int): Boolean = stars in 1..4

    fun canSubmit(stars: Int, reasonCode: String?): Boolean =
        stars == 5 || (requiresReason(stars) && !reasonCode.isNullOrBlank())

    fun normalizeComment(raw: String?): String? =
        raw?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_COMMENT_LENGTH)

    fun formatPay(amount: Double): String = String.format(Locale.US, "$%.2f", amount)

    fun paymentSummary(estimatedPay: Double, actualPay: Double, match: PaymentMatch): String {
        if (estimatedPay <= 0.0) return "Sin estimado previo"
        return when (match) {
            PaymentMatch.SAME -> "Coincidió con lo estimado (${formatPay(estimatedPay)})"
            PaymentMatch.MORE -> {
                val diff = actualPay - estimatedPay
                "Estimado ${formatPay(estimatedPay)} · Diferencia +${formatPay(diff)}"
            }
            PaymentMatch.LESS -> {
                val diff = estimatedPay - actualPay
                "Estimado ${formatPay(estimatedPay)} · Faltaron ${formatPay(diff)}"
            }
            PaymentMatch.UNKNOWN -> "Estimado ${formatPay(estimatedPay)} · Pago real no disponible"
        }
    }
}
