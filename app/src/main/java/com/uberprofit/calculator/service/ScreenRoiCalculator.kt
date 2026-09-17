package com.uberprofit.calculator.service

data class ScreenRoi(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int
)

/**
 * Pure domain component calculating the Region of Interest (ROI) for OCR analysis.
 * Defaults to cropping the top 8% of the screen (topCropRatio = 0.08f) so that Android
 * system status bar artifacts (battery %, clock, icons) are completely excluded from OCR.
 */
class ScreenRoiCalculator(
    val topCropRatio: Float = 0.08f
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
