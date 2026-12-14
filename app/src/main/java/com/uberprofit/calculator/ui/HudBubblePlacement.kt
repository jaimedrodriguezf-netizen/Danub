package com.uberprofit.calculator.ui

/**
 * Placement rule for the floating HUD bubble during offers.
 *
 * The bubble keeps its docked position (saved drag position or the default corner)
 * and never moves into the offer card. The OCR pipeline excludes the bubble's
 * rectangle from recognition, so a bubble placed on the card would swallow the
 * card's own text and no reading could ever be published. The report entry lives
 * behind a tap on the docked green bubble.
 */
object HudBubblePlacement {

    /**
     * Position for the bubble while an offer is active: the docked position, whatever
     * the card bounds are. Card coordinates are accepted to make the rule explicit
     * and are deliberately ignored.
     */
    fun offerPosition(dockedX: Int, dockedY: Int, cardBounds: RectBounds?): OverlayPosition =
        OverlayPosition(x = dockedX, y = dockedY)
}
