package com.uberprofit.calculator.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.uberprofit.calculator.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Structural coverage for the unified floating HUD bubble: one green-outlined capsule hosts
 * a small drag handle and an always-visible report control side by side. Runtime drag/tap
 * behaviour still needs a real device and is validated manually.
 */
@RunWith(AndroidJUnit4::class)
class OverlayHudLayoutTest {

    private lateinit var context: Context
    private lateinit var root: View

    private val density: Float
        get() = context.resources.displayMetrics.density

    private fun dp(value: Int): Int = (value * density).toInt()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val parent = FrameLayout(context)
        root = LayoutInflater.from(context).inflate(R.layout.overlay_unified_hud, parent, false)
    }

    @Test
    fun dragAndReportControlsLiveInsideOneOutlinedBubble() {
        val bubble = root.findViewById<LinearLayout>(R.id.hudBubble)
        val drag = root.findViewById<TextView>(R.id.btnHudDrag)
        val report = root.findViewById<TextView>(R.id.btnVoteNegative)

        assertNotNull("HUD must expose the unified floating bubble", bubble)
        assertNotNull("HUD must expose a drag handle inside the bubble", drag)
        assertNotNull("HUD must expose the report control inside the bubble", report)
        assertTrue("Drag and report controls must live inside the bubble", drag.parent === bubble && report.parent === bubble)
        assertEquals("Drag and report must share a horizontal row", LinearLayout.HORIZONTAL, bubble.orientation)
        assertNotNull("The bubble needs the green active-reading outline", bubble.background)
        assertNotSame("Drag and report must be separate views", drag, report)
        assertNotSame("Drag and report must show different glyphs", drag.text.toString(), report.text.toString())
        assertTrue("Drag handle must be tappable/draggable", drag.isClickable)
        assertTrue("Report control must be tappable", report.isClickable)
        assertNotNull("Drag handle needs an accessibility label", drag.contentDescription)
        assertNotNull("Report control needs an accessibility label", report.contentDescription)
    }

    @Test
    fun reportControlIsAlwaysVisibleWithReportGlyph() {
        val report = root.findViewById<TextView>(R.id.btnVoteNegative)
        assertEquals(View.VISIBLE, report.visibility)
        assertEquals(HudStatusBubbleIcon.REPORT, report.text.toString())
    }

    @Test
    fun reportTouchTargetIsAtLeast48dp() {
        val report = root.findViewById<TextView>(R.id.btnVoteNegative)
        val params = report.layoutParams

        assertTrue(
            "Report control width must be at least 48dp",
            params.width >= dp(HudBubbleLayout.REPORT_ZONE_WIDTH_DP) && params.width >= dp(48)
        )
        assertTrue(
            "Report control height must be at least 48dp",
            params.height >= dp(HudBubbleLayout.HEIGHT_DP) && params.height >= dp(48)
        )

        measureRoot()
        assertTrue("Measured report width must be at least 48dp", report.width >= dp(48))
        assertTrue("Measured report height must be at least 48dp", report.height >= dp(48))
    }

    @Test
    fun bubbleFitsInsideHudWindow() {
        val bubble = root.findViewById<LinearLayout>(R.id.hudBubble)
        measureRoot()
        val windowWidthPx = dp(HudBubbleLayout.WINDOW_WIDTH_DP)

        assertTrue(
            "The bubble (${bubble.measuredWidth}px) must fit inside the HUD window (${windowWidthPx}px)",
            bubble.measuredWidth <= windowWidthPx
        )
        assertTrue(
            "The bubble must be at least as wide as the report control",
            windowWidthPx >= dp(HudBubbleLayout.REPORT_ZONE_WIDTH_DP)
        )
        assertEquals(
            "The HUD root must wrap its content height so the category panel can expand",
            ViewGroup.LayoutParams.WRAP_CONTENT,
            root.layoutParams.height
        )
    }

    @Test
    fun categoryPanelExpandsTheHudVertically() {
        val panel = root.findViewById<LinearLayout>(R.id.layoutErrorCategories)

        panel.visibility = View.GONE
        measureRoot()
        val collapsedHeight = root.measuredHeight

        panel.visibility = View.VISIBLE
        measureRoot()
        val expandedHeight = root.measuredHeight

        assertTrue(
            "Opening the category panel must grow the HUD (collapsed=$collapsedHeight, expanded=$expandedHeight)",
            expandedHeight > collapsedHeight
        )
        assertTrue(
            "The category panel must stay inside the HUD window width",
            panel.measuredWidth <= dp(HudBubbleLayout.WINDOW_WIDTH_DP)
        )
    }

    private fun measureRoot() {
        val widthPx = context.resources.displayMetrics.widthPixels
        root.measure(
            MeasureSpec.makeMeasureSpec(widthPx, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        )
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
    }
}
