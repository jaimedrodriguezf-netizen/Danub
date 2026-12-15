package com.uberprofit.calculator.ui

import kotlin.math.ceil
import kotlin.math.floor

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

data class Insets(
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0
)

data class FloatRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
}

data class ZonePillLayout(
    val rect: FloatRect,
    val displayText: String,
    val textX: Float,
    val textY: Float
)

data class ChipLayout(
    val rect: FloatRect,
    val displayText: String,
    val textX: Float,
    val textY: Float,
    val color: Int
)

data class CardOverlayLayout(
    val cardBounds: RectBounds,
    val borderRect: FloatRect,
    val zonePill: ZonePillLayout?,
    val chips: List<ChipLayout>
)

object CardOverlayGeometry {

    /**
     * Resolves the effective card bounds, validating detected bounds against viewport dimensions
     * and safe insets, or computing a constrained fallback when bounds are absent or invalid.
     */
    fun resolveEffectiveCardBounds(
        detectedBounds: RectBounds?,
        viewportWidth: Int,
        viewportHeight: Int,
        insets: Insets,
        density: Float
    ): RectBounds {
        val safeLeft = insets.left
        val safeTop = insets.top
        val safeRight = (viewportWidth - insets.right).coerceAtLeast(safeLeft)
        val safeBottom = (viewportHeight - insets.bottom).coerceAtLeast(safeTop)

        val minCardWidth = (180 * density).toInt()
        val minCardHeight = 200
        val maxCardHeight = ((viewportHeight * 0.70f).toInt())
        val minCardTop = (viewportHeight * 0.20f).toInt()

        val isDetectedValid = detectedBounds != null &&
            detectedBounds.width >= minCardWidth &&
            detectedBounds.top >= minCardTop &&
            detectedBounds.height in minCardHeight..maxCardHeight

        return if (isDetectedValid && detectedBounds != null) {
            RectBounds(
                left = detectedBounds.left.coerceIn(safeLeft, safeRight),
                top = detectedBounds.top.coerceIn(safeTop, safeBottom),
                right = detectedBounds.right.coerceIn(safeLeft, safeRight),
                bottom = detectedBounds.bottom.coerceIn(safeTop, safeBottom)
            )
        } else {
            val padX = (12 * density).toInt()
            val bottomMargin = (12 * density).toInt()
            val fallbackLeft = (safeLeft + padX).coerceAtMost(safeRight)
            val fallbackRight = (safeRight - padX).coerceAtLeast(fallbackLeft)
            val fallbackTop = ((viewportHeight * 0.48f).toInt()).coerceIn(safeTop, safeBottom)
            val fallbackBottom = (safeBottom - bottomMargin).coerceAtLeast(fallbackTop)
            RectBounds(fallbackLeft, fallbackTop, fallbackRight, fallbackBottom)
        }
    }

    /**
     * Calculates the inset-safe border rectangle outline so the outer edge of the stroke
     * never protrudes beyond the safe viewport and insets.
     */
    fun calculateBorderRect(
        cardBounds: RectBounds,
        viewportWidth: Int,
        viewportHeight: Int,
        insets: Insets,
        strokeWidth: Float
    ): FloatRect {
        val halfStroke = strokeWidth / 2f
        val safeMinX = insets.left + halfStroke
        val safeMaxX = (viewportWidth - insets.right - halfStroke).coerceAtLeast(safeMinX)
        val safeMinY = insets.top + halfStroke
        val safeMaxY = (viewportHeight - insets.bottom - halfStroke).coerceAtLeast(safeMinY)

        val left = (cardBounds.left + halfStroke).coerceIn(safeMinX, safeMaxX)
        val top = (cardBounds.top + halfStroke).coerceIn(safeMinY, safeMaxY)
        val right = (cardBounds.right - halfStroke).coerceIn(left, safeMaxX)
        val bottom = (cardBounds.bottom - halfStroke).coerceIn(top, safeMaxY)
        return FloatRect(left, top, right, bottom)
    }

    /**
     * Calculates Line 1 zone pill layout safely clamped within horizontal insets and truncated
     * with an ellipsis if it exceeds the available viewport width.
     */
    fun calculateZonePillLayout(
        zoneLabel: String,
        cardBounds: RectBounds,
        viewportWidth: Int,
        insets: Insets,
        density: Float,
        pillHeight: Float,
        pillPaddingHorizontal: Float,
        topY: Float,
        measureTextWidth: (String) -> Float
    ): ZonePillLayout? {
        if (zoneLabel.isEmpty()) return null
        val safeLeft = insets.left + (12f * density)
        val safeRight = (viewportWidth - insets.right - (12f * density)).coerceAtLeast(safeLeft)
        val maxPillWidth = (safeRight - safeLeft).coerceAtLeast(0f)

        val rawTextWidth = measureTextWidth(zoneLabel)
        val maxTextWidth = (maxPillWidth - (pillPaddingHorizontal * 2f)).coerceAtLeast(0f)

        val (displayText, textWidth) = if (rawTextWidth > maxTextWidth) {
            var truncated = zoneLabel
            while (truncated.isNotEmpty() && measureTextWidth(truncated + "…") > maxTextWidth) {
                truncated = truncated.dropLast(1)
            }
            if (truncated.isNotEmpty()) {
                (truncated + "…") to measureTextWidth(truncated + "…")
            } else {
                "…" to measureTextWidth("…")
            }
        } else {
            zoneLabel to rawTextWidth
        }

        val pillWidth = (textWidth + (pillPaddingHorizontal * 2f)).coerceAtMost(maxPillWidth)
        val desiredLeft = cardBounds.centerX - (pillWidth / 2f)
        val maxLeft = (safeRight - pillWidth).coerceAtLeast(safeLeft)
        val clampedLeft = desiredLeft.coerceIn(safeLeft, maxLeft)

        val rect = FloatRect(clampedLeft, topY, clampedLeft + pillWidth, topY + pillHeight)
        return ZonePillLayout(
            rect = rect,
            displayText = displayText,
            textX = clampedLeft + pillPaddingHorizontal,
            textY = topY + (pillHeight / 2f)
        )
    }

    /**
     * Calculates Line 2 metric chips layout, constraining total width inside safe insets,
     * compacting padding/gap or truncating when crowded, so chips never spill off-screen.
     */
    fun calculateMetricChipsLayout(
        chips: List<Pair<String, Int>>,
        cardBounds: RectBounds,
        viewportWidth: Int,
        insets: Insets,
        density: Float,
        pillHeight: Float,
        chipPadX: Float,
        chipGap: Float,
        topY: Float,
        measureTextWidth: (String) -> Float
    ): List<ChipLayout> {
        if (chips.isEmpty()) return emptyList()
        val safeLeft = insets.left + (8f * density)
        val safeRight = (viewportWidth - insets.right - (8f * density)).coerceAtLeast(safeLeft)
        val maxAvailableWidth = (safeRight - safeLeft).coerceAtLeast(0f)

        var curPadX = chipPadX
        var curGap = chipGap

        var chipWidths = chips.map { measureTextWidth(it.first) + (curPadX * 2f) }
        var totalWidth = chipWidths.sum() + ((chips.size - 1) * curGap)

        // If overflowing, compact padding and gap first
        if (totalWidth > maxAvailableWidth && maxAvailableWidth > 0f) {
            curPadX = (5f * density).coerceAtMost(curPadX)
            curGap = (3f * density).coerceAtMost(curGap)
            chipWidths = chips.map { measureTextWidth(it.first) + (curPadX * 2f) }
            totalWidth = chipWidths.sum() + ((chips.size - 1) * curGap)
        }

        val finalChips = mutableListOf<Pair<String, Float>>()
        if (totalWidth > maxAvailableWidth && totalWidth > 0f && maxAvailableWidth > 0f) {
            val scale = maxAvailableWidth / totalWidth
            for (chip in chips) {
                val targetW = (measureTextWidth(chip.first) + (curPadX * 2f)) * scale
                val maxTxtW = (targetW - (curPadX * 2f)).coerceAtLeast(0f)
                var t = chip.first
                while (t.length > 2 && measureTextWidth(t + "…") > maxTxtW) {
                    t = t.dropLast(1)
                }
                val finalTxt = if (measureTextWidth(t) > maxTxtW) (t.dropLast(1) + "…") else t
                finalChips.add(finalTxt to targetW)
            }
            chipWidths = finalChips.map { it.second }
            totalWidth = chipWidths.sum() + ((chips.size - 1) * curGap)
        } else {
            for (i in chips.indices) {
                finalChips.add(chips[i].first to chipWidths[i])
            }
        }

        val desiredLeft = cardBounds.centerX - (totalWidth / 2f)
        val maxLeft = (safeRight - totalWidth).coerceAtLeast(safeLeft)
        var currentLeft = desiredLeft.coerceIn(safeLeft, maxLeft)

        val result = mutableListOf<ChipLayout>()
        for (i in chips.indices) {
            val (txt, w) = finalChips[i]
            val rect = FloatRect(currentLeft, topY, currentLeft + w, topY + pillHeight)
            result.add(
                ChipLayout(
                    rect = rect,
                    displayText = txt,
                    textX = currentLeft + curPadX,
                    textY = topY + (pillHeight / 2f),
                    color = chips[i].second
                )
            )
            currentLeft += (w + curGap)
        }
        return result
    }

    /**
     * Coordinates the full layout of border, Line 1 (zone) and Line 2 (chips),
     * ensuring vertical separation without clipping or collision across top inset extremes.
     */
    fun calculateFullLayout(
        cardBounds: RectBounds,
        viewportWidth: Int,
        viewportHeight: Int,
        insets: Insets,
        density: Float,
        strokeWidth: Float,
        zoneLabel: String,
        chips: List<Pair<String, Int>>,
        measureZoneTextWidth: (String) -> Float,
        measureChipTextWidth: (String) -> Float
    ): CardOverlayLayout {
        val borderRect = calculateBorderRect(cardBounds, viewportWidth, viewportHeight, insets, strokeWidth)
        val pillHeight = 22f * density
        val lineGap = 4f * density
        val chipBottomMargin = 6f * density

        val desiredLine2Top = cardBounds.top - pillHeight - chipBottomMargin
        val desiredLine1Top = desiredLine2Top - pillHeight - lineGap
        val safeTop = insets.top + (8f * density)

        val (line1Top, line2Top) = if (desiredLine1Top < safeTop) {
            val clampedLine1 = safeTop
            val clampedLine2 = clampedLine1 + pillHeight + lineGap
            clampedLine1 to clampedLine2
        } else {
            desiredLine1Top to desiredLine2Top
        }

        val zonePill = calculateZonePillLayout(
            zoneLabel = zoneLabel,
            cardBounds = cardBounds,
            viewportWidth = viewportWidth,
            insets = insets,
            density = density,
            pillHeight = pillHeight,
            pillPaddingHorizontal = 12f * density,
            topY = line1Top,
            measureTextWidth = measureZoneTextWidth
        )

        val metricChips = calculateMetricChipsLayout(
            chips = chips,
            cardBounds = cardBounds,
            viewportWidth = viewportWidth,
            insets = insets,
            density = density,
            pillHeight = pillHeight,
            chipPadX = 9f * density,
            chipGap = 5f * density,
            topY = line2Top,
            measureTextWidth = measureChipTextWidth
        )

        return CardOverlayLayout(
            cardBounds = cardBounds,
            borderRect = borderRect,
            zonePill = zonePill,
            chips = metricChips
        )
    }

    /**
     * Screen-space rectangles occupied by the overlay's own text pills. These are passed to
     * the OCR pipeline so Danub never reads its own zone/chip labels back as card content.
     */
    fun calculateOcrExclusionRects(
        layout: CardOverlayLayout,
        marginPx: Float = 0f
    ): List<RectBounds> {
        val result = ArrayList<RectBounds>(1 + layout.chips.size)
        layout.zonePill?.let { pill ->
            result.add(expandFloatRect(pill.rect, marginPx))
        }
        for (chip in layout.chips) {
            result.add(expandFloatRect(chip.rect, marginPx))
        }
        return result
    }

    private fun expandFloatRect(rect: FloatRect, marginPx: Float): RectBounds {
        return RectBounds(
            left = floor(rect.left - marginPx).toInt(),
            top = floor(rect.top - marginPx).toInt(),
            right = ceil(rect.right + marginPx).toInt(),
            bottom = ceil(rect.bottom + marginPx).toInt()
        )
    }
}
