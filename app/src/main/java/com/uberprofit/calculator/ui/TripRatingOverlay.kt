package com.uberprofit.calculator.ui

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.uberprofit.calculator.domain.CompletedTripRecord
import com.uberprofit.calculator.domain.PaymentMatch
import com.uberprofit.calculator.domain.TripRating
import com.uberprofit.calculator.domain.TripRatingPolicy
import com.uberprofit.calculator.service.UberAccessibilityService

/**
 * Compact clickable overlay shown right after a trip completes. It shows the real trip pay,
 * compares it with the estimate and asks for a quick 👍/👎 rating. Thumbs-up saves 5 stars
 * immediately; thumbs-down reveals four quick reason buttons and saves 1 star in one tap.
 * While a new offer is on screen the overlay is suppressed (kept alive, not destroyed) so it
 * never blocks the incoming trip card.
 */
class TripRatingOverlay(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var overlayView: View? = null
    private var attachedWindowManager: WindowManager? = null
    private var isAttached = false

    @Volatile
    private var suppressedForOffer = false

    @Volatile
    private var lastBounds: Rect? = null

    fun getScreenBounds(): Rect? = lastBounds

    fun show(record: CompletedTripRecord, tripCountToday: Int, onRated: (TripRating) -> Unit) {
        mainHandler.post { showInternal(record, tripCountToday, onRated) }
    }

    /**
     * Hides the card while an offer card/notification is active without losing the pending
     * rating state; [setSuppressedForOffer] false restores it.
     */
    fun setSuppressedForOffer(suppressed: Boolean) {
        mainHandler.post {
            suppressedForOffer = suppressed
            val view = overlayView
            if (suppressed) {
                lastBounds = null
                view?.visibility = View.GONE
            } else if (view != null && isAttached) {
                view.visibility = View.VISIBLE
                view.post { updateBounds() }
            }
        }
    }

    fun hide() {
        mainHandler.post { removeOverlay() }
    }

    fun destroy() {
        mainHandler.post { removeOverlay() }
    }

    private fun showInternal(record: CompletedTripRecord, tripCountToday: Int, onRated: (TripRating) -> Unit) {
        val type = desiredOverlayType() ?: return
        removeOverlay()

        val density = appContext.resources.displayMetrics.density
        val metrics = appContext.resources.displayMetrics
        val windowWidth = minOf((metrics.widthPixels * 0.90f).toInt(), (330 * density).toInt())
        val paymentMatch = TripRatingPolicy.paymentMatch(record.estimatedPay, record.actualPay)

        var completed = false
        lateinit var finishWith: (Int, String?) -> Unit
        lateinit var negativeContainer: LinearLayout
        lateinit var badButton: TextView

        val root = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14, density), dp(10, density), dp(14, density), dp(8, density))
            background = roundedBackground("#0F172A", "#334155", 16f * density, 1.5f * density)
            isFocusableInTouchMode = true
        }

        val title = TextView(appContext).apply {
            text = "🏁 Viaje #$tripCountToday de hoy"
            setTextColor(Color.WHITE)
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        val payUnknown = record.actualPay <= 0.0 && record.estimatedPay <= 0.0
        val shownPay = if (record.actualPay > 0.0) record.actualPay else record.estimatedPay
        val payText = TextView(appContext).apply {
            text = if (shownPay > 0.0) {
                "Tu viaje fue por ${TripRatingPolicy.formatPay(shownPay)}"
            } else {
                "Pago no detectado"
            }
            setTextColor(Color.parseColor("#FDE68A"))
            textSize = 18f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(3, density), 0, 0)
        }
        val compareText = TextView(appContext).apply {
            text = TripRatingPolicy.paymentSummary(record.estimatedPay, record.actualPay, paymentMatch)
            setTextColor(
                when (paymentMatch) {
                    PaymentMatch.SAME -> Color.parseColor("#10B981")
                    PaymentMatch.MORE -> Color.parseColor("#F59E0B")
                    PaymentMatch.LESS -> Color.parseColor("#F87171")
                    PaymentMatch.UNKNOWN -> Color.parseColor("#94A3B8")
                }
            )
            textSize = 11.5f
            setPadding(0, dp(1, density), 0, 0)
        }
        val payInputField = EditText(appContext).apply {
            hint = "¿Cuánto te pagaron? (opcional)"
            setHintTextColor(Color.parseColor("#94A3B8"))
            setTextColor(Color.WHITE)
            textSize = 12f
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            maxLines = 1
            visibility = if (payUnknown) View.VISIBLE else View.GONE
            setPadding(dp(10, density), dp(7, density), dp(10, density), dp(7, density))
            background = roundedBackground("#1E293B", "#475569", 10f * density, 1f)
        }

        fun optionButton(
            textValue: String,
            fill: String,
            textColor: String,
            textSizeSp: Float,
            onClick: () -> Unit
        ): TextView = TextView(appContext).apply {
            text = textValue
            textSize = textSizeSp
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(Color.parseColor(textColor))
            gravity = Gravity.CENTER
            setPadding(dp(8, density), dp(9, density), dp(8, density), dp(9, density))
            background = roundedBackground(fill, fill, 12f * density, 1f * density)
            setOnClickListener { onClick() }
        }

        val goodButton = optionButton("👍 Bueno", "#10B981", "#FFFFFF", 14f) {
            finishWith(5, null)
        }
        badButton = optionButton("👎 Malo", "#B91C1C", "#FFFFFF", 14f) {
            if (!completed) {
                badButton.background = roundedBackground("#EF4444", "#FCA5A5", 12f * density, 1f * density)
                negativeContainer.visibility = View.VISIBLE
            }
        }
        val quickRow = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8, density), 0, 0)
        }
        quickRow.addView(goodButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(4, density)
        })
        quickRow.addView(badButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(4, density)
        })

        negativeContainer = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(6, density), 0, 0)
        }
        val negativeLabel = TextView(appContext).apply {
            text = "¿Por qué fue malo?"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 11.5f
            setPadding(0, 0, 0, dp(3, density))
        }
        negativeContainer.addView(negativeLabel)
        for (rowOptions in TripRatingPolicy.QUICK_REASONS.chunked(2)) {
            val rowView = LinearLayout(appContext).apply { orientation = LinearLayout.HORIZONTAL }
            for (option in rowOptions) {
                val chip = optionButton(option.label, "#334155", "#FFFFFF", 11.5f) {
                    finishWith(1, option.code)
                }
                rowView.addView(chip, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(4, density)
                    marginStart = dp(4, density)
                    topMargin = dp(3, density)
                    bottomMargin = dp(3, density)
                })
            }
            negativeContainer.addView(rowView)
        }

        val laterRow = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(4, density), 0, 0)
        }
        val laterButton = TextView(appContext).apply {
            text = "Ahora no"
            textSize = 11.5f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(dp(8, density), dp(4, density), dp(8, density), dp(4, density))
            setOnClickListener { hide() }
        }
        laterRow.addView(laterButton)

        root.addView(title)
        root.addView(payText)
        root.addView(compareText)
        root.addView(payInputField)
        root.addView(quickRow)
        root.addView(negativeContainer)
        root.addView(laterRow)

        finishWith = { stars, reasonCode ->
            if (!completed) {
                completed = true
                val reportedPay = if (payUnknown) {
                    payInputField.text?.toString()?.trim()?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it > 0.0 }
                } else {
                    null
                }
                val rating = TripRating(
                    stars = stars,
                    reasonCode = reasonCode,
                    comment = null,
                    paymentMatch = paymentMatch,
                    reportedActualPay = reportedPay
                )
                removeOverlay()
                Toast.makeText(
                    appContext,
                    if (stars >= 5) "👍 Viaje bueno guardado" else "👎 Viaje malo guardado",
                    Toast.LENGTH_SHORT
                ).show()
                onRated(rating)
            }
        }

        root.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                hide()
                true
            } else false
        }

        val params = WindowManager.LayoutParams(
            windowWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = dp(72, density)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val wm = (UberAccessibilityService.overlayHostContext() ?: appContext)
            .getSystemService(Context.WINDOW_SERVICE) as WindowManager
        try {
            if (suppressedForOffer) {
                root.visibility = View.GONE
                lastBounds = null
            }
            wm.addView(root, params)
            overlayView = root
            attachedWindowManager = wm
            isAttached = true
            if (!suppressedForOffer) {
                root.post { updateBounds() }
            }
        } catch (_: Exception) {
            isAttached = false
        }
    }

    private fun removeOverlay() {
        lastBounds = null
        val view = overlayView
        val wm = attachedWindowManager
        if (view != null && isAttached) {
            try { wm?.removeViewImmediate(view) } catch (_: Exception) {}
        }
        overlayView = null
        attachedWindowManager = null
        isAttached = false
    }

    private fun updateBounds() {
        val view = overlayView ?: return
        if (!isAttached || view.visibility != View.VISIBLE) {
            lastBounds = null
            return
        }
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        val w = view.width.takeIf { it > 0 } ?: return
        val h = view.height.takeIf { it > 0 } ?: return
        lastBounds = Rect(location[0], location[1], location[0] + w, location[1] + h)
    }

    private fun desiredOverlayType(): Int? {
        return if (UberAccessibilityService.overlayHostContext() != null) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else if (Settings.canDrawOverlays(appContext)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
        } else {
            null
        }
    }

    private fun dp(value: Number, density: Float): Int = (value.toFloat() * density).toInt()

    private fun roundedBackground(fill: String, stroke: String, radius: Float, strokeWidth: Float): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(Color.parseColor(fill))
            setStroke(strokeWidth.toInt().coerceAtLeast(1), Color.parseColor(stroke))
            cornerRadius = radius
        }
    }
}
