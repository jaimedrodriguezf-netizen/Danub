package com.uberprofit.calculator.service

data class ScreenRoi(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int
)

/**
 * Pure domain component calculating the Region of Interest (ROI) for OCR analysis.
 * Crops out the upper map/status area to maximize ML Kit inference speed and reduce battery drain.
 */
class ScreenRoiCalculator(
    val topCropRatio: Float = 0.32f
) {
    fun calculateOfferCardRoi(width: Int, height: Int): ScreenRoi {
        if (width <= 0 || height <= 0) {
            return ScreenRoi(0, 0, 0, 0)
        }

        val top = (height * topCropRatio).toInt().coerceIn(0, height)
        val roiHeight = height - top

        return ScreenRoi(
            left = 0,
            top = top,
            width = width,
            height = roiHeight
        )
    }
}
