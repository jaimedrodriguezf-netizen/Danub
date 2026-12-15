package com.uberprofit.calculator.service

import com.uberprofit.calculator.ui.RectBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrOverlayExclusionFilterTest {

    @Test
    fun mapsCaptureLineBoxToScreenCoordinatesWithRoiOffsetAndScale() {
        val screenBox = OcrOverlayExclusionFilter.toScreenBounds(
            left = 10,
            top = 20,
            right = 110,
            bottom = 60,
            roiTopPx = 640,
            scaleToScreen = 1.5f
        )

        assertEquals(RectBounds(left = 15, top = 990, right = 165, bottom = 1050), screenBox)
    }

    @Test
    fun detectsIntersectionWithAnOverlayPillRectangle() {
        val line = RectBounds(left = 100, top = 600, right = 400, bottom = 650)
        val overlappingPill = RectBounds(left = 350, top = 580, right = 700, bottom = 640)
        val distantPill = RectBounds(left = 350, top = 800, right = 700, bottom = 860)

        assertTrue(OcrOverlayExclusionFilter.intersects(line, overlappingPill))
        assertFalse(OcrOverlayExclusionFilter.intersects(line, distantPill))
    }

    @Test
    fun ignoresLinesThatOnlyTouchThePillBoundary() {
        val line = RectBounds(left = 100, top = 600, right = 350, bottom = 650)
        val pill = RectBounds(left = 350, top = 580, right = 700, bottom = 640)

        assertFalse(OcrOverlayExclusionFilter.intersects(line, pill))
    }
}
