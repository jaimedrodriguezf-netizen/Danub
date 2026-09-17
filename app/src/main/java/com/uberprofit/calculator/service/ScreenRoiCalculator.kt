package com.uberprofit.calculator.service

data class ScreenRoi(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int
)

/**
 * Pure domain component calculating the Region of Interest (ROI) for OCR analysis.
 * Defaults to full screen (topCropRatio = 0.0f) so that heads-up notifications,
 * top alert banners, and bottom sheet offer cards are all captured reliably.
 */
class ScreenRoiCalculator(
    val topCropRatio: Float = 0.0f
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
