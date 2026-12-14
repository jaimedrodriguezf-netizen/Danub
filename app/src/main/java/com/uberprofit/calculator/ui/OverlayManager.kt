package com.uberprofit.calculator.ui

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.uberprofit.calculator.BuildConfig
import com.uberprofit.calculator.R
import com.uberprofit.calculator.data.remote.SupabaseClient
import com.uberprofit.calculator.data.remote.SupabaseConfig
import com.uberprofit.calculator.data.remote.SupabaseFeedbackPayload
import com.uberprofit.calculator.domain.Category
import com.uberprofit.calculator.domain.OperationMode
import com.uberprofit.calculator.domain.SafetyFlag
import com.uberprofit.calculator.domain.TripEvaluation
import com.uberprofit.calculator.domain.ZoneTier
import com.uberprofit.calculator.service.ScreenOcrService
import com.uberprofit.calculator.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.google.gson.Gson
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID

class OverlayManager(context: Context) {

    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val overlayScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private var hudView: View? = null
    private val cardBorderOverlay = CardBorderOverlay(appContext)
    @Volatile
    var isHudAttached = false
        private set
    @Volatile
    var isBotActive: Boolean = com.uberprofit.calculator.service.ScreenOcrService.isServiceRunning
        private set
    private var hudLayoutParams: WindowManager.LayoutParams? = null

    // Views inside HUD (Retained solely for the transparent floating report button & error categories)
    private var hudRootContainer: LinearLayout? = null
    private var btnDanubStatus: TextView? = null
    private var btnVoteNegative: TextView? = null

    // Error Category Chips & Auto-submit
    private var layoutErrorCategories: View? = null
    private var tvErrorPrompt: TextView? = null
    private var btnCategoryFare: TextView? = null
    private var btnCategoryRoute: TextView? = null
    private var btnCategoryFrozen: TextView? = null
    private var btnCategoryCancel: TextView? = null
    private var errorCountdownRunnable: Runnable? = null
    private var countdownSeconds = 5
    // Oferta para la que se abrió el selector: evita reportar contra una oferta distinta.
    private var errorPanelOfferSequence: Long = -1L

    @Volatile
    private var lastEvaluation: TripEvaluation? = null
    @Volatile
    private var activeCardBounds: RectBounds? = null
    @Volatile
    private var offerSequence: Long = 0L

    // Pending intent to open Uber if notification arrives
    private var currentPendingIntent: PendingIntent? = null

    init {
        mainHandler.post {
            ensureHudAttached()
        }
    }

    fun ensureHudAttached() {
        if (!Settings.canDrawOverlays(appContext)) {
            com.uberprofit.calculator.util.AppLogger.w("HUD", "No se puede mostrar la ventana flotante: Permiso de Ventana Flotante NO concedido (Paso 1)")
            return
        }

        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { ensureHudAttached() }
            return
        }

        // Si ya está adjunta a la ventana, aseguramos visibilidad permanente
        if (hudView != null && (isHudAttached || hudView?.isAttachedToWindow == true)) {
            hudView?.visibility = View.VISIBLE
            isHudAttached = true
            return
        }

        // Si había una vista previa en memoria, removerla limpiamente de WindowManager antes de inflar
        hudView?.let { oldView ->
            try {
                if (oldView.isAttachedToWindow) {
                    windowManager.removeViewImmediate(oldView)
                }
            } catch (e: Exception) {
                AppLogger.w("HUD", "No se pudo remover la vista previa del HUD: ${e.javaClass.simpleName} - ${e.message}")
            }
        }

        val inflater = LayoutInflater.from(appContext)
        hudView = inflater.inflate(R.layout.overlay_unified_hud, null)

        hudRootContainer = hudView?.findViewById(R.id.hudRootContainer)
        btnDanubStatus = hudView?.findViewById(R.id.btnDanubStatus)
        btnVoteNegative = hudView?.findViewById(R.id.btnVoteNegative)
        layoutErrorCategories = hudView?.findViewById(R.id.layoutErrorCategories)
        tvErrorPrompt = hudView?.findViewById(R.id.tvErrorPrompt)
        btnCategoryFare = hudView?.findViewById(R.id.btnCategoryFare)
        btnCategoryRoute = hudView?.findViewById(R.id.btnCategoryRoute)
        btnCategoryFrozen = hudView?.findViewById(R.id.btnCategoryFrozen)
        btnCategoryCancel = hudView?.findViewById(R.id.btnCategoryCancel)

        attachDragAndClick(hudView)

        // Control de estado: independiente del reporte, sigue respondiendo durante una oferta.
        attachDragAndClick(btnDanubStatus) {
            Toast.makeText(appContext, STATUS_ACTIVE_TOAST, Toast.LENGTH_SHORT).show()
            com.uberprofit.calculator.service.ScreenOcrService.requestImmediateScan()
        }

        // El reporte usa click nativo: un solo toque siempre responde (antes el gesto de arrastre
        // del HUD consumía el toque y había que presionar varias veces).
        btnVoteNegative?.setOnClickListener { onReportControlTap() }
        btnVoteNegative?.setOnLongClickListener {
            openManualFeedbackDialog()
            true
        }

        btnCategoryFare?.setOnClickListener {
            reportCategory("FARE_MISREAD", "VOTE_NEGATIVE (Tarifa errónea o cálculo distorsionado)")
        }

        btnCategoryRoute?.setOnClickListener {
            reportCategory("ROUTE_MISREAD", "VOTE_NEGATIVE (Distancia o tiempo erróneo)")
        }

        btnCategoryFrozen?.setOnClickListener {
            reportCategory("FROZEN_HUD", "VOTE_NEGATIVE (HUD congelado o pantalla vieja)")
        }

        btnCategoryCancel?.setOnClickListener {
            cancelErrorCountdown()
            Toast.makeText(appContext, "Reporte cancelado", Toast.LENGTH_SHORT).show()
        }

        val density = appContext.resources.displayMetrics.density
        val prefs = appContext.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        val savedX = prefs.getInt(KEY_HUD_POS_X, -1)
        val savedY = prefs.getInt(KEY_HUD_POS_Y, -1)
        val initialPos = OverlayCoordinateCalculator.resolvePosition(savedX, savedY, density)
        val hudWidthPx = (HUD_WINDOW_WIDTH_DP * density).toInt()
        val params = WindowManager.LayoutParams(
            hudWidthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialPos.x
            y = initialPos.y
        }
        hudLayoutParams = params

        try {
            windowManager.addView(hudView, params)
            hudView?.visibility = if (isBotActive) View.VISIBLE else View.GONE
            hudView?.alpha = 1.0f
            isHudAttached = true
            if (isBotActive && !isOfferActive) {
                btnDanubStatus?.text = STATUS_ACTIVE_ICON
                btnDanubStatus?.visibility = View.VISIBLE
                btnVoteNegative?.text = REPORT_ICON
                btnVoteNegative?.visibility = View.VISIBLE
            }
            updateModeBorder()
            com.uberprofit.calculator.util.AppLogger.i("HUD", "Ventana flotante añadida exitosamente a la pantalla (x=${params.x}, y=${params.y}) ✅")
        } catch (e: Exception) {
            isHudAttached = false
            com.uberprofit.calculator.util.AppLogger.e("HUD", "Error al añadir ventana flotante: ${e.javaClass.simpleName} - ${e.message}")
            e.printStackTrace()
        }
    }

    fun updateModeBorder() {
        val prefs = appContext.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        val modeId = prefs.getString(MainActivity.KEY_OPERATION_MODE, OperationMode.DEFAULT.id)
        val mode = OperationMode.fromId(modeId)
        val strokeColor = Color.parseColor(mode.borderStrokeColorHex)

        mainHandler.post {
            val bg = hudRootContainer?.background?.mutate() as? GradientDrawable
            if (bg != null) {
                val strokeWidthPx = (2 * appContext.resources.displayMetrics.density).toInt().coerceAtLeast(2)
                bg.setStroke(strokeWidthPx, strokeColor)
            }
        }
    }

    fun recenterHud() {
        mainHandler.post {
            ensureHudAttached()
            val density = appContext.resources.displayMetrics.density
            val recenterPos = OverlayCoordinateCalculator.calculateRecenterPosition(density)
            hudLayoutParams?.let { params ->
                params.x = recenterPos.x
                params.y = recenterPos.y
                saveHudPosition(params.x, params.y)
                hudView?.visibility = View.VISIBLE
                hudView?.alpha = 1.0f
                try {
                    if (isHudAttached && hudView != null) {
                        windowManager.updateViewLayout(hudView, params)
                        com.uberprofit.calculator.util.AppLogger.i("HUD", "Ventana flotante recentrada en pantalla (x=${params.x}, y=${params.y}) ✅")
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    private fun saveHudPosition(x: Int, y: Int) {
        val prefs = appContext.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putInt(KEY_HUD_POS_X, x)
            .putInt(KEY_HUD_POS_Y, y)
            .apply()
    }

    private fun attachDragAndClick(view: View?, onClick: (() -> Unit)? = null) {
        if (view == null) return
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var isDragging = false
        val touchSlop = android.view.ViewConfiguration.get(appContext).scaledTouchSlop

        view.setOnTouchListener { _, event ->
            val params = hudLayoutParams ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - initialTouchX
                    val dy = event.rawY - initialTouchY
                    if (isDragging || Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop) {
                        isDragging = true
                        val metrics = appContext.resources.displayMetrics
                        val viewW = hudView?.width?.takeIf { it > 0 }
                            ?: (HUD_WINDOW_WIDTH_DP * metrics.density).toInt()
                        val viewH = hudView?.height?.takeIf { it > 0 }
                            ?: (HUD_REPORT_BUTTON_SIZE_DP * metrics.density).toInt()
                        val minTop = (28 * metrics.density).toInt()
                        val minBottom = (48 * metrics.density).toInt()

                        val clamped = OverlayCoordinateCalculator.clampPosition(
                            x = initialX + dx.toInt(),
                            y = initialY + dy.toInt(),
                            hudWidth = viewW,
                            hudHeight = viewH,
                            screenWidth = metrics.widthPixels,
                            screenHeight = metrics.heightPixels,
                            minTop = minTop,
                            minBottomMargin = minBottom
                        )

                        params.x = clamped.x
                        params.y = clamped.y
                        try {
                            windowManager.updateViewLayout(hudView, params)
                        } catch (e: Exception) {
                            AppLogger.w("HUD", "No se pudo mover el HUD: ${e.javaClass.simpleName} - ${e.message}")
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (isDragging) {
                        saveHudPosition(params.x, params.y)
                    } else if (onClick != null) {
                        onClick.invoke()
                    } else {
                        // performClick notifica a los servicios de accesibilidad y dispara el
                        // OnClickListener registrado. Nunca ambos caminos, para no duplicar el toque.
                        view.performClick()
                    }
                    true
                }
                else -> false
            }
        }
    }

    fun getHudBounds(): Rect? {
        val view = hudView ?: return null
        if (!isHudAttached || view.visibility != View.VISIBLE) return null
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        val left = location[0]
        val top = location[1]
        val density = appContext.resources.displayMetrics.density
        val width = view.width.takeIf { it > 0 } ?: (HUD_WINDOW_WIDTH_DP * density).toInt()
        val height = view.height.takeIf { it > 0 } ?: (HUD_REPORT_BUTTON_SIZE_DP * density).toInt()
        return Rect(left, top, left + width, top + height)
    }

    private var lastStatusText: String? = null
    private var lastMessageText: String? = null
    private var lastPillColor: Int? = null
    private var lastCompactStatus: String? = null
    private var hideHudRunnable: Runnable? = null

    // Stable memory of driver state so dismissing an offer/alert never resets to ⏸️
    private var lastKnownDriverStatus: String = "🟢 EN LÍNEA"
    private var lastKnownDriverColor: Int = COLOR_GREEN_LIGHT

    @Volatile
    var isOfferActive: Boolean = false
        private set

    @Volatile
    var isAlertActive: Boolean = false
        private set

    @Volatile
    var isUberForeground: Boolean = false
        private set

    @Volatile
    var isKeyboardVisible: Boolean = false
        private set

    fun setKeyboardVisible(visible: Boolean) {
        isKeyboardVisible = visible
    }

    fun setUberForeground(inForeground: Boolean) {
        if (isUberForeground == inForeground) return
        isUberForeground = inForeground
        mainHandler.post {
            hideHudRunnable?.let {
                mainHandler.removeCallbacks(it)
                hideHudRunnable = null
            }
            ensureHudAttached()
            hudView?.visibility = View.VISIBLE
        }
    }

    private var alertDismissRunnable: Runnable? = null
    private var offerDismissRunnable: Runnable? = null

    fun updateStatus(
        status: String,
        pillColor: Int = COLOR_GREEN_LIGHT,
        source: String = "DANUB",
        message: String = "Buscando viajes..."
    ) {
        com.uberprofit.calculator.util.AppLogger.d("HUD", "[$source] updateStatus: $status ($message)")
        if (!status.contains("AVISO", ignoreCase = true) && !status.contains("DETECTADO", ignoreCase = true)) {
            lastKnownDriverStatus = status
            lastKnownDriverColor = pillColor
        }

        // Do not overwrite an active offer card or an incoming notification alert,
        // UNLESS the incoming status is an explicit idle driver state (e.g. searching on map, offline, paused)
        if (isOfferActive || isAlertActive) {
            val isIdleTransition = status.contains("EN LÍNEA", ignoreCase = true) ||
                                   status.contains("DESCONECTADO", ignoreCase = true) ||
                                   status.contains("PAUSA", ignoreCase = true) ||
                                   status.contains("CONECTANDO", ignoreCase = true) ||
                                   status.contains("UBER ABIERTO", ignoreCase = true) ||
                                   status.contains("COMPLETADO", ignoreCase = true)
            if (isIdleTransition) {
                com.uberprofit.calculator.util.AppLogger.i("HUD", "Transición a estado inactivo '$status' -> Forzando limpieza de oferta previa")
                clearOfferEvaluation()
            } else {
                return
            }
        }

        val compactStatus = when {
            status.contains("DESCONECTADO", ignoreCase = true) -> "🔴"
            status.contains("CONECTANDO", ignoreCase = true) -> "🟡"
            status.contains("EN LÍNEA", ignoreCase = true) || status.contains("UBER", ignoreCase = true) -> "🟢"
            status.contains("VIAJE", ignoreCase = true) -> "🚗"
            status.contains("PAUSA", ignoreCase = true) || status.contains("ESPERA", ignoreCase = true) || status.contains("SEGUNDO PLANO", ignoreCase = true) -> "⏸️"
            status.contains("ALERTA", ignoreCase = true) || status.contains("AVISO", ignoreCase = true) -> "🔔"
            else -> status.take(3)
        }

        if (lastCompactStatus == compactStatus && lastPillColor == pillColor && hudView?.visibility == View.VISIBLE) {
            lastStatusText = status
            lastMessageText = message
            return
        }
        lastStatusText = status
        lastMessageText = message
        lastPillColor = pillColor
        lastCompactStatus = compactStatus

        mainHandler.post {
            hideHudRunnable?.let {
                mainHandler.removeCallbacks(it)
                hideHudRunnable = null
            }
            if (isBotActive && !isOfferActive) {
                showFloatingBubble()
            } else if (!isBotActive) {
                hudView?.visibility = View.GONE
            }
        }
    }

    fun showOfferEvaluation(evaluation: TripEvaluation, source: String = "PANTALLA", autoDismissMs: Long? = null) {
        com.uberprofit.calculator.util.AppLogger.d("HUD", "[$source] showOfferEvaluation: $${evaluation.offer.pay}")

        val metrics = appContext.resources.displayMetrics
        val density = metrics.density
        val rawBounds = ScreenOcrService.getActiveCardBounds()?.let {
            RectBounds(it.left, it.top, it.right, it.bottom)
        }
        val safeInsets = Insets(
            top = (24 * density).toInt(),
            bottom = (48 * density).toInt()
        )
        val resolvedBounds = CardOverlayGeometry.resolveEffectiveCardBounds(
            detectedBounds = rawBounds,
            viewportWidth = metrics.widthPixels,
            viewportHeight = metrics.heightPixels,
            insets = safeInsets,
            density = density
        )

        val decision = OfferOverlayRefreshPolicy.evaluate(
            isOfferActive = isOfferActive,
            currentEvaluation = lastEvaluation,
            currentBounds = activeCardBounds,
            incomingEvaluation = evaluation,
            incomingBounds = resolvedBounds,
            isClearedOrStale = false
        )

        if (decision.action == RefreshAction.IGNORE_NO_CHANGE || decision.action == RefreshAction.IGNORE_STALE_OR_CLEARED) {
            return
        }

        if (decision.resetAutoDismissTimer) {
            offerSequence++
            hideHudRunnable?.let {
                mainHandler.removeCallbacks(it)
                hideHudRunnable = null
            }
            alertDismissRunnable?.let { mainHandler.removeCallbacks(it) }
            offerDismissRunnable?.let { mainHandler.removeCallbacks(it) }

            // Start auto-dismiss timer (default to OFFER_AUTO_DISMISS_DELAY_MS = 10s so no offer freezes forever)
            val dismissDelay = if (autoDismissMs != null && autoDismissMs > 0L) autoDismissMs else OFFER_AUTO_DISMISS_DELAY_MS
            val currentSeq = offerSequence
            val offerDismiss = Runnable {
                if (isOfferActive && offerSequence == currentSeq) {
                    com.uberprofit.calculator.util.AppLogger.i("HUD", "⏰ Auto-descarte de seguridad de oferta (${dismissDelay}ms)")
                    clearOfferEvaluation()
                }
            }
            offerDismissRunnable = offerDismiss
            mainHandler.postDelayed(offerDismiss, dismissDelay)
        }

        if (decision.requestWatchdog) {
            // Ensure accessibility card watchdog is running to catch dismissal in <500ms
            com.uberprofit.calculator.service.UberAccessibilityService.requestCardWatchdog()
        }

        lastEvaluation = evaluation
        activeCardBounds = resolvedBounds
        isOfferActive = true
        isAlertActive = false
        lastStatusText = null
        lastCompactStatus = null

        val postSeq = offerSequence
        mainHandler.post {
            if (!isOfferActive || (decision.resetAutoDismissTimer && offerSequence != postSeq)) {
                return@post
            }
            ensureHudAttached()

            // 1. Dibuja el marco y las dos líneas sobre la tarjeta nativa
            val effectiveRect = Rect(resolvedBounds.left, resolvedBounds.top, resolvedBounds.right, resolvedBounds.bottom)
            cardBorderOverlay.showCardBorder(
                bounds = effectiveRect,
                evaluation = evaluation,
                requestStackRefresh = decision.refreshStacking
            )

            // 2. Posiciona los dos controles (estado + reporte) sobre la tarjeta de oferta,
            //    sin salirse de la pantalla ni tapar el panel de categorías.
            hudLayoutParams?.let { params ->
                val screenMetrics = appContext.resources.displayMetrics
                val hudWidthPx = (HUD_WINDOW_WIDTH_DP * density).toInt()
                val hudCollapsedHeightPx = (HUD_REPORT_BUTTON_SIZE_DP * density).toInt()
                val placement = OverlayCoordinateCalculator.clampPosition(
                    x = resolvedBounds.left,
                    y = resolvedBounds.top - hudCollapsedHeightPx - (8 * density).toInt(),
                    hudWidth = hudWidthPx,
                    hudHeight = hudCollapsedHeightPx,
                    screenWidth = screenMetrics.widthPixels,
                    screenHeight = screenMetrics.heightPixels,
                    minTop = (24 * density).toInt(),
                    minBottomMargin = (48 * density).toInt()
                )
                params.width = hudWidthPx
                params.height = WindowManager.LayoutParams.WRAP_CONTENT
                params.x = placement.x
                params.y = placement.y
                try {
                    windowManager.updateViewLayout(hudView, params)
                } catch (e: Exception) {
                    AppLogger.w("HUD", "No se pudo reposicionar el HUD sobre la oferta: ${e.javaClass.simpleName} - ${e.message}")
                }
            }

            if (decision.resetAutoDismissTimer) {
                // Oferta nueva: el selector de la oferta anterior ya no aplica.
                cancelErrorCountdown()
            }
            btnDanubStatus?.text = STATUS_ACTIVE_ICON
            btnDanubStatus?.visibility = View.VISIBLE
            btnVoteNegative?.visibility = View.VISIBLE
            if (btnVoteNegative?.isEnabled != false) {
                btnVoteNegative?.text = REPORT_ICON
            }
            hudView?.visibility = View.VISIBLE
        }
    }

    fun showIncomingNotificationAlert(notificationText: String, pendingIntent: PendingIntent?) {
        com.uberprofit.calculator.util.AppLogger.d("HUD", "Alerta de notificación entrante: $notificationText")
        if (isOfferActive) return
        currentPendingIntent = pendingIntent
        mainHandler.post {
            Toast.makeText(appContext, "🔔 Uber: $notificationText", Toast.LENGTH_SHORT).show()
        }
    }

    fun clearOfferEvaluation() {
        offerSequence++
        isOfferActive = false
        isAlertActive = false
        activeCardBounds = null
        currentPendingIntent = null
        // Retain lastEvaluation so sendQuickFeedback still attaches the trip evaluation if tapped
        cancelErrorCountdown()
        cardBorderOverlay.hideCardBorder()
        offerDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        offerDismissRunnable = null
        mainHandler.post {
            if (isBotActive) {
                showFloatingBubble()
            } else {
                hudView?.visibility = View.GONE
                btnDanubStatus?.visibility = View.GONE
                btnVoteNegative?.visibility = View.GONE
            }
        }
    }

    fun setBotActive(active: Boolean) {
        isBotActive = active
        mainHandler.post {
            if (active) {
                ensureHudAttached()
                if (!isOfferActive) {
                    showFloatingBubble()
                }
            } else {
                offerSequence++
                isOfferActive = false
                activeCardBounds = null
                cardBorderOverlay.hideCardBorder()
                // Un reporte pendiente no debe enviarse después de desactivar el bot.
                cancelErrorCountdown()
                hudView?.visibility = View.GONE
                btnDanubStatus?.visibility = View.GONE
                btnVoteNegative?.visibility = View.GONE
            }
        }
    }

    fun showFloatingBubble() {
        if (!isBotActive) return
        mainHandler.post {
            ensureHudAttached()
            val density = appContext.resources.displayMetrics.density
            val prefs = appContext.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
            val savedX = prefs.getInt(KEY_HUD_POS_X, -1)
            val savedY = prefs.getInt(KEY_HUD_POS_Y, -1)
            val pos = OverlayCoordinateCalculator.resolvePosition(savedX, savedY, density)

            hudLayoutParams?.let { params ->
                params.width = (HUD_WINDOW_WIDTH_DP * density).toInt()
                params.height = WindowManager.LayoutParams.WRAP_CONTENT
                params.x = pos.x
                params.y = pos.y
                try {
                    if (isHudAttached && hudView != null) {
                        windowManager.updateViewLayout(hudView, params)
                    }
                } catch (e: Exception) {
                    AppLogger.w("HUD", "No se pudo actualizar la burbuja flotante: ${e.javaClass.simpleName} - ${e.message}")
                }
            }

            btnDanubStatus?.text = STATUS_ACTIVE_ICON
            btnDanubStatus?.visibility = View.VISIBLE
            btnVoteNegative?.text = REPORT_ICON
            btnVoteNegative?.visibility = View.VISIBLE
            cancelErrorCountdown()
            hudView?.visibility = View.VISIBLE
        }
    }

    private fun onReportControlTap() {
        if (isOfferActive) {
            promptErrorCategory()
        } else {
            // Sin oferta activa no hay evaluación que disputar: se abre el reporte manual.
            openManualFeedbackDialog()
        }
    }

    private fun openManualFeedbackDialog() {
        try {
            val intent = Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("OPEN_FEEDBACK_DIALOG", true)
            }
            appContext.startActivity(intent)
        } catch (_: Exception) {
            // Ignore
        }
    }

    private fun reportCategory(errorCategory: String, driverNotes: String) {
        if (!isOfferActive || offerSequence != errorPanelOfferSequence) {
            // La oferta original ya no está vigente: no se reporta contra otra oferta.
            cancelErrorCountdown()
            Toast.makeText(appContext, "⚠️ La oferta cambió · reporte cancelado", Toast.LENGTH_SHORT).show()
            return
        }
        cancelErrorCountdown()
        sendQuickFeedback(isPositive = false, errorCategory = errorCategory, driverNotes = driverNotes)
    }

    private fun promptErrorCategory() {
        if (layoutErrorCategories?.visibility == View.VISIBLE) {
            // Un toque repetido no debe enviar el reporte: se mantiene la elección explícita.
            return
        }

        errorPanelOfferSequence = offerSequence
        layoutErrorCategories?.visibility = View.VISIBLE
        startErrorCountdown()
    }

    private fun startErrorCountdown() {
        cancelCountdownTimer()
        countdownSeconds = 5
        tvErrorPrompt?.text = "🚨 ¿Qué falló? (Auto en 5s)"

        val runnable = object : Runnable {
            override fun run() {
                countdownSeconds--
                if (countdownSeconds > 0) {
                    tvErrorPrompt?.text = "🚨 ¿Qué falló? (Auto en ${countdownSeconds}s)"
                    mainHandler.postDelayed(this, 1000L)
                } else {
                    if (!isOfferActive || offerSequence != errorPanelOfferSequence) {
                        // La oferta original ya no está vigente: no se auto-envía contra otra oferta.
                        cancelErrorCountdown()
                        return
                    }
                    cancelErrorCountdown()
                    sendQuickFeedback(
                        isPositive = false,
                        errorCategory = "GENERAL_BUG",
                        driverNotes = "VOTE_NEGATIVE (Auto-enviado sin especificar motivo)"
                    )
                }
            }
        }
        errorCountdownRunnable = runnable
        mainHandler.postDelayed(runnable, 1000L)
    }

    private fun cancelCountdownTimer() {
        errorCountdownRunnable?.let { mainHandler.removeCallbacks(it) }
        errorCountdownRunnable = null
    }

    private fun cancelErrorCountdown() {
        cancelCountdownTimer()
        errorPanelOfferSequence = -1L
        layoutErrorCategories?.visibility = View.GONE
    }

    private fun sendQuickFeedback(
        isPositive: Boolean,
        errorCategory: String? = null,
        driverNotes: String? = null
    ) {
        val eval = lastEvaluation
        val ocrText = ScreenOcrService.latestOcrText.ifEmpty { eval?.offer?.rawText ?: "Sin texto OCR" }
        val jpegBytes = ScreenOcrService.latestScreenshotJpeg

        val currentScreenState = when {
            isOfferActive && eval != null -> "OFFER_ACTIVE"
            lastKnownDriverStatus.contains("VIAJE", ignoreCase = true) -> "IN_TRIP"
            lastKnownDriverStatus.contains("ESPERA", ignoreCase = true) || lastKnownDriverStatus.contains("LÍNEA", ignoreCase = true) -> "WAITING"
            lastKnownDriverStatus.contains("DESCONECTADO", ignoreCase = true) -> "OFFLINE"
            else -> lastStatusText ?: "IDLE"
        }

        val resolvedCategory = if (isPositive) "NONE" else (errorCategory ?: "UNSPECIFIED")
        val resolvedNotes = if (isPositive) {
            "VOTE_POSITIVE (Conforme con cálculo)"
        } else {
            driverNotes ?: "VOTE_NEGATIVE (Disputa/Error de lectura en pantalla)"
        }

        // Immediate visual response directly inside the HUD
        btnVoteNegative?.isEnabled = false
        btnVoteNegative?.text = "✓"

        Toast.makeText(appContext, if (isPositive) "👍 Calificación registrada" else "🚨 Reporte registrado al instante", Toast.LENGTH_SHORT).show()

        mainHandler.postDelayed({
            btnVoteNegative?.isEnabled = true
            btnVoteNegative?.text = REPORT_ICON
        }, 2000L)

        overlayScope.launch {
            try {
                val prefs = appContext.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
                val supabaseUrl = prefs.getString(MainActivity.KEY_SUPABASE_URL, null).takeUnless { it.isNullOrBlank() } ?: MainActivity.DEFAULT_SUPABASE_URL
                val supabaseKey = prefs.getString(MainActivity.KEY_SUPABASE_KEY, null).takeUnless { it.isNullOrBlank() } ?: MainActivity.DEFAULT_SUPABASE_KEY
                val client = SupabaseClient(SupabaseConfig(supabaseUrl, supabaseKey))

                var screenshotUrl: String? = null
                if (jpegBytes != null && jpegBytes.isNotEmpty()) {
                    val fileName = "report_${if (isPositive) "pos" else "neg"}_${UUID.randomUUID()}.jpg"
                    val uploadResult = client.uploadScreenshot(fileName, jpegBytes)
                    screenshotUrl = uploadResult.getOrNull()
                }

                val payload = SupabaseFeedbackPayload(
                    appVersion = "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                    driverNotes = resolvedNotes,
                    ocrRawText = ocrText,
                    calculatedPay = eval?.offer?.pay,
                    calculatedDistanceKm = eval?.offer?.totalDistanceKm,
                    calculatedDurationMin = eval?.offer?.totalDurationMinutes,
                    verdict = eval?.category?.name,
                    screenshotUrl = screenshotUrl,
                    deviceInfo = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} (Android ${android.os.Build.VERSION.RELEASE})",
                    screenState = currentScreenState,
                    errorCategory = resolvedCategory
                )
                val result = client.sendFeedback(payload)
                mainHandler.post {
                    if (result.isSuccess) {
                        AppLogger.i("HUD", "Feedback ($resolvedNotes, state=$currentScreenState, cat=$resolvedCategory) guardado en Supabase con captura: $screenshotUrl")
                    } else {
                        val err = result.exceptionOrNull()?.message ?: "Error desconocido"
                        AppLogger.e("HUD", "Fallo envío a Supabase ($err), guardando en cola offline...")
                        queuePendingFeedback(payload, jpegBytes)
                        Toast.makeText(appContext, "💾 Sin conexión. Guardado para reintento.", Toast.LENGTH_SHORT).show()
                    }
                }

                // Flush pending offline items in background after immediate current report
                flushPendingFeedbacks(client)
            } catch (e: Exception) {
                mainHandler.post {
                    AppLogger.e("HUD", "Excepción enviando feedback: ${e.message}, guardando en cola offline...")
                    val fallbackPayload = SupabaseFeedbackPayload(
                        appVersion = "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                        driverNotes = resolvedNotes,
                        ocrRawText = ocrText,
                        calculatedPay = eval?.offer?.pay,
                        calculatedDistanceKm = eval?.offer?.totalDistanceKm,
                        calculatedDurationMin = eval?.offer?.totalDurationMinutes,
                        verdict = eval?.category?.name,
                        screenshotUrl = null,
                        deviceInfo = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} (Android ${android.os.Build.VERSION.RELEASE})",
                        screenState = currentScreenState,
                        errorCategory = resolvedCategory
                    )
                    queuePendingFeedback(fallbackPayload, jpegBytes)
                    Toast.makeText(appContext, "💾 Sin conexión. Guardado para reintento.", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun queuePendingFeedback(payload: SupabaseFeedbackPayload, jpegBytes: ByteArray?) {
        try {
            val queueDir = File(appContext.filesDir, "pending_feedbacks")
            if (!queueDir.exists()) queueDir.mkdirs()
            val ts = System.currentTimeMillis()
            var localScreenshotName: String? = null
            if (jpegBytes != null && jpegBytes.isNotEmpty()) {
                localScreenshotName = "snap_$ts.jpg"
                File(queueDir, localScreenshotName).writeBytes(jpegBytes)
            }
            val payloadFile = File(queueDir, "feedback_$ts.json")
            val pendingObj = JSONObject().apply {
                put("payload", JSONObject(Gson().toJson(payload)))
                if (localScreenshotName != null) {
                    put("local_screenshot", localScreenshotName)
                }
            }
            payloadFile.writeText(pendingObj.toString())
            AppLogger.i("HUD", "Feedback encolado localmente: ${payloadFile.name}")
        } catch (e: Exception) {
            AppLogger.e("HUD", "Error encolando feedback offline: ${e.message}")
        }
    }

    private suspend fun flushPendingFeedbacks(client: SupabaseClient) = withContext(Dispatchers.IO) {
        try {
            val queueDir = File(appContext.filesDir, "pending_feedbacks")
            if (!queueDir.exists()) return@withContext
            val files = queueDir.listFiles { _, name -> name.startsWith("feedback_") && name.endsWith(".json") } ?: return@withContext
            if (files.isEmpty()) return@withContext

            for (f in files) {
                try {
                    val content = f.readText()
                    val json = JSONObject(content)
                    val payloadJson = json.getJSONObject("payload")
                    var payload = Gson().fromJson(payloadJson.toString(), SupabaseFeedbackPayload::class.java)

                    val localScreenshot = if (json.has("local_screenshot")) json.getString("local_screenshot") else null
                    if (localScreenshot != null && payload.screenshotUrl.isNullOrEmpty()) {
                        val imgFile = File(queueDir, localScreenshot)
                        if (imgFile.exists()) {
                            val bytes = imgFile.readBytes()
                            val uploadRes = client.uploadScreenshot(localScreenshot, bytes)
                            if (uploadRes.isSuccess) {
                                payload = payload.copy(screenshotUrl = uploadRes.getOrNull())
                                imgFile.delete()
                            }
                        }
                    }

                    val res = client.sendFeedback(payload)
                    if (res.isSuccess) {
                        f.delete()
                        AppLogger.i("HUD", "Feedback offline sincronizado exitosamente: ${f.name}")
                    } else {
                        break
                    }
                } catch (e: Exception) {
                    AppLogger.e("HUD", "Error procesando item offline ${f.name}: ${e.message}")
                }
            }
        } catch (e: Exception) {
            // Ignore
        }
    }

    // Compatibility methods for existing callers
    fun showOverlay(evaluation: TripEvaluation) {
        showOfferEvaluation(evaluation, "PANTALLA")
    }

    fun detachHud() {
        hideHudRunnable?.let {
            mainHandler.removeCallbacks(it)
            hideHudRunnable = null
        }
        mainHandler.post {
            try {
                hudView?.let { view ->
                    if (view.isAttachedToWindow) {
                        windowManager.removeViewImmediate(view)
                    }
                }
            } catch (e: Exception) {
                AppLogger.w("HUD", "No se pudo quitar el HUD de la pantalla: ${e.javaClass.simpleName} - ${e.message}")
            }
            isHudAttached = false
            hudView = null
        }
    }

    fun hideOverlay() {
        clearOfferEvaluation()
    }

    fun showDebugBanner(source: String, text: String, status: String, isOffer: Boolean) {
        mainHandler.post {
            ensureHudAttached()
            hudView?.visibility = View.VISIBLE
            val color = if (isOffer) COLOR_EMERALD else COLOR_PRIMARY_BLUE
            updateStatus(if (isOffer) "🚗 OFERTA DETECTADA" else status, color, source, text)
        }
    }

    fun destroy() {
        overlayScope.cancel()
        cardBorderOverlay.destroy()
        mainHandler.removeCallbacksAndMessages(null)
        if (isHudAttached) {
            try {
                windowManager.removeView(hudView)
            } catch (e: Exception) {
                AppLogger.w("HUD", "No se pudo remover el HUD al destruir: ${e.javaClass.simpleName} - ${e.message}")
            }
            isHudAttached = false
        }
        hudView = null
    }

    companion object {
        const val COLOR_SLATE_BORDER = 0xFF334155.toInt()
        const val COLOR_TEXT_MUTED = 0xFF94A3B8.toInt()
        const val COLOR_EMERALD = 0xFF059669.toInt()
        const val COLOR_AMBER = 0xFFD97706.toInt()
        const val COLOR_RED = 0xFFDC2626.toInt()
        const val COLOR_GREEN_LIGHT = 0xFF10B981.toInt()
        const val COLOR_PROFIT_GREEN = 0xFF34D399.toInt()
        const val COLOR_LOSS_RED = 0xFFF87171.toInt()
        const val COLOR_PRIMARY_BLUE = 0xFF2563EB.toInt()
        const val COLOR_GRAY_SLATE = 0xFF475569.toInt()
        const val COLOR_GREEN_DARK = 0xFF166534.toInt()
        const val COLOR_DARK_RED = 0xFF991B1B.toInt()

        const val KEY_HUD_POS_X = "hud_pos_x"
        const val KEY_HUD_POS_Y = "hud_pos_y"

        // Ancho de la ventana del HUD: aloja los dos controles (estado 38dp + 6dp + reporte 48dp = 92dp)
        // más 2dp de holgura para el redondeo de densidad, así nunca se recorta el botón de reporte.
        const val HUD_WINDOW_WIDTH_DP = 94
        const val HUD_REPORT_BUTTON_SIZE_DP = 48

        private const val STATUS_ACTIVE_ICON = "🟢"
        private const val REPORT_ICON = "👎"
        private const val STATUS_ACTIVE_TOAST = "🟢 Danub activo · Monitoreando viajes"
        private const val OFFER_AUTO_DISMISS_DELAY_MS = 10_000L

        @Volatile
        private var instance: OverlayManager? = null

        fun getInstance(context: Context): OverlayManager {
            return instance ?: synchronized(this) {
                instance ?: OverlayManager(context).also { instance = it }
            }
        }
    }
}
