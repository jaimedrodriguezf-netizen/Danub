package com.uberprofit.calculator.domain

class TripProfitabilityCalculator(
    private val parser: OfferTextParser = OfferTextParser(),
    private val metricsEngine: MetricsEngine = MetricsEngine(),
    private val categorizer: ProfitabilityCategorizer = ProfitabilityCategorizer(),
    private val safetyGuard: SafetySecurityGuard = SafetySecurityGuard()
) {

    fun evaluateOfferText(
        text: String,
        config: CostConfiguration = CostConfiguration(),
        safety: SafetySecurityGuard = safetyGuard
    ): TripEvaluation {
        val offer = parser.parse(text)
        val safetyEval = safety.evaluate(text)
        return evaluateOffer(offer, config, safetyEval)
    }

    fun evaluateOffer(
        offer: OfferData,
        config: CostConfiguration = CostConfiguration(),
        safety: SafetyEvaluation? = null
    ): TripEvaluation {
        val metrics = metricsEngine.computeMetrics(offer, config)
        val category = categorizer.categorize(metrics, config, safety)
        return TripEvaluation(
            offer = offer,
            metrics = metrics,
            category = category,
            safety = safety
        )
    }
}
