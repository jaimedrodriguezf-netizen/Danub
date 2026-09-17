package com.uberprofit.calculator.domain

data class TripEvaluation(
    val offer: OfferData,
    val metrics: CalculationMetrics,
    val category: Category,
    val isProfitable: Boolean = category == Category.GREAT || category == Category.GOOD || category == Category.ACCEPTABLE,
    val safety: SafetyEvaluation? = null
)
