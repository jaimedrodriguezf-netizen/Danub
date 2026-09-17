package com.uberprofit.calculator.domain

data class ThresholdConfig(
    val minPerKmGreen: Double = 0.50,
    val minPerKmOrange: Double = 0.35,
    val minHourlyRate: Double = 15.0
)
