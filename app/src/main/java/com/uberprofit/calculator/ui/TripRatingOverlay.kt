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
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.uberprofit.calculator.domain.CompletedTripRecord
import com.uberprofit.calculator.domain.PaymentMatch
import com.uberprofit.calculator.domain.TripRating
import com.uberprofit.calculator.domain.TripRatingPolicy
import com.uberprofit.calculator.service.UberAccessibilityService

/**
 * Small clickable overlay shown right after a trip completes. It shows the real trip pay,
 * compares it with the estimate and asks for a 1-5 star rating: 5 stars saves immediately,
 * lower ratings require a quick reason chip and accept an optional comment.
 */
class TripRatingOverlay(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var overlayView: View? = null
    private var attachedWindowManager: WindowManager? = null
    private var isAttached = false

    @Volatile
    private var lastBounds: Rect? = null

    fun getScreenBounds(): Rect? = lastBounds

    fun show(record: CompletedTripRecord, tripCountToday: Int, onRated: (TripRating) -> Unit) {
        mainHandler.post { showInternal(record, tripCountToday, onRated) }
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
        val windowWidth = minOf((metrics.widthPixels * 0.92f).toInt(), (360 * density).toInt())
        val paymentMatch = TripRatingPolicy.paymentMatch(record.estimatedPay, record.actualPay)

        var selectedStars = 0
        var selectedReason: String? = null
        var completed = false
        lateinit var saveButton: Button
        lateinit var renderFormVisibility: () -> Unit
        lateinit var finish: () -> Unit

        val root = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16, density), dp(14, density), dp(16, density), dp(12, density))
            background = roundedBackground("#0F172A", "#334155", 18f * density, 1.5f * density)
            isFocusableInTouchMode = true
        }

        val title = TextView(appContext).apply {
            text = "🏁 Viaje finalizado"
            setTextColor(Color.WHITE)
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        val tripCountText = TextView(appContext).apply {
            text = "Viaje #$tripCountToday de hoy"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(3, density), 0, 0)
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
            textSize = 20f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(4, density), 0, 0)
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
            textSize = 12.5f
            setPadding(0, dp(2, density), 0, 0)
        }
        val payInputField = EditText(appContext).apply {
            hint = "¿Cuánto te pagaron? (opcional)"
            setHintTextColor(Color.parseColor("#94A3B8"))
            setTextColor(Color.WHITE)
            textSize = 12.5f
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            maxLines = 1
            visibility = if (payUnknown) View.VISIBLE else View.GONE
            setPadding(dp(10, density), dp(8, density), dp(10, density), dp(8, density))
            background = roundedBackground("#1E293B", "#475569", 10f * density, 1f)
        }

        val starsRow = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(8, density), 0, dp(4, density))
        }
        val starViews = ArrayList<TextView>(5)
        for (i in 1..5) {
            val star = TextView(appContext).apply {
                text = "☆"
                textSize = 32f
                setTextColor(Color.parseColor("#FBBF24"))
                gravity = Gravity.CENTER
                setPadding(dp(8, density), 0, dp(8, density), 0)
                setOnClickListener {
                    if (completed) return@setOnClickListener
                    selectedStars = i
                    for (j in starViews.indices) {
                        val active = j < selectedStars
                        starViews[j].text = if (active) "★" else "☆"
                        starViews[j].setTextColor(
                            if (active) Color.parseColor("#FBBF24") else Color.parseColor("#475569")
                        )
                    }
                    renderFormVisibility()
                }
            }
            starViews.add(star)
            starsRow.addView(star)
        }

        val form = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val reasonLabel = TextView(appContext).apply {
            text = "Elegí un motivo rápido"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 12f
            setPadding(0, dp(6, density), 0, dp(4, density))
        }
        val reasonScroll = HorizontalScrollView(appContext).apply {
            isHorizontalScrollBarEnabled = false
        }
        val reasonRow = LinearLayout(appContext).apply { orientation = LinearLayout.HORIZONTAL }
        val reasonViews = ArrayList<Pair<TextView, String>>()
        for (option in TripRatingPolicy.REASONS) {
            val chip = TextView(appContext).apply {
                text = option.label
                textSize = 12f
                setTextColor(Color.WHITE)
                setPadding(dp(10, density), dp(6, density), dp(10, density), dp(6, density))
                background = roundedBackground("#334155", "#475569", 14f * density, 1f)
                setOnClickListener {
                    if (completed) return@setOnClickListener
                    selectedReason = option.code
                    for ((view, code) in reasonViews) {
                        val active = code == selectedReason
                        view.background = roundedBackground(
                            if (active) "#F59E0B" else "#334155",
                            if (active) "#F59E0B" else "#475569",
                            14f * density,
                            1f
                        )
                        view.setTextColor(if (active) Color.parseColor("#0F172A") else Color.WHITE)
                    }
                    saveButton.isEnabled = TripRatingPolicy.canSubmit(selectedStars, selectedReason)
                    saveButton.alpha = if (saveButton.isEnabled) 1f else 0.45f
                }
            }
            reasonViews.add(chip to option.code)
            reasonRow.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(6, density) })
        }
        reasonScroll.addView(reasonRow)
        val commentField = EditText(appContext).apply {
            hint = "Comentario (opcional)"
            setHintTextColor(Color.parseColor("#94A3B8"))
            setTextColor(Color.WHITE)
            textSize = 12.5f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            maxLines = 3
            minLines = 2
            setPadding(dp(10, density), dp(8, density), dp(10, density), dp(8, density))
            background = roundedBackground("#1E293B", "#475569", 10f * density, 1f)
        }
        val detailsContainer = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
        }
        val buttons = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(8, density), 0, 0)
        }
        val laterButton = Button(appContext).apply {
            text = "Ahora no"
            textSize = 12f
            isAllCaps = false
            setTextColor(Color.parseColor("#CBD5E1"))
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { hide() }
        }
        saveButton = Button(appContext).apply {
            text = "Guardar"
            textSize = 12f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBackground("#10B981", "#10B981", 12f * density, 0f)
            isEnabled = false
            alpha = 0.45f
            setOnClickListener {
                if (!completed && TripRatingPolicy.canSubmit(selectedStars, selectedReason)) finish()
            }
        }
        buttons.addView(laterButton)
        buttons.addView(saveButton)

        detailsContainer.addView(reasonLabel)
        detailsContainer.addView(reasonScroll)
        detailsContainer.addView(commentField)
        form.addView(detailsContainer)
        form.addView(buttons)

        root.addView(title)
        root.addView(tripCountText)
        root.addView(payText)
        root.addView(compareText)
        root.addView(payInputField)
        root.addView(starsRow)
        root.addView(form)

        renderFormVisibility = {
            form.visibility = if (selectedStars in 1..5) View.VISIBLE else View.GONE
            detailsContainer.visibility = if (selectedStars in 1..4) View.VISIBLE else View.GONE
            saveButton.text = if (selectedStars == 5) "Guardar 5★" else "Guardar"
            saveButton.isEnabled = TripRatingPolicy.canSubmit(selectedStars, selectedReason)
            saveButton.alpha = if (saveButton.isEnabled) 1f else 0.45f
        }

        finish = {
            if (!completed) {
                completed = true
                val reportedPay = if (payUnknown) {
                    payInputField.text?.toString()?.trim()?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it > 0.0 }
                } else {
                    null
                }
                val rating = TripRating(
                    stars = selectedStars,
                    reasonCode = if (selectedStars == 5) null else selectedReason,
                    comment = if (selectedStars == 5) null else TripRatingPolicy.normalizeComment(commentField.text?.toString()),
                    paymentMatch = paymentMatch,
                    reportedActualPay = reportedPay
                )
                removeOverlay()
                Toast.makeText(appContext, "⭐ Calificación guardada", Toast.LENGTH_SHORT).show()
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
            .getSystemService(android.content.Context.WINDOW_SERVICE) as WindowManager
        try {
            wm.addView(root, params)
            overlayView = root
            attachedWindowManager = wm
            isAttached = true
            root.post { updateBounds() }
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
