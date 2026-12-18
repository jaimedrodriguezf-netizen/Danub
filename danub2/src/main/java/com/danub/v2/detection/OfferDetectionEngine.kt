package com.danub.v2.detection

import com.danub.v2.domain.OfferCardAnchorValidator
import com.danub.v2.domain.TripEvaluation
import com.danub.v2.domain.TripProfitabilityCalculator

/**
 * Turns raw screen/accessibility text into an evaluated offer.
 * Rejects frames without a real offer card anchor or complete, positive metrics so
 * idle maps, chats and Danub's own result screens never produce phantom offers.
 */
class OfferDetectionEngine(
    private val anchorValidator: OfferCardAnchorValidator = OfferCardAnchorValidator(),
    private val calculator: TripProfitabilityCalculator = TripProfitabilityCalculator()
) {
    fun evaluate(rawText: String): TripEvaluation? {
        val text = rawText.trim()
        if (text.isEmpty()) return null
        if (!anchorValidator.isOfferCardPresent(text)) return null
        val evaluation = runCatching { calculator.evaluateOfferText(text) }.getOrNull() ?: return null
        if (evaluation.offer.pay <= 0.0) return null
        if (evaluation.metrics.totalDistanceKm <= 0.0) return null
        if (evaluation.metrics.totalDurationMinutes <= 0) return null
        return evaluation
    }
}
