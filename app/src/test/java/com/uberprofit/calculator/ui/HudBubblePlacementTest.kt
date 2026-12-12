package com.uberprofit.calculator.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * During an offer the floating bubble must keep its docked position: it never
 * moves into the offer card. The OCR pipeline excludes the bubble's rectangle
 * from recognition, so a bubble placed on the card swallows the card's own text
 * and no reading is ever published.
 */
class HudBubblePlacementTest {

    private fun card(left: Int, top: Int, right: Int, bottom: Int) =
        RectBounds(left, top, right, bottom)

    @Test
    fun testBubbleKeepsDockedPositionWhileAnOfferIsActive() {
        val docked = OverlayPosition(x = 120, y = 260)

        val placed = HudBubblePlacement.offerPosition(
            dockedX = docked.x,
            dockedY = docked.y,
            cardBounds = card(100, 900, 1100, 2400)
        )

        assertEquals(docked, placed)
    }

    @Test
    fun testBubbleNeverFollowsTheCardEvenWhenTheCardIsNearTheDock() {
        val docked = OverlayPosition(x = 40, y = 300)

        val placed = HudBubblePlacement.offerPosition(
            dockedX = docked.x,
            dockedY = docked.y,
            cardBounds = card(20, 280, 1080, 2000)
        )

        assertEquals("The bubble must stay docked, not jump to the card edge", docked, placed)
    }

    @Test
    fun testBubbleKeepsDockedPositionWhenNoCardBoundsAreKnown() {
        val docked = OverlayPosition(x = 16, y = 100)

        assertEquals(docked, HudBubblePlacement.offerPosition(docked.x, docked.y, cardBounds = null))
    }
}
