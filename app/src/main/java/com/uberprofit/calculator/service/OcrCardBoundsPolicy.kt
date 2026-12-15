package com.uberprofit.calculator.service

import com.uberprofit.calculator.ui.RectBounds
import kotlin.math.roundToInt

/**
 * Turns the OCR text extents of a visible Uber offer card into screen-space card bounds.
 * The visible card extends beyond its text lines (padding around the header and action row),
 * so the text union is padded and clamped to the viewport.
 */
object OcrCardBoundsPolicy {

    const val HORIZONTAL_INSET_DP = 18f
    const val TOP_PADDING_DP = 18f
    const val BOTTOM_PADDING_DP = 20f
    const val MIN_TOP_FRACTION = 0.20f

    fun resolveBounds(
        cardTextTopScreen: Int,
        cardTextBottomScreen: Int,
        screenWidth: Int,
        screenHeight: Int,
        density: Float
    ): RectBounds {
        val horizontalInset = (HORIZONTAL_INSET_DP * density).roundToInt()
        val topPadding = (TOP_PADDING_DP * density).roundToInt()
        val bottomPadding = (BOTTOM_PADDING_DP * density).roundToInt()
        val minTop = (screenHeight * MIN_TOP_FRACTION).roundToInt()

        val left = horizontalInset.coerceIn(0, screenWidth)
        val right = (screenWidth - horizontalInset).coerceAtLeast(left)
        val top = (cardTextTopScreen - topPadding).coerceIn(minTop.coerceAtMost(screenHeight), screenHeight)
        val bottom = (cardTextBottomScreen + bottomPadding).coerceIn(top, screenHeight)
        return RectBounds(left = left, top = top, right = right, bottom = bottom)
    }
}
