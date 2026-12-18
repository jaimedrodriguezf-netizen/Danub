package com.danub.v2.detection

data class RectBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val centerX: Float get() = left + (right - left) / 2f
    val centerY: Float get() = top + (bottom - top) / 2f
    val isEmpty: Boolean get() = width <= 0 || height <= 0
}
