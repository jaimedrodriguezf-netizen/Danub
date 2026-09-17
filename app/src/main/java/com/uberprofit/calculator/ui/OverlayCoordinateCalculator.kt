package com.uberprofit.calculator.ui

/**
 * Encapsulates calculation of floating HUD overlay coordinates scaled to display metrics.
 * Ensures the overlay never clips into the system status bar, punch hole camera, or notches.
 */
data class OverlayPosition(val x: Int, val y: Int)

class OverlayCoordinateCalculator {
    companion object {
        const val DEFAULT_START_X_DP = 16
        const val DEFAULT_START_Y_DP = 100
        const val RECENTER_X_DP = 20
        const val RECENTER_Y_DP = 100

        fun calculateInitialPosition(density: Float): OverlayPosition {
            require(density > 0f) { "Density must be positive" }
            return OverlayPosition(
                x = (DEFAULT_START_X_DP * density).toInt(),
                y = (DEFAULT_START_Y_DP * density).toInt()
            )
        }

        fun calculateRecenterPosition(density: Float): OverlayPosition {
            require(density > 0f) { "Density must be positive" }
            return OverlayPosition(
                x = (RECENTER_X_DP * density).toInt(),
                y = (RECENTER_Y_DP * density).toInt()
            )
        }

        fun resolvePosition(savedX: Int, savedY: Int, density: Float): OverlayPosition {
            require(density > 0f) { "Density must be positive" }
            return if (savedX >= 0 && savedY >= 0) {
                OverlayPosition(savedX, savedY)
            } else {
                calculateInitialPosition(density)
            }
        }

        fun clampPosition(
            x: Int,
            y: Int,
            hudWidth: Int,
            hudHeight: Int,
            screenWidth: Int,
            screenHeight: Int,
            minTop: Int = 0,
            minBottomMargin: Int = 0
        ): OverlayPosition {
            val maxX = (screenWidth - hudWidth).coerceAtLeast(0)
            val maxY = (screenHeight - hudHeight - minBottomMargin).coerceAtLeast(minTop)

            val clampedX = x.coerceIn(0, maxX)
            val clampedY = y.coerceIn(minTop, maxY)

            return OverlayPosition(clampedX, clampedY)
        }
    }
}
