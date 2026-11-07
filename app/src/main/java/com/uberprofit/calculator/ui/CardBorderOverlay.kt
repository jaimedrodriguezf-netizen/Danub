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
 * Overlay liviano a pantalla completa que dibuja una línea o marco redondeado
 * sobre la tarjeta de oferta activa de Uber junto con dos líneas superiores indicativas:
 * Línea 1 (Arriba): [ Tipo de Zona ] · [ Nombre del Sector ]
 * Línea 2 (Abajo):  [ Recogida ] · [ $/km ] · [ $/h ] (2 decimales exactos)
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

            // 1. Color de categoría y borde según Modo Rendimiento
            val metricsColor = when (evaluation.category) {
                Category.GREAT -> Color.parseColor("#10B981") // Verde Esmeralda
                Category.GOOD -> Color.parseColor("#38BDF8")  // Celeste / Cian
                Category.ACCEPTABLE -> Color.parseColor("#F59E0B") // Ámbar / Naranja
                Category.POOR -> Color.parseColor("#EF4444") // Rojo
                Category.UNKNOWN -> Color.parseColor("#64748B") // Gris
            }

            // 2. Línea 1: Zona y Nombre del Sector
            val safety = evaluation.safety
            val sectorName = safety?.matchedDangerZone
                ?: safety?.matchedNoReturnZone
                ?: safety?.matchedGoodZone
                ?: safety?.matchedResidentialZone
                ?: safety?.matchedMountainZone

            val (zoneTag, zoneColor) = when {
                safety?.matchedDangerZone != null -> "🔴 PELIGRO" to Color.parseColor("#EF4444")
                safety?.matchedNoReturnZone != null -> "🚫 NO RETORNO" to Color.parseColor("#EA580C")
                safety?.zoneTier == ZoneTier.COMMERCIAL_BARS -> "🟢 COMER" to Color.parseColor("#10B981")
                safety?.zoneTier == ZoneTier.RESIDENTIAL -> "🟠 RESID" to Color.parseColor("#F59E0B")
                else -> "🟢 ZONA" to Color.parseColor("#10B981")
            }

            val zoneLabel = if (!sectorName.isNullOrBlank()) {
                "$zoneTag · ${sectorName.uppercase(Locale.US)}"
            } else {
                zoneTag
            }

            // 3. Línea 2: [ Recogida ] · [ $/km ] · [ $/h ] con 2 decimales
            val pDist = evaluation.offer.pickupDistanceKm
            val pMin = evaluation.offer.pickupDurationMinutes
            val pickupPart = when {
                pDist > 0.0 && pMin > 0 -> String.format(Locale.US, "%.1fk %dm", pDist, pMin)
                pMin > 0 -> "${pMin}m"
                pDist > 0.0 -> String.format(Locale.US, "%.1fk", pDist)
                else -> "--m"
            }

            val grossPerKm = evaluation.metrics.grossRatePerKm
            val hourly = evaluation.metrics.effectiveHourlyRate
            val metricsLabel = String.format(Locale.US, "%s · $%.2f/km · $%.2f/h", pickupPart, grossPerKm, hourly)

            canvasView?.update(
                bounds = bounds,
                strokeColor = metricsColor,
                zoneLabel = zoneLabel,
                zoneColor = zoneColor,
                metricsLabel = metricsLabel,
                metricsColor = metricsColor
            )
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
        private var zoneLabel: String = ""
        private var zoneColor: Int = Color.TRANSPARENT
        private var metricsLabel: String = ""
        private var metricsColor: Int = Color.TRANSPARENT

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

        fun update(
            bounds: Rect,
            strokeColor: Int,
            zoneLabel: String,
            zoneColor: Int,
            metricsLabel: String,
            metricsColor: Int
        ) {
            cardBounds = Rect(bounds)
            this.strokeColor = strokeColor
            this.zoneLabel = zoneLabel
            this.zoneColor = zoneColor
            this.metricsLabel = metricsLabel
            this.metricsColor = metricsColor
            borderPaint.color = strokeColor
            visibility = VISIBLE
            invalidate()
        }

        fun clear() {
            cardBounds = null
            zoneLabel = ""
            metricsLabel = ""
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

            val pillHeight = 22f * density
            val pillPaddingHorizontal = 12f * density

            // 2. Línea 1 (Arriba): [ Tipo de Zona ] · [ Nombre del Sector ]
            if (zoneLabel.isNotEmpty()) {
                textPaint.textSize = 11.5f * context.resources.displayMetrics.scaledDensity
                val zTextWidth = textPaint.measureText(zoneLabel)
                val zPillWidth = zTextWidth + (pillPaddingHorizontal * 2f)
                val zPillLeft = (bounds.centerX() - (zPillWidth / 2f)).coerceAtLeast(16f * density)
                val zPillTop = (bounds.top - (pillHeight * 2f) - (8f * density)).coerceAtLeast(24f * density)
                val zRect = RectF(zPillLeft, zPillTop, zPillLeft + zPillWidth, zPillTop + pillHeight)

                pillBackgroundPaint.color = zoneColor
                canvas.drawRoundRect(zRect, pillHeight / 2f, pillHeight / 2f, pillBackgroundPaint)

                textPaint.color = Color.WHITE
                val zTextX = zPillLeft + pillPaddingHorizontal
                val zTextBaseline = zPillTop + (pillHeight / 2f) - ((textPaint.descent() + textPaint.ascent()) / 2f)
                canvas.drawText(zoneLabel, zTextX, zTextBaseline, textPaint)
            }

            // 3. Línea 2 (Abajo, justo sobre el borde): [ Recogida ] · [ $/km ] · [ $/h ]
            if (metricsLabel.isNotEmpty()) {
                textPaint.textSize = 12.5f * context.resources.displayMetrics.scaledDensity
                val mTextWidth = textPaint.measureText(metricsLabel)
                val mPillWidth = mTextWidth + (pillPaddingHorizontal * 2f)
                val mPillLeft = (bounds.centerX() - (mPillWidth / 2f)).coerceAtLeast(16f * density)
                val mPillTop = (bounds.top - pillHeight - (4f * density)).coerceAtLeast(24f * density)
                val mRect = RectF(mPillLeft, mPillTop, mPillLeft + mPillWidth, mPillTop + pillHeight)

                pillBackgroundPaint.color = metricsColor
                canvas.drawRoundRect(mRect, pillHeight / 2f, pillHeight / 2f, pillBackgroundPaint)

                textPaint.color = Color.WHITE
                val mTextX = mPillLeft + pillPaddingHorizontal
                val mTextBaseline = mPillTop + (pillHeight / 2f) - ((textPaint.descent() + textPaint.ascent()) / 2f)
                canvas.drawText(metricsLabel, mTextX, mTextBaseline, textPaint)
            }
        }
    }
}
