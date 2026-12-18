package com.danub.v2.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.danub.v2.domain.Category
import com.danub.v2.domain.TripEvaluation
import java.util.Locale
import kotlin.math.abs

/**
 * Minimal floating HUD shown above Uber while an offer is detected.
 * It is non-touchable and auto-dismisses; it never blocks taps on the offer card.
 */
object OfferOverlayController {
    private const val AUTO_HIDE_MS = 12_000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var hideRunnable: Runnable? = null

    val isShowing: Boolean get() = overlayView != null

    fun showOffer(context: Context, evaluation: TripEvaluation): Boolean {
        if (!Settings.canDrawOverlays(context)) return false
        val appContext = context.applicationContext
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return addOverlay(appContext, evaluation)
        }
        mainHandler.post { addOverlay(appContext, evaluation) }
        return true
    }

    fun hide() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { hideInternal() }
            return
        }
        hideInternal()
    }

    private fun addOverlay(context: Context, evaluation: TripEvaluation): Boolean {
        hideInternal()
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val view = buildView(context, evaluation)
        val density = context.resources.displayMetrics.density
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (96 * density).toInt()
        }
        return try {
            wm.addView(view, params)
            windowManager = wm
            overlayView = view
            val hideTask = Runnable { hideInternal() }
            hideRunnable = hideTask
            mainHandler.postDelayed(hideTask, AUTO_HIDE_MS)
            true
        } catch (_: Exception) {
            overlayView = null
            windowManager = null
            false
        }
    }

    private fun hideInternal() {
        hideRunnable?.let { mainHandler.removeCallbacks(it) }
        hideRunnable = null
        val view = overlayView
        overlayView = null
        if (view != null) {
            try {
                windowManager?.removeView(view)
            } catch (_: Exception) {
                // Already detached.
            }
        }
        windowManager = null
    }

    private fun buildView(context: Context, evaluation: TripEvaluation): View {
        val (label, color) = when (evaluation.category) {
            Category.GREAT -> "EXCELENTE" to Color.parseColor("#00A352")
            Category.GOOD -> "BUENO" to Color.parseColor("#5E9C2F")
            Category.ACCEPTABLE -> "ACEPTABLE" to Color.parseColor("#C98A00")
            Category.POOR -> "MALO" to Color.parseColor("#D32F2F")
            Category.UNKNOWN -> "SIN DATOS" to Color.parseColor("#546E7A")
        }
        val metrics = evaluation.metrics
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(context, 18), dp(context, 10), dp(context, 18), dp(context, 10))
            background = GradientDrawable().apply {
                cornerRadius = dp(context, 18).toFloat()
                setColor(color)
            }
            elevation = dp(context, 8).toFloat()
        }
        val title = TextView(context).apply {
            text = "$label · ${money(evaluation.offer.pay)}"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setTypeface(typeface, Typeface.BOLD)
        }
        val detail = TextView(context).apply {
            text = "${money(metrics.netProfit)} neto · ${money(metrics.effectiveHourlyRate)}/h · " +
                "${money(metrics.netRatePerKm)}/km"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        }
        container.addView(title)
        container.addView(detail)
        evaluation.metrics.pickupWarning?.let { warning ->
            val pickup = TextView(context).apply {
                text = warning
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            }
            container.addView(pickup)
        }
        return container
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    private fun money(value: Double): String {
        val sign = if (value < 0) "-" else ""
        return sign + "\$" + String.format(Locale.US, "%.2f", abs(value))
    }
}
