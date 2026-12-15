package com.uberprofit.calculator.service

import com.uberprofit.calculator.ui.RectBounds
import kotlin.math.roundToInt

/**
 * Converts ML Kit line bounding boxes from the cropped capture bitmap into screen pixels and
 * checks them against Danub's own overlay rectangles (floating bubble, zone pill, metric chips).
 * OCR must never read the app's own overlay text back as if it belonged to the Uber card.
 */
object OcrOverlayExclusionFilter {

    fun toScreenBounds(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        roiTopPx: Int,
        scaleToScreen: Float
    ): RectBounds {
        return RectBounds(
            left = (left * scaleToScreen).roundToInt(),
            top = ((top + roiTopPx) * scaleToScreen).roundToInt(),
            right = (right * scaleToScreen).roundToInt(),
            bottom = ((bottom + roiTopPx) * scaleToScreen).roundToInt()
        )
    }

    fun intersects(a: RectBounds, b: RectBounds): Boolean {
        return a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom
    }
}
