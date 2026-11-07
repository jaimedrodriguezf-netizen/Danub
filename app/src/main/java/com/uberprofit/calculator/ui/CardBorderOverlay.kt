package com.uberprofit.calculator.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.uberprofit.calculator.domain.Category
import com.uberprofit.calculator.domain.TripEvaluation
import java.util.Locale

/**
 * Overlay liviano a pantalla completa que dibuja una línea o marco redondeado
 * sobre la tarjeta de oferta activa de Uber junto con una cápsula superior indicativa.
 */
class CardBorderOverlay(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var canvasView: BorderCanvasView? = null
    private var isAttached = false

    fun showCardBorder(bounds: Rect, evaluation: TripEvaluation) {
        if (!Settings.canDrawOverlays(context)) return

        mainHandler.post {
            ensureViewAttached()
            val color = when (evaluation.category) {
                Category.GREAT -> Color.parseColor("#10B981") // Verde Esmeralda
                Category.GOOD -> Color.parseColor("#38BDF8")  // Celeste / Cian
                Category.ACCEPTABLE -> Color.parseColor("#F59E0B") // Ámbar / Naranja
                Category.POOR -> Color.parseColor("#EF4444") // Rojo
                Category.UNKNOWN -> Color.parseColor("#64748B") // Gris
            }
            val grossPerKm = evaluation.metrics.grossRatePerKm
            val hourly = evaluation.metrics.effectiveHourlyRate
            val pickupKm = evaluation.offer.pickupDistanceKm
            val pickupMin = evaluation.offer.pickupDurationMinutes

            // Mismo formato original en una sola línea (con 2 decimales y datos de recogida)
            val label = if (pickupKm > 0.0) {
                String.format(Locale.US, "$%.2f/km · $%.2f/h · %.1fk %dm", grossPerKm, hourly, pickupKm, pickupMin)
            } else {
                String.format(Locale.US, "$%.2f/km · $%.2f/h", grossPerKm, hourly)
            }

            canvasView?.update(bounds, color, label)
        }
    }

    fun hideCardBorder() {
        mainHandler.post {
            canvasView?.clear()
        }
    }

    fun destroy() {
        mainHandler.post {
            canvasView?.let { view ->
                if (isAttached) {
                    try {
                        windowManager.removeView(view)
                    } catch (_: Exception) {}
                    isAttached = false
                }
            }
            canvasView = null
        }
    }

    private fun ensureViewAttached() {
        if (canvasView != null && isAttached) return

        val view = BorderCanvasView(context)
        canvasView = view

        val layoutParamsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            layoutParamsType,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        try {
            windowManager.addView(view, params)
            isAttached = true
        } catch (_: Exception) {
            isAttached = false
        }
    }

    private class BorderCanvasView(context: Context) : View(context) {

        private var cardBounds: Rect? = null
        private var strokeColor: Int = Color.TRANSPARENT
        private var pillLabel: String = ""

        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 10f * context.resources.displayMetrics.density
        }

        private val pillBackgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 12f * context.resources.displayMetrics.scaledDensity
            isFakeBoldText = true
        }

        fun update(bounds: Rect, color: Int, label: String) {
            cardBounds = Rect(bounds)
            strokeColor = color
            pillLabel = label
            borderPaint.color = color
            pillBackgroundPaint.color = color
            visibility = VISIBLE
            invalidate()
        }

        fun clear() {
            cardBounds = null
            visibility = GONE
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val bounds = cardBounds ?: return
            if (bounds.width() <= 0 || bounds.height() <= 0) return

            val density = context.resources.displayMetrics.density
            val offset = borderPaint.strokeWidth / 2f
            val rectF = RectF(
                bounds.left + offset,
                bounds.top + offset,
                bounds.right - offset,
                bounds.bottom - offset
            )

            // 1. Marco redondeado sobre la tarjeta de Uber
            val cornerRadius = 24f * density
            canvas.drawRoundRect(rectF, cornerRadius, cornerRadius, borderPaint)

            // 2. Línea / Cápsula indicativa centrada justo encima del borde superior de la tarjeta (1 sola línea)
            if (pillLabel.isNotEmpty()) {
                val textWidth = textPaint.measureText(pillLabel)
                val pillPaddingHorizontal = 12f * density
                val pillHeight = 22f * density
                val pillWidth = textWidth + (pillPaddingHorizontal * 2f)

                val pillLeft = (bounds.centerX() - (pillWidth / 2f)).coerceAtLeast(16f * density)
                val pillTop = (bounds.top - pillHeight - (4f * density)).coerceAtLeast(24f * density)
                val pillRect = RectF(pillLeft, pillTop, pillLeft + pillWidth, pillTop + pillHeight)

                canvas.drawRoundRect(pillRect, pillHeight / 2f, pillHeight / 2f, pillBackgroundPaint)

                val textX = pillLeft + pillPaddingHorizontal
                val textBaseline = pillTop + (pillHeight / 2f) - ((textPaint.descent() + textPaint.ascent()) / 2f)
                canvas.drawText(pillLabel, textX, textBaseline, textPaint)
            }
        }
    }
}
