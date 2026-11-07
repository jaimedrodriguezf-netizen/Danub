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
import com.uberprofit.calculator.domain.SafetySecurityGuard
import com.uberprofit.calculator.domain.TripEvaluation
import com.uberprofit.calculator.domain.ZoneTier
import java.util.Locale

/**
 * Overlay liviano a pantalla completa que dibuja un marco físico redondeado
 * sobre la tarjeta de oferta activa de Uber junto con insignias superiores
 * indicativas de rentabilidad ($/km · $/h con 2 decimales), desglose de viaje y alertas.
 */
class CardBorderOverlay(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var canvasView: BorderCanvasView? = null
    private var isAttached = false

    data class CanvasPill(
        val text: String,
        val bgColor: Int,
        val textColor: Int = Color.WHITE,
        val textSizeSp: Float = 12f
    )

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
            // Formateo estricto con 2 decimales en $/km y $/h
            val profitLabel = String.format(Locale.US, "$%.2f/km · $%.2f/h", grossPerKm, hourly)

            val pills = mutableListOf<CanvasPill>()

            // 1. Alerta de Seguridad o Zona Peligro / No retorno (si aplica)
            val safety = evaluation.safety
            val alertLabel = when {
                safety?.isCash == true -> "⚠️ PAGO EN EFECTIVO"
                safety?.hasMultipleStops == true -> "⚠️ MÚLTIPLES PARADAS"
                safety?.matchedDangerZone != null -> "🔴 PELIGRO: ${safety.matchedDangerZone!!.uppercase(Locale.US)}"
                safety?.matchedNoReturnZone != null -> "🚫 NO RETORNO: ${safety.matchedNoReturnZone!!.uppercase(Locale.US)}"
                safety?.zoneTier == ZoneTier.COMMERCIAL_BARS -> "⭐ ZONA COMERCIAL"
                else -> null
            }
            if (alertLabel != null) {
                val alertBg = if (alertLabel.startsWith("⭐")) Color.parseColor("#059669") else Color.parseColor("#DC2626")
                pills.add(CanvasPill(text = alertLabel, bgColor = alertBg, textSizeSp = 11.5f))
            }

            // 2. Desglose de Distancia y Tiempos (Recogida y Viaje)
            val offer = evaluation.offer
            val distanceLabel = when {
                offer.pickupDistanceKm > 0.0 && offer.tripDistanceKm > 0.0 ->
                    String.format(Locale.US, "🚗 Rec: %.1fk (%dm) · Viaje: %.1fk (%dm)", offer.pickupDistanceKm, offer.pickupDurationMinutes, offer.tripDistanceKm, offer.tripDurationMinutes)
                offer.pickupDistanceKm > 0.0 && offer.totalDistanceKm > 0.0 ->
                    String.format(Locale.US, "🚗 Rec: %.1fk (%dm) · Total: %.1fk (%dm)", offer.pickupDistanceKm, offer.pickupDurationMinutes, offer.totalDistanceKm, offer.totalDurationMinutes)
                offer.totalDistanceKm > 0.0 ->
                    String.format(Locale.US, "🚗 Total: %.1f km (%d min)", offer.totalDistanceKm, offer.totalDurationMinutes)
                else -> null
            }
            if (distanceLabel != null) {
                pills.add(CanvasPill(text = distanceLabel, bgColor = Color.parseColor("#1E293B"), textColor = Color.parseColor("#38BDF8"), textSizeSp = 11.5f))
            }

            // 3. Píldora principal de rentabilidad ($/km · $/h)
            pills.add(CanvasPill(text = profitLabel, bgColor = color, textColor = Color.WHITE, textSizeSp = 13f))

            canvasView?.update(bounds, color, pills)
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
        private var activePills: List<CanvasPill> = emptyList()

        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 10f * context.resources.displayMetrics.density
        }

        private val pillBackgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            isFakeBoldText = true
        }

        fun update(bounds: Rect, color: Int, pills: List<CanvasPill>) {
            cardBounds = Rect(bounds)
            strokeColor = color
            activePills = pills
            borderPaint.color = color
            visibility = VISIBLE
            invalidate()
        }

        fun clear() {
            cardBounds = null
            activePills = emptyList()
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

            // 1. Marco redondeado sobre la tarjeta nativa de Uber
            val cornerRadius = 24f * density
            canvas.drawRoundRect(rectF, cornerRadius, cornerRadius, borderPaint)

            // 2. Insignias / Cápsulas apiladas verticalmente justo arriba de la tarjeta
            if (activePills.isNotEmpty()) {
                val pillHeight = 22f * density
                val gap = 4f * density
                var currentPillTop = bounds.top - (pillHeight + 4f * density)

                // Dibujar desde la píldora inferior (la más cercana al borde) hacia arriba
                for (pill in activePills.reversed()) {
                    val pTop = currentPillTop.coerceAtLeast(24f * density)
                    textPaint.textSize = pill.textSizeSp * context.resources.displayMetrics.scaledDensity
                    val textWidth = textPaint.measureText(pill.text)
                    val pillPaddingHorizontal = 12f * density
                    val pillWidth = textWidth + (pillPaddingHorizontal * 2f)

                    val pillLeft = (bounds.centerX() - (pillWidth / 2f)).coerceAtLeast(16f * density)
                    val pillRect = RectF(pillLeft, pTop, pillLeft + pillWidth, pTop + pillHeight)

                    pillBackgroundPaint.color = pill.bgColor
                    canvas.drawRoundRect(pillRect, pillHeight / 2f, pillHeight / 2f, pillBackgroundPaint)

                    textPaint.color = pill.textColor
                    val textX = pillLeft + pillPaddingHorizontal
                    val textBaseline = pTop + (pillHeight / 2f) - ((textPaint.descent() + textPaint.ascent()) / 2f)
                    canvas.drawText(pill.text, textX, textBaseline, textPaint)

                    currentPillTop -= (pillHeight + gap)
                }
            }
        }
    }
}
