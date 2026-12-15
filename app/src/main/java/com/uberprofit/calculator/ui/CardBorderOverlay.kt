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
import com.uberprofit.calculator.service.UberAccessibilityService
import com.uberprofit.calculator.util.AppLogger
import java.util.Locale

/**
 * Overlay liviano a pantalla completa que dibuja un marco físico redondeado
 * sobre la tarjeta de oferta activa de Uber junto con dos líneas superiores indicativas:
 * Línea 1 (Arriba): [ Tipo de Zona ] · [ Nombre del Sector ] (color de zona)
 * Línea 2 (Abajo):  [ Recogida ]   [ $/km ]   [ $/h ] (3 chips horizontales con colores independientes de Modo Rendimiento)
 */
class CardBorderOverlay(private val context: Context) {

    private val appContext = context.applicationContext
    private var attachedWindowManager: WindowManager? = null
    private var attachedType: Int = 0
    private val windowManager: WindowManager
        get() = attachedWindowManager
            ?: (UberAccessibilityService.overlayHostContext() ?: appContext)
                .getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var canvasView: BorderCanvasView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isAttached = false

    @Volatile
    private var ocrExclusionRects: List<RectBounds> = emptyList()

    fun getOcrExclusionRects(): List<RectBounds> = ocrExclusionRects

    private fun desiredOverlayType(): Int {
        return if (UberAccessibilityService.overlayHostContext() != null) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    data class MetricChip(
        val text: String,
        val color: Int
    )

    fun showCardBorder(bounds: Rect, evaluation: TripEvaluation, requestStackRefresh: Boolean = false) {
        if (UberAccessibilityService.overlayHostContext() == null && !Settings.canDrawOverlays(context)) return

        mainHandler.post {
            if (requestStackRefresh) {
                refreshOverlayStacking()
            } else {
                ensureViewAttached()
            }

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
        ocrExclusionRects = emptyList()
        mainHandler.post {
            canvasView?.let { view ->
                if (isAttached) {
                    try {
                        (attachedWindowManager ?: windowManager).removeViewImmediate(view)
                    } catch (_: Exception) {}
                    isAttached = false
                }
            }
            canvasView = null
            attachedWindowManager = null
            attachedType = 0
        }
    }

    fun destroy() {
        ocrExclusionRects = emptyList()
        mainHandler.post {
            canvasView?.let { view ->
                if (isAttached) {
                    try {
                        (attachedWindowManager ?: windowManager).removeView(view)
                    } catch (_: Exception) {}
                    isAttached = false
                }
            }
            canvasView = null
            attachedWindowManager = null
            attachedType = 0
        }
    }

    /** Recreates the overlay window when the accessibility host becomes available or goes away. */
    fun onOverlayHostChanged() {
        ocrExclusionRects = emptyList()
        mainHandler.post {
            if (canvasView == null || !isAttached) return@post
            val oldView = canvasView
            try {
                (attachedWindowManager ?: windowManager).removeViewImmediate(oldView)
            } catch (_: Exception) {}
            isAttached = false
            canvasView = null
            attachedWindowManager = null
            attachedType = 0
            ensureViewAttached()
        }
    }

    private fun refreshOverlayStacking() {
        val view = canvasView
        val params = layoutParams
        if (view == null || params == null || !isAttached || attachedType != desiredOverlayType()) {
            ensureViewAttached()
            return
        }
        val wm = attachedWindowManager ?: windowManager
        try {
            if (view.isAttachedToWindow) {
                wm.removeViewImmediate(view)
            }
            wm.addView(view, params)
            isAttached = true
        } catch (e: Exception) {
            AppLogger.w("CARD", "No se pudo refrescar el apilado del marco: ${e.javaClass.simpleName} - ${e.message}")
            try {
                if (!view.isAttachedToWindow) {
                    wm.addView(view, params)
                    isAttached = true
                }
            } catch (e2: Exception) {
                AppLogger.w("CARD", "Reintento de apilado fallido: ${e2.javaClass.simpleName} - ${e2.message}")
            }
        }
    }

    private fun ensureViewAttached() {
        val host = UberAccessibilityService.overlayHostContext()
        if (host == null && !Settings.canDrawOverlays(context)) return
        val layoutParamsType = desiredOverlayType()
        if (canvasView != null && isAttached && attachedType == layoutParamsType) return

        if (canvasView != null && isAttached) {
            val oldView = canvasView
            try {
                (attachedWindowManager ?: windowManager).removeViewImmediate(oldView)
            } catch (_: Exception) {}
            isAttached = false
            canvasView = null
            attachedWindowManager = null
        }

        val view = BorderCanvasView(context) { rects ->
            ocrExclusionRects = rects
        }
        canvasView = view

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
            // Android 12+ blocks touches passing through a full-screen untrusted overlay to other
            // apps when window alpha exceeds 0.8 ("untrusted touch due to occlusion"). Keeping
            // this full-screen pass-through window at <= 0.79 lets Uber's own buttons respond
            // while the border stays visible.
            alpha = MAX_PASS_THROUGH_ALPHA
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        layoutParams = params

        val wm = (host ?: appContext).getSystemService(Context.WINDOW_SERVICE) as WindowManager
        try {
            wm.addView(view, params)
            attachedWindowManager = wm
            attachedType = layoutParamsType
            isAttached = true
        } catch (_: Exception) {
            isAttached = false
        }
    }

    companion object {
        /** Must stay at or below Android 12's maximum obscuring opacity (0.8). */
        const val MAX_PASS_THROUGH_ALPHA = 0.79f
    }

    @Suppress("DEPRECATION")
    private class BorderCanvasView(
        context: Context,
        private val onExclusionRectsChanged: (List<RectBounds>) -> Unit
    ) : View(context) {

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
            onExclusionRectsChanged(emptyList())
            visibility = GONE
            invalidate()
        }

        private fun getSafeInsets(): Insets {
            val density = context.resources.displayMetrics.density
            val defaultStatusBar = (24 * density).toInt()
            val defaultNavBar = (48 * density).toInt()

            val rootInsets = rootWindowInsets
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && rootInsets != null) {
                val systemBars = rootInsets.getInsets(
                    android.view.WindowInsets.Type.systemBars() or
                    android.view.WindowInsets.Type.displayCutout()
                )
                Insets(
                    left = systemBars.left,
                    top = systemBars.top.coerceAtLeast(defaultStatusBar),
                    right = systemBars.right,
                    bottom = systemBars.bottom.coerceAtLeast(defaultNavBar)
                )
            } else if (rootInsets != null) {
                @Suppress("DEPRECATION")
                Insets(
                    left = rootInsets.systemWindowInsetLeft,
                    top = rootInsets.systemWindowInsetTop.coerceAtLeast(defaultStatusBar),
                    right = rootInsets.systemWindowInsetRight,
                    bottom = rootInsets.systemWindowInsetBottom.coerceAtLeast(defaultNavBar)
                )
            } else {
                Insets(0, defaultStatusBar, 0, defaultNavBar)
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val bounds = cardBounds ?: return
            if (bounds.width() <= 0 || bounds.height() <= 0) return

            val canvasWidth = width
            val canvasHeight = height
            if (canvasWidth <= 0 || canvasHeight <= 0) return

            val density = context.resources.displayMetrics.density
            val insets = getSafeInsets()

            val rawBounds = RectBounds(bounds.left, bounds.top, bounds.right, bounds.bottom)
            val effectiveBounds = CardOverlayGeometry.resolveEffectiveCardBounds(
                detectedBounds = rawBounds,
                viewportWidth = canvasWidth,
                viewportHeight = canvasHeight,
                insets = insets,
                density = density
            )

            val layout = CardOverlayGeometry.calculateFullLayout(
                cardBounds = effectiveBounds,
                viewportWidth = canvasWidth,
                viewportHeight = canvasHeight,
                insets = insets,
                density = density,
                strokeWidth = borderPaint.strokeWidth,
                zoneLabel = zoneLabel,
                chips = metricChips.map { it.text to it.color },
                measureZoneTextWidth = { text ->
                    textPaint.textSize = 11.5f * context.resources.displayMetrics.scaledDensity
                    textPaint.measureText(text)
                },
                measureChipTextWidth = { text ->
                    textPaint.textSize = 12f * context.resources.displayMetrics.scaledDensity
                    textPaint.measureText(text)
                }
            )

            onExclusionRectsChanged(
                CardOverlayGeometry.calculateOcrExclusionRects(
                    layout = layout,
                    marginPx = 4f * density
                )
            )

            // 1. Marco redondeado sobre la tarjeta de Uber
            val cornerRadius = 24f * density
            cardRectF.set(
                layout.borderRect.left,
                layout.borderRect.top,
                layout.borderRect.right,
                layout.borderRect.bottom
            )
            canvas.drawRoundRect(cardRectF, cornerRadius, cornerRadius, borderPaint)

            // 2. Línea 1 (Arriba): [ Tipo de Zona ] · [ Nombre del Sector ]
            val pill = layout.zonePill
            if (pill != null) {
                zonePillRectF.set(pill.rect.left, pill.rect.top, pill.rect.right, pill.rect.bottom)
                pillBackgroundPaint.color = zoneColor
                val corner = pill.rect.height / 2f
                canvas.drawRoundRect(zonePillRectF, corner, corner, pillBackgroundPaint)

                textPaint.color = Color.WHITE
                textPaint.textSize = 11.5f * context.resources.displayMetrics.scaledDensity
                val baseline = pill.rect.top + (pill.rect.height / 2f) - ((textPaint.descent() + textPaint.ascent()) / 2f)
                canvas.drawText(pill.displayText, pill.textX, baseline, textPaint)
            }

            // 3. Línea 2 (Abajo, sobre el borde): [ Chip Recogida ]   [ Chip $/km ]   [ Chip $/h ]
            for (chip in layout.chips) {
                chipRectF.set(chip.rect.left, chip.rect.top, chip.rect.right, chip.rect.bottom)
                pillBackgroundPaint.color = chip.color
                val corner = chip.rect.height / 2f
                canvas.drawRoundRect(chipRectF, corner, corner, pillBackgroundPaint)

                textPaint.color = Color.WHITE
                textPaint.textSize = 12f * context.resources.displayMetrics.scaledDensity
                val baseline = chip.rect.top + (chip.rect.height / 2f) - ((textPaint.descent() + textPaint.ascent()) / 2f)
                canvas.drawText(chip.displayText, chip.textX, baseline, textPaint)
            }
        }
    }
}
