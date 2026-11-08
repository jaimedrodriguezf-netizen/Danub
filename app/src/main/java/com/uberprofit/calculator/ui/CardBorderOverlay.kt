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
 * sobre la tarjeta de oferta activa de Uber junto con dos líneas superiores indicativas:
 * Línea 1 (Arriba): [ Tipo de Zona ] · [ Nombre del Sector ] (color de zona)
 * Línea 2 (Abajo):  [ Recogida ]   [ $/km ]   [ $/h ] (3 chips horizontales con colores independientes de Modo Rendimiento)
 */
class CardBorderOverlay(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var canvasView: BorderCanvasView? = null
    private var isAttached = false

    data class MetricChip(
        val text: String,
        val color: Int
    )

    fun showCardBorder(bounds: Rect, evaluation: TripEvaluation) {
        if (!Settings.canDrawOverlays(context)) return

        mainHandler.post {
            ensureViewAttached()

            // 1. Color general del marco según veredicto de rentabilidad
            val strokeColor = when (evaluation.category) {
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

            val isCiclopaseo = safety?.isCiclopaseoCorridor == true ||
                (com.uberprofit.calculator.domain.QuitoCiclopaseoGuard.isCiclopaseoActive() &&
                 com.uberprofit.calculator.domain.QuitoCiclopaseoGuard.touchesCiclopaseoCorridor(evaluation.offer.rawText))

            val (zoneTag, zoneColor) = when {
                isCiclopaseo -> "🚲 CICLOPASEO" to Color.parseColor("#EA580C")
                safety?.matchedDangerZone != null -> "🔴 PELIGRO" to Color.parseColor("#EF4444")
                safety?.matchedNoReturnZone != null -> "🚫 NO RETORNO" to Color.parseColor("#EA580C")
                safety?.zoneTier == ZoneTier.COMMERCIAL_BARS -> "🟢 COMER" to Color.parseColor("#10B981")
                safety?.zoneTier == ZoneTier.RESIDENTIAL -> "🟠 RESID" to Color.parseColor("#F59E0B")
                else -> "🟢 ZONA" to Color.parseColor("#10B981")
            }

            val zoneLabel = if (isCiclopaseo) {
                "🚲 CICLOPASEO · CORREDOR CERRADO"
            } else if (!sectorName.isNullOrBlank()) {
                "$zoneTag · ${sectorName.uppercase(Locale.US)}"
            } else {
                zoneTag
            }

            // 3. Línea 2: 3 Chips independientes con sus colores exactos de los RangeSliders de 2 pulgares
            val priceMin = MainActivity.getRendimientoPriceMin(context).toDouble()
            val priceTarget = MainActivity.getRendimientoTargetPrice(context).toDouble()

            val hourlyMin = MainActivity.getRendimientoHourlyMin(context).toDouble()
            val hourlyTarget = MainActivity.getCostConfig(context).targetHourlyRate

            val pickupGreenKm = MainActivity.getRendimientoPickupGreen(context).toDouble()
            val pickupMaxKm = MainActivity.getCostConfig(context).maxPickupDistanceKm
            val pickupGreenMin = MainActivity.getRendimientoPickupGreenTime(context)
            val pickupMaxMin = MainActivity.getRendimientoPickupMaxTime(context)
            val isDangerZone = safety?.matchedDangerZone != null

            // Chip A: Recogida al cliente (2 pulgares configurables: Cerca <= green, Normal <= max, Lejos > max)
            val pDist = evaluation.offer.pickupDistanceKm
            val pMin = evaluation.offer.pickupDurationMinutes
            val isDistGreen = (pDist > 0.0 && pDist <= pickupGreenKm) || pDist <= 0.0
            val isDistMax = (pDist > 0.0 && pDist <= pickupMaxKm) || pDist <= 0.0
            val isTimeGreen = (pMin > 0 && pMin <= pickupGreenMin) || pMin <= 0
            val isTimeMax = (pMin > 0 && pMin <= pickupMaxMin) || pMin <= 0

            val pickupColor = when {
                isDangerZone -> Color.parseColor("#EF4444")
                isDistGreen && isTimeGreen -> Color.parseColor("#10B981") // Verde (Nivel Alto / Cerca)
                isDistMax && isTimeMax -> Color.parseColor("#F59E0B")     // Ámbar (Nivel Medio / Aceptable)
                else -> Color.parseColor("#EF4444")                       // Rojo (Nivel Bajo / Lejos o tráfico)
            }
            val pickupText = when {
                pDist > 0.0 && pMin > 0 -> String.format(Locale.US, "%.1fk %dm", pDist, pMin)
                pMin > 0 -> "${pMin}m"
                pDist > 0.0 -> String.format(Locale.US, "%.1fk", pDist)
                else -> "--m"
            }

            // Chip B: Tarifa por KM ($/km con 2 pulgares: Bajo < min, Medio min..target, Alto >= target)
            val grossPerKm = evaluation.metrics.grossRatePerKm
            val rateColor = when {
                isDangerZone -> Color.parseColor("#EF4444")
                grossPerKm >= priceTarget -> Color.parseColor("#10B981") // Verde (Nivel Alto)
                grossPerKm >= priceMin -> Color.parseColor("#F59E0B")    // Ámbar (Nivel Medio)
                else -> Color.parseColor("#EF4444")                      // Rojo (Nivel Bajo)
            }
            val rateText = String.format(Locale.US, "$%.2f/km", grossPerKm)

            // Chip C: Ritmo por Hora ($/h con 2 pulgares: Bajo < min, Medio min..target, Alto >= target)
            val hourly = evaluation.metrics.effectiveHourlyRate
            val hourlyColor = when {
                isDangerZone -> Color.parseColor("#EF4444")
                hourly >= hourlyTarget -> Color.parseColor("#10B981")  // Verde (Nivel Alto)
                hourly >= hourlyMin -> Color.parseColor("#F59E0B")     // Ámbar (Nivel Medio)
                else -> Color.parseColor("#EF4444")                    // Rojo (Nivel Bajo)
            }
            val hourlyText = String.format(Locale.US, "$%.2f/h", hourly)

            val chips = listOf(
                MetricChip(pickupText, pickupColor),
                MetricChip(rateText, rateColor),
                MetricChip(hourlyText, hourlyColor)
            )

            canvasView?.update(
                bounds = bounds,
                strokeColor = strokeColor,
                zoneLabel = zoneLabel,
                zoneColor = zoneColor,
                metricChips = chips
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

    @Suppress("DEPRECATION")
    private class BorderCanvasView(context: Context) : View(context) {

        private var cardBounds: Rect? = null
        private var strokeColor: Int = Color.TRANSPARENT
        private var zoneLabel: String = ""
        private var zoneColor: Int = Color.TRANSPARENT
        private var metricChips: List<MetricChip> = emptyList()

        // Reusable RectF instances to guarantee 0% GC allocations on every onDraw call
        private val cardRectF = RectF()
        private val zonePillRectF = RectF()
        private val chipRectF = RectF()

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
            metricChips: List<MetricChip>
        ) {
            cardBounds = Rect(bounds)
            this.strokeColor = strokeColor
            this.zoneLabel = zoneLabel
            this.zoneColor = zoneColor
            this.metricChips = ArrayList(metricChips)
            borderPaint.color = strokeColor
            visibility = VISIBLE
            invalidate()
        }

        fun clear() {
            cardBounds = null
            zoneLabel = ""
            metricChips = emptyList()
            visibility = GONE
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val bounds = cardBounds ?: return
            if (bounds.width() <= 0 || bounds.height() <= 0) return

            val density = context.resources.displayMetrics.density
            val offset = borderPaint.strokeWidth / 2f
            cardRectF.set(
                bounds.left + offset,
                bounds.top + offset,
                bounds.right - offset,
                bounds.bottom - offset
            )

            // 1. Marco redondeado sobre la tarjeta de Uber
            val cornerRadius = 24f * density
            canvas.drawRoundRect(cardRectF, cornerRadius, cornerRadius, borderPaint)

            val pillHeight = 22f * density
            val pillPaddingHorizontal = 12f * density

            // 2. Línea 1 (Arriba): [ Tipo de Zona ] · [ Nombre del Sector ]
            if (zoneLabel.isNotEmpty()) {
                textPaint.textSize = 11.5f * context.resources.displayMetrics.scaledDensity
                val zTextWidth = textPaint.measureText(zoneLabel)
                val zPillWidth = zTextWidth + (pillPaddingHorizontal * 2f)
                val zPillLeft = (bounds.centerX() - (zPillWidth / 2f)).coerceAtLeast(16f * density)
                val zPillTop = (bounds.top - (pillHeight * 2f) - (8f * density)).coerceAtLeast(24f * density)
                zonePillRectF.set(zPillLeft, zPillTop, zPillLeft + zPillWidth, zPillTop + pillHeight)

                pillBackgroundPaint.color = zoneColor
                canvas.drawRoundRect(zonePillRectF, pillHeight / 2f, pillHeight / 2f, pillBackgroundPaint)

                textPaint.color = Color.WHITE
                val zTextX = zPillLeft + pillPaddingHorizontal
                val zTextBaseline = zPillTop + (pillHeight / 2f) - ((textPaint.descent() + textPaint.ascent()) / 2f)
                canvas.drawText(zoneLabel, zTextX, zTextBaseline, textPaint)
            }

            // 3. Línea 2 (Abajo, sobre el borde): [ Chip Recogida ]   [ Chip $/km ]   [ Chip $/h ]
            val chips = metricChips
            if (chips.isNotEmpty()) {
                textPaint.textSize = 12f * context.resources.displayMetrics.scaledDensity
                val chipPadX = 9f * density
                val chipGap = 5f * density

                // Medir ancho de cada chip
                val chipWidths = chips.map { chip ->
                    textPaint.measureText(chip.text) + (chipPadX * 2f)
                }
                val totalChipsWidth = chipWidths.sum() + ((chips.size - 1) * chipGap)

                var currentLeft = (bounds.centerX() - (totalChipsWidth / 2f)).coerceAtLeast(12f * density)
                val line2Top = (bounds.top - pillHeight - (4f * density)).coerceAtLeast(24f * density)

                for (i in chips.indices) {
                    val chip = chips[i]
                    val w = chipWidths[i]
                    chipRectF.set(currentLeft, line2Top, currentLeft + w, line2Top + pillHeight)

                    pillBackgroundPaint.color = chip.color
                    canvas.drawRoundRect(chipRectF, pillHeight / 2f, pillHeight / 2f, pillBackgroundPaint)

                    textPaint.color = Color.WHITE
                    val cTextX = currentLeft + chipPadX
                    val cTextBaseline = line2Top + (pillHeight / 2f) - ((textPaint.descent() + textPaint.ascent()) / 2f)
                    canvas.drawText(chip.text, cTextX, cTextBaseline, textPaint)

                    currentLeft += (w + chipGap)
                }
            }
        }
    }
}
