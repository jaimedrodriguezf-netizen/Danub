package com.uberprofit.calculator.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ScreenRoiCalculatorTest {

    private lateinit var calculator: ScreenRoiCalculator

    @Before
    fun setUp() {
        calculator = ScreenRoiCalculator(topCropRatio = 0.32f)
    }

    @Test
    fun testCalculatesBottomRegionForStandard1080pDisplay() {
        val roi = calculator.calculateOfferCardRoi(width = 1080, height = 2400)
        // Top 32% (768px) is excluded, keeping bottom 68% (1632px)
        assertEquals(0, roi.left)
        assertEquals(768, roi.top)
        assertEquals(1080, roi.width)
        assertEquals(1632, roi.height)
    }

    @Test
    fun testCalculatesBottomRegionForCompactDisplay() {
        val roi = calculator.calculateOfferCardRoi(width = 720, height = 1600)
        assertEquals(0, roi.left)
        assertEquals(512, roi.top)
        assertEquals(720, roi.width)
        assertEquals(1088, roi.height)
    }

    @Test
    fun testHandlesZeroOrNegativeDimensionsSafely() {
        val roi = calculator.calculateOfferCardRoi(width = 0, height = 0)
        assertEquals(0, roi.left)
        assertEquals(0, roi.top)
        assertEquals(0, roi.width)
        assertEquals(0, roi.height)
    }

    @Test
    fun testRoiAlwaysFitsWithinOriginalBounds() {
        val roi = calculator.calculateOfferCardRoi(width = 1080, height = 2150)
        assertTrue(roi.left >= 0)
        assertTrue(roi.top >= 0)
        assertTrue(roi.left + roi.width <= 1080)
        assertTrue(roi.top + roi.height <= 2150)
    }

    @Test
    fun testDefaultConstructorExcludesTopMapArea() {
        val defaultCalc = ScreenRoiCalculator()
        val roi = defaultCalc.calculateOfferCardRoi(width = 1080, height = 2400)
        // Top 42% (1008px) is excluded, keeping bottom 58% (1392px)
        assertEquals(0, roi.left)
        assertEquals(1008, roi.top)
        assertEquals(1080, roi.width)
        assertEquals(1392, roi.height)
    }
}
