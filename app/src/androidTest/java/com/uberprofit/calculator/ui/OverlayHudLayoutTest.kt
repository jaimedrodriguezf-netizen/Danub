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
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Structural coverage for the floating HUD layout: the driver must get one control for the Danub
 * status and a separate, larger control for reporting a problem. Runtime touch behaviour needs a
 * real device and is validated manually.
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
    fun statusAndReportControlsAreSeparateAndTappable() {
        val status = root.findViewById<TextView>(R.id.btnDanubStatus)
        val report = root.findViewById<TextView>(R.id.btnVoteNegative)

        assertNotNull("HUD must expose a dedicated Danub status control", status)
        assertNotNull("HUD must expose a dedicated report control", report)
        assertNotSame("Status and report must be different views", status, report)
        assertTrue("Status control must be tappable", status.isClickable)
        assertTrue("Report control must be tappable", report.isClickable)

        val statusRow = status.parent as LinearLayout
        assertTrue(
            "Both controls must share the same horizontal row",
            statusRow === report.parent && statusRow.orientation == LinearLayout.HORIZONTAL
        )
        assertTrue(
            "Status and report must keep distinct icons",
            status.text.toString() != report.text.toString()
        )
        assertNotNull("Status control needs an accessibility label", status.contentDescription)
        assertNotNull("Report control needs an accessibility label", report.contentDescription)
    }

    @Test
    fun reportTouchTargetIsAtLeast48dp() {
        val report = root.findViewById<TextView>(R.id.btnVoteNegative)
        val params = report.layoutParams

        assertTrue("Report control width must be at least 48dp", params.width >= dp(48))
        assertTrue("Report control height must be at least 48dp", params.height >= dp(48))

        measureRoot()
        assertTrue("Measured report width must be at least 48dp", report.width >= dp(48))
        assertTrue("Measured report height must be at least 48dp", report.height >= dp(48))
    }

    @Test
    fun hudWindowIsWideEnoughForBothControls() {
        measureRoot()
        val row = root.findViewById<LinearLayout>(R.id.hudButtonRow)
        val windowWidthPx = dp(OverlayManager.HUD_WINDOW_WIDTH_DP)

        assertTrue(
            "The button row (${row.measuredWidth}px) must fit inside the HUD window (${windowWidthPx}px)",
            row.measuredWidth <= windowWidthPx
        )
        assertTrue(
            "The HUD window must be at least as wide as one report control",
            windowWidthPx >= dp(OverlayManager.HUD_REPORT_BUTTON_SIZE_DP)
        )
        val rootParams = root.layoutParams
        assertEquals(
            "The HUD root must wrap its content height so the category panel can expand",
            ViewGroup.LayoutParams.WRAP_CONTENT,
            rootParams.height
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
            panel.measuredWidth <= dp(OverlayManager.HUD_WINDOW_WIDTH_DP)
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
