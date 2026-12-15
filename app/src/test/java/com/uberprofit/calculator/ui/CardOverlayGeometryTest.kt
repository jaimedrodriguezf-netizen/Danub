package com.uberprofit.calculator.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardOverlayGeometryTest {

    private val screenWidth = 1220
    private val screenHeight = 2712
    private val density = 2.75f
    private val insets = Insets(left = 0, top = 80, right = 0, bottom = 132) // Status bar 80px, nav bar 132px
    private val strokeWidth = 10f * density // 27.5px

    @Test
    fun shouldClampDetectedBottomCardWithinSafeInsetsAndViewport() {
        // Approximate screenshot evidence card: x55..1165, y1315..2660 on 1220x2712 display
        val detectedCard = RectBounds(left = 55, top = 1315, right = 1165, bottom = 2660)
        val safeBottom = screenHeight - insets.bottom // 2580px

        val effective = CardOverlayGeometry.resolveEffectiveCardBounds(
            detectedBounds = detectedCard,
            viewportWidth = screenWidth,
            viewportHeight = screenHeight,
            insets = insets,
            density = density
        )

        assertTrue(
            "Effective card bottom (${effective.bottom}) must not protrude past safeBottom ($safeBottom)",
            effective.bottom <= safeBottom
        )

        val border = CardOverlayGeometry.calculateBorderRect(
            cardBounds = effective,
            viewportWidth = screenWidth,
            viewportHeight = screenHeight,
            insets = insets,
            strokeWidth = strokeWidth
        )

        val halfStroke = strokeWidth / 2f
        assertTrue(
            "Border stroke outer bottom (${border.bottom + halfStroke}) must stay within safeBottom ($safeBottom)",
            border.bottom + halfStroke <= safeBottom
        )
        assertTrue("Border left must be >= safeLeft", border.left - halfStroke >= insets.left)
        assertTrue("Border right must be <= safeRight", border.right + halfStroke <= screenWidth - insets.right)
    }

    @Test
    fun shouldConstrainFallbackCardBoundsToSafeViewportAndInsets() {
        val safeBottom = screenHeight - insets.bottom // 2580px
        val fallback = CardOverlayGeometry.resolveEffectiveCardBounds(
            detectedBounds = null,
            viewportWidth = screenWidth,
            viewportHeight = screenHeight,
            insets = insets,
            density = density
        )

        assertTrue(
            "Fallback bottom (${fallback.bottom}) must be inside safeBottom ($safeBottom) and not into nav bar",
            fallback.bottom <= safeBottom
        )
        assertTrue("Fallback top (${fallback.top}) must be >= safeTop (${insets.top})", fallback.top >= insets.top)
        assertTrue("Fallback left (${fallback.left}) must be >= safeLeft (${insets.left})", fallback.left >= insets.left)
        assertTrue(
            "Fallback right (${fallback.right}) must be <= safeRight (${screenWidth - insets.right})",
            fallback.right <= screenWidth - insets.right
        )
    }

    @Test
    fun shouldKeepLongZoneLabelWithinHorizontalSafeInsetsWithoutRightSpill() {
        val card = RectBounds(left = 55, top = 1315, right = 1165, bottom = 2500)
        val longLabel = "🚲 CICLOPASEO · CORREDOR CERRADO DE LA CIUDAD DE QUITO"
        val pillHeight = 22f * density
        val pillPaddingHorizontal = 12f * density
        val safeRight = (screenWidth - insets.right).toFloat()
        val safeLeft = insets.left.toFloat()

        // Text width measurement returning 1400px (exceeding 1220px screen width)
        val measureTextWidth: (String) -> Float = { text ->
            text.length * 25f
        }

        val pillLayout = CardOverlayGeometry.calculateZonePillLayout(
            zoneLabel = longLabel,
            cardBounds = card,
            viewportWidth = screenWidth,
            insets = insets,
            density = density,
            pillHeight = pillHeight,
            pillPaddingHorizontal = pillPaddingHorizontal,
            topY = 1200f,
            measureTextWidth = measureTextWidth
        )

        assertNotNull(pillLayout)
        assertTrue(
            "Pill right (${pillLayout!!.rect.right}) must not spill past safeRight ($safeRight)",
            pillLayout.rect.right <= safeRight
        )
        assertTrue(
            "Pill left (${pillLayout.rect.left}) must not clip past safeLeft ($safeLeft)",
            pillLayout.rect.left >= safeLeft
        )
    }

    @Test
    fun shouldContainMetricChipsWithinHorizontalSafeEdges() {
        val card = RectBounds(left = 55, top = 1315, right = 1165, bottom = 2500)
        val safeRight = (screenWidth - insets.right).toFloat()
        val safeLeft = insets.left.toFloat()

        // Wide chips e.g. large font or verbose text
        val chips = listOf(
            "12.8k 45m recogida" to 0xFF10B981.toInt(),
            "$12.50/km tarifa alta" to 0xFF10B981.toInt(),
            "$65.00/h ritmo excelente" to 0xFF10B981.toInt()
        )
        val measureTextWidth: (String) -> Float = { text -> text.length * 20f }

        val chipLayouts = CardOverlayGeometry.calculateMetricChipsLayout(
            chips = chips,
            cardBounds = card,
            viewportWidth = screenWidth,
            insets = insets,
            density = density,
            pillHeight = 22f * density,
            chipPadX = 9f * density,
            chipGap = 5f * density,
            topY = 1250f,
            measureTextWidth = measureTextWidth
        )

        assertEquals(3, chipLayouts.size)
        assertTrue(
            "First chip left (${chipLayouts.first().rect.left}) must be >= safeLeft ($safeLeft)",
            chipLayouts.first().rect.left >= safeLeft
        )
        assertTrue(
            "Last chip right (${chipLayouts.last().rect.right}) must be <= safeRight ($safeRight)",
            chipLayouts.last().rect.right <= safeRight
        )
    }

    @Test
    fun shouldPreventVerticalPillOverlapWhenCardIsNearTop() {
        // High card near top where old code coerced both pills to 24dp, colliding on top of each other
        val highCard = RectBounds(left = 55, top = 100, right = 1165, bottom = 1200)

        val layout = CardOverlayGeometry.calculateFullLayout(
            cardBounds = highCard,
            viewportWidth = screenWidth,
            viewportHeight = screenHeight,
            insets = insets,
            density = density,
            strokeWidth = strokeWidth,
            zoneLabel = "🟢 ZONA NORTE",
            chips = listOf("1.0k 5m" to 0xFF10B981.toInt(), "$1.00/km" to 0xFF10B981.toInt()),
            measureZoneTextWidth = { it.length * 15f },
            measureChipTextWidth = { it.length * 15f }
        )

        val zonePill = layout.zonePill
        assertNotNull(zonePill)
        val firstChip = layout.chips.first()

        assertTrue(
            "Zone pill bottom (${zonePill!!.rect.bottom}) must be strictly <= chips top (${firstChip.rect.top}) without collision",
            zonePill.rect.bottom <= firstChip.rect.top
        )
    }

    @Test
    fun shouldExposeExclusionRectsForZonePillAndMetricChips() {
        val card = RectBounds(left = 55, top = 1315, right = 1165, bottom = 2500)
        val layout = CardOverlayGeometry.calculateFullLayout(
            cardBounds = card,
            viewportWidth = screenWidth,
            viewportHeight = screenHeight,
            insets = insets,
            density = density,
            strokeWidth = strokeWidth,
            zoneLabel = "🟠 RESID · QUITUMBE",
            chips = listOf("3.1k 10m" to 0xFFF59E0B.toInt(), "$0.26/km" to 0xFFEF4444.toInt(), "$4.86/h" to 0xFFEF4444.toInt()),
            measureZoneTextWidth = { it.length * 15f },
            measureChipTextWidth = { it.length * 15f }
        )

        val rects = CardOverlayGeometry.calculateOcrExclusionRects(layout, marginPx = 4f)

        // One zone pill plus three metric chips at density 2.75.
        assertEquals(4, rects.size)
        assertNotNull(layout.zonePill)
        assertTrue(rects[0].left <= layout.zonePill!!.rect.left)
        assertTrue(rects[0].top <= layout.zonePill!!.rect.top)
        assertTrue(rects[0].right >= layout.zonePill!!.rect.right)
        assertTrue(rects[0].bottom >= layout.zonePill!!.rect.bottom)
        for (i in layout.chips.indices) {
            val chip = layout.chips[i]
            val exclusion = rects[i + 1]
            assertTrue(exclusion.left <= chip.rect.left)
            assertTrue(exclusion.top <= chip.rect.top)
            assertTrue(exclusion.right >= chip.rect.right)
            assertTrue(exclusion.bottom >= chip.rect.bottom)
        }
    }

    @Test
    fun shouldPlaceZonePillAndChipsCompletelyAboveTheCardTop() {
        val card = RectBounds(left = 55, top = 1315, right = 1165, bottom = 2500)
        val layout = CardOverlayGeometry.calculateFullLayout(
            cardBounds = card,
            viewportWidth = screenWidth,
            viewportHeight = screenHeight,
            insets = insets,
            density = density,
            strokeWidth = strokeWidth,
            zoneLabel = "🟢 COMER · LA CAROLINA",
            chips = listOf("1.2k 4m" to 0xFF10B981.toInt(), "$0.35/km" to 0xFF10B981.toInt(), "$8.20/h" to 0xFF10B981.toInt()),
            measureZoneTextWidth = { it.length * 15f },
            measureChipTextWidth = { it.length * 15f }
        )

        val zonePill = layout.zonePill
        assertNotNull(zonePill)
        assertTrue(zonePill!!.rect.bottom < card.top)
        for (chip in layout.chips) {
            assertTrue(chip.rect.bottom <= card.top)
        }
    }

    @Test
    fun shouldAcceptTallCardStartingNearThirtyPercentOfViewportHeight() {
        // A tall card with bonus lines can start around 30% of the screen, above the old 35% clamp.
        val tallCardTop = (screenHeight * 0.30f).toInt()
        val detected = RectBounds(left = 55, top = tallCardTop, right = 1165, bottom = 2500)

        val effective = CardOverlayGeometry.resolveEffectiveCardBounds(
            detectedBounds = detected,
            viewportWidth = screenWidth,
            viewportHeight = screenHeight,
            insets = insets,
            density = density
        )

        assertEquals(tallCardTop, effective.top)
        assertEquals(1165, effective.right)
        assertEquals(2500, effective.bottom)
    }

    @Test
    fun shouldSafelyHandleEmptyLabelsOrDegenerateDimensions() {
        val emptyPill = CardOverlayGeometry.calculateZonePillLayout(
            zoneLabel = "",
            cardBounds = RectBounds(0, 0, 100, 100),
            viewportWidth = screenWidth,
            insets = insets,
            density = density,
            pillHeight = 22f * density,
            pillPaddingHorizontal = 12f * density,
            topY = 100f,
            measureTextWidth = { 0f }
        )
        assertEquals(null, emptyPill)

        val emptyChips = CardOverlayGeometry.calculateMetricChipsLayout(
            chips = emptyList(),
            cardBounds = RectBounds(0, 0, 100, 100),
            viewportWidth = screenWidth,
            insets = insets,
            density = density,
            pillHeight = 22f * density,
            chipPadX = 9f * density,
            chipGap = 5f * density,
            topY = 100f,
            measureTextWidth = { 0f }
        )
        assertTrue(emptyChips.isEmpty())

        // Degenerate detected bounds (negative or too small)
        val degenerate = RectBounds(-50, -20, 10, 50)
        val resolved = CardOverlayGeometry.resolveEffectiveCardBounds(
            detectedBounds = degenerate,
            viewportWidth = screenWidth,
            viewportHeight = screenHeight,
            insets = insets,
            density = density
        )
        // Must fallback to safe bounds
        assertTrue("Must fallback when detected bounds are degenerate", resolved.width >= (screenWidth / 2))
        assertTrue(resolved.bottom <= screenHeight - insets.bottom)
    }
}
