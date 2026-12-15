package com.uberprofit.calculator.service

import org.junit.Assert.assertEquals
import org.junit.Test

class OcrCardBoundsPolicyTest {

    @Test
    fun buildsFullCardBoundsFromTextExtentsWithDensityPadding() {
        val bounds = OcrCardBoundsPolicy.resolveBounds(
            cardTextTopScreen = 1275,
            cardTextBottomScreen = 2145,
            screenWidth = 1080,
            screenHeight = 2280,
            density = 3f
        )

        // 18dp horizontal inset/padding and 20dp bottom padding at density 3.
        assertEquals(54, bounds.left)
        assertEquals(1026, bounds.right)
        assertEquals(1221, bounds.top)
        assertEquals(2205, bounds.bottom)
    }

    @Test
    fun keepsTallCardTopBelowTheOldFortyTwoPercentClamp() {
        val bounds = OcrCardBoundsPolicy.resolveBounds(
            cardTextTopScreen = 900,
            cardTextBottomScreen = 2000,
            screenWidth = 1080,
            screenHeight = 2280,
            density = 2f
        )

        // 900 - 18dp*2 = 864 (37.9% of screen height), which must not be pushed down to 42%.
        assertEquals(864, bounds.top)
        assertEquals(2040, bounds.bottom)
    }

    @Test
    fun clampsDegenerateBoundsWithinTheScreen() {
        val bounds = OcrCardBoundsPolicy.resolveBounds(
            cardTextTopScreen = 10,
            cardTextBottomScreen = 5000,
            screenWidth = 1080,
            screenHeight = 2280,
            density = 3f
        )

        assertEquals(54, bounds.left)
        assertEquals(1026, bounds.right)
        assertEquals((2280 * OcrCardBoundsPolicy.MIN_TOP_FRACTION).toInt(), bounds.top)
        assertEquals(2280, bounds.bottom)
    }
}
