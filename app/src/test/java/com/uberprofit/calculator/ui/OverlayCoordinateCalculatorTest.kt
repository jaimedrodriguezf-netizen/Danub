package com.uberprofit.calculator.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayCoordinateCalculatorTest {

    @Test
    fun shouldCalculateCoordinatesScaledByDensityOnHighDpiScreen() {
        // Xiaomi 2412DPC0AG (1.5K display, ~440 dpi, densidad 2.75x)
        val density = 2.75f
        val pos = OverlayCoordinateCalculator.calculateInitialPosition(density)

        // 16dp * 2.75 = 44px
        assertEquals(44, pos.x)
        // 100dp * 2.75 = 275px (muy por debajo de los ~120px de la barra de estado y notch)
        assertEquals(275, pos.y)
        assertTrue("La posición Y debe ser >= 200px en pantalla 1.5K para no colisionar con notch", pos.y >= 200)
    }

    @Test
    fun shouldCalculateCoordinatesOnStandardFhdScreen() {
        // Pantalla standard 1080p (densidad 2.0x o 3.0x)
        val density = 3.0f
        val pos = OverlayCoordinateCalculator.calculateInitialPosition(density)

        assertEquals(48, pos.x) // 16 * 3
        assertEquals(300, pos.y) // 100 * 3
    }

    @Test
    fun shouldCalculateRecenterPosition() {
        val density = 2.75f
        val recenter = OverlayCoordinateCalculator.calculateRecenterPosition(density)

        // 20dp * 2.75 = 55px
        assertEquals(55, recenter.x)
        // 100dp * 2.75 = 275px
        assertEquals(275, recenter.y)
    }

    @Test(expected = IllegalArgumentException::class)
    fun shouldRejectInvalidDensity() {
        OverlayCoordinateCalculator.calculateInitialPosition(0f)
    }

    @Test
    fun shouldResolveSavedPositionWhenValid() {
        val density = 2.75f
        val pos = OverlayCoordinateCalculator.resolvePosition(savedX = 120, savedY = 450, density = density)
        assertEquals(120, pos.x)
        assertEquals(450, pos.y)
    }

    @Test
    fun shouldFallbackToInitialPositionWhenSavedIsNegative() {
        val density = 3.0f
        val pos = OverlayCoordinateCalculator.resolvePosition(savedX = -1, savedY = -1, density = density)
        assertEquals(48, pos.x) // 16 * 3
        assertEquals(300, pos.y) // 100 * 3
    }

    @Test
    fun shouldClampPositionWithinSafeScreenBounds() {
        val screenWidth = 1080
        val screenHeight = 2400
        val hudWidth = 600
        val hudHeight = 250
        val minTop = 100
        val minBottomMargin = 150

        // Arrastre a la izquierda fuera de pantalla
        val leftClamped = OverlayCoordinateCalculator.clampPosition(
            x = -50, y = 300,
            hudWidth = hudWidth, hudHeight = hudHeight,
            screenWidth = screenWidth, screenHeight = screenHeight,
            minTop = minTop, minBottomMargin = minBottomMargin
        )
        assertEquals(0, leftClamped.x)
        assertEquals(300, leftClamped.y)

        // Arrastre a la derecha fuera de pantalla
        val rightClamped = OverlayCoordinateCalculator.clampPosition(
            x = 800, y = 300,
            hudWidth = hudWidth, hudHeight = hudHeight,
            screenWidth = screenWidth, screenHeight = screenHeight,
            minTop = minTop, minBottomMargin = minBottomMargin
        )
        assertEquals(480, rightClamped.x)

        // Arrastre hacia arriba tapando la barra de estado
        val topClamped = OverlayCoordinateCalculator.clampPosition(
            x = 100, y = 20,
            hudWidth = hudWidth, hudHeight = hudHeight,
            screenWidth = screenWidth, screenHeight = screenHeight,
            minTop = minTop, minBottomMargin = minBottomMargin
        )
        assertEquals(100, topClamped.x)
        assertEquals(100, topClamped.y)

        // Arrastre hacia abajo tapando la barra de navegación
        val bottomClamped = OverlayCoordinateCalculator.clampPosition(
            x = 100, y = 2300,
            hudWidth = hudWidth, hudHeight = hudHeight,
            screenWidth = screenWidth, screenHeight = screenHeight,
            minTop = minTop, minBottomMargin = minBottomMargin
        )
        assertEquals(100, bottomClamped.x)
        assertEquals(2000, bottomClamped.y)
    }
}
