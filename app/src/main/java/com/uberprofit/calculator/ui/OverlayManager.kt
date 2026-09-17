package com.uberprofit.calculator.ui

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import com.uberprofit.calculator.BuildConfig
import com.uberprofit.calculator.R
import com.uberprofit.calculator.data.remote.SupabaseClient
import com.uberprofit.calculator.data.remote.SupabaseConfig
import com.uberprofit.calculator.data.remote.SupabaseFeedbackPayload
import com.uberprofit.calculator.domain.Category
import com.uberprofit.calculator.domain.CompletedTripRecord
import com.uberprofit.calculator.domain.SafetyFlag
import com.uberprofit.calculator.domain.TripEvaluation
import com.uberprofit.calculator.service.ScreenOcrService
import com.uberprofit.calculator.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.google.gson.Gson
import org.json.JSONObject
import java.io.File
import java.util.Locale

class OverlayManager(context: Context) {

    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var hudView: View? = null
    @Volatile
    var isHudAttached = false
        private set
    private var isCollapsed = false
    private var hudLayoutParams: WindowManager.LayoutParams? = null

    // Views inside HUD
    private var tvStatusBadge: TextView? = null
    private var tvSourceBadge: TextView? = null
    private var btnQuickFeedback: TextView? = null
    private var btnToggleCollapse: TextView? = null
    private var layoutOfferSection: View? = null
    private var tvVerdictBadge: TextView? = null
    private var tvSafetyBadge: TextView? = null
    private var tvNetProfit: TextView? = null
    private var tvRateDetails: TextView? = null
    private var tvContextBadge: TextView? = null
    private var tvLiveStatusMessage: TextView? = null
    private var btnOpenUberAction: Button? = null
    private var btnVoteNegative: TextView? = null
    private var layoutOfferDetailsExpanded: View? = null
    private var tvSafetyFullDetails: TextView? = null
    private var tvOfferSummary: TextView? = null

    // Error Category Chips & Auto-submit
    private var layoutErrorCategories: View? = null
    private var tvErrorPrompt: TextView? = null
    private var btnCategoryFare: TextView? = null
    private var btnCategoryRoute: TextView? = null
    private var btnCategoryFrozen: TextView? = null
    private var btnCategoryCancel: TextView? = null
    private var errorCountdownRunnable: Runnable? = null
    private var countdownSeconds = 5

    // Trip Completed Feedback
    private var layoutTripCompleted: View? = null
    private var tvCompletedTitle: TextView? = null
    private var tvCompletedDetails: TextView? = null
    private var btnTripCompletedOk: TextView? = null
    private var btnTripCompletedProblem: TextView? = null
    private var tripCompletedDismissRunnable: Runnable? = null
    private var pendingCompletedTripConfirmation: ((verdict: String, notes: String?) -> Unit)? = null

    @Volatile
    private var lastEvaluation: TripEvaluation? = null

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

        // Si ya está adjunta a la ventana, aseguramos visibilidad solo si corresponde
        if (hudView != null && (isHudAttached || hudView?.isAttachedToWindow == true)) {
            if (!isKeyboardVisible && (isUberForeground || isOfferActive || isAlertActive)) {
                hudView?.visibility = View.VISIBLE
            }
            isHudAttached = true
            return
        }

        // Si había una vista previa en memoria, removerla limpiamente de WindowManager antes de inflar
        hudView?.let { oldView ->
            try {
                if (oldView.isAttachedToWindow) {
                    windowManager.removeViewImmediate(oldView)
                }
            } catch (_: Exception) {}
        }

        val inflater = LayoutInflater.from(appContext)
        hudView = inflater.inflate(R.layout.overlay_unified_hud, null)

        tvStatusBadge = hudView?.findViewById(R.id.tvStatusBadge)
        tvSourceBadge = hudView?.findViewById(R.id.tvSourceBadge)
        btnToggleCollapse = hudView?.findViewById(R.id.btnToggleCollapse)
        layoutOfferSection = hudView?.findViewById(R.id.layoutOfferSection)
        tvVerdictBadge = hudView?.findViewById(R.id.tvVerdictBadge)
        tvSafetyBadge = hudView?.findViewById(R.id.tvSafetyBadge)
        tvNetProfit = hudView?.findViewById(R.id.tvNetProfit)
        tvRateDetails = hudView?.findViewById(R.id.tvRateDetails)
        tvContextBadge = hudView?.findViewById(R.id.tvContextBadge)
        tvLiveStatusMessage = hudView?.findViewById(R.id.tvLiveStatusMessage)
        btnOpenUberAction = hudView?.findViewById(R.id.btnOpenUberAction)
        btnQuickFeedback = hudView?.findViewById(R.id.btnQuickFeedback)
        btnVoteNegative = hudView?.findViewById(R.id.btnVoteNegative)
        layoutOfferDetailsExpanded = hudView?.findViewById(R.id.layoutOfferDetailsExpanded)
        tvSafetyFullDetails = hudView?.findViewById(R.id.tvSafetyFullDetails)
        tvOfferSummary = hudView?.findViewById(R.id.tvOfferSummary)

        val toggleDetailsAction = {
            layoutOfferDetailsExpanded?.let { panel ->
                val willShow = panel.visibility != View.VISIBLE
                panel.visibility = if (willShow) View.VISIBLE else View.GONE
            }
            Unit
        }

        attachDragAndClick(hudView)
        attachDragAndClick(tvStatusBadge) { toggleCollapse() }
        attachDragAndClick(btnToggleCollapse) { toggleCollapse() }
        attachDragAndClick(tvVerdictBadge, toggleDetailsAction)
        attachDragAndClick(tvSafetyBadge, toggleDetailsAction)
        attachDragAndClick(btnVoteNegative) {
            sendQuickFeedback(
                isPositive = false,
                errorCategory = "GENERAL_BUG",
                driverNotes = "VOTE_NEGATIVE (Reporte instantáneo 1-tap)"
            )
        }
        attachDragAndClick(btnQuickFeedback) {
            sendQuickFeedback(
                isPositive = false,
                errorCategory = "GENERAL_BUG",
                driverNotes = "VOTE_NEGATIVE (Reporte instantáneo 1-tap)"
            )
        }

        val openFeedbackDialog = View.OnLongClickListener {
            try {
                val intent = Intent(appContext, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra("OPEN_FEEDBACK_DIALOG", true)
                }
                appContext.startActivity(intent)
            } catch (e: Exception) {
                // Ignore
            }
            true
        }
        btnVoteNegative?.setOnLongClickListener(openFeedbackDialog)
        btnQuickFeedback?.setOnLongClickListener(openFeedbackDialog)

        // Permanent Vertical Dock: Initial idle neutral gray appearance
        tvVerdictBadge?.text = "--\n/h"
        tvVerdictBadge?.background?.mutate()?.setTint(Color.parseColor("#334155"))
        tvVerdictBadge?.setTextColor(Color.parseColor("#94A3B8"))
        tvSafetyBadge?.text = "🛡️\nOK"
        tvSafetyBadge?.background?.mutate()?.setTint(Color.parseColor("#334155"))
        tvSafetyBadge?.setTextColor(Color.parseColor("#94A3B8"))
        tvSafetyBadge?.visibility = View.VISIBLE
        layoutOfferSection?.visibility = View.VISIBLE
        btnQuickFeedback?.visibility = View.GONE

        attachDragAndClick(btnCategoryFare) {
            cancelErrorCountdown()
            sendQuickFeedback(
                isPositive = false,
                errorCategory = "FARE_MISREAD",
                driverNotes = "VOTE_NEGATIVE (Tarifa errónea o cálculo distorsionado)"
            )
        }

        attachDragAndClick(btnCategoryRoute) {
            cancelErrorCountdown()
            sendQuickFeedback(
                isPositive = false,
                errorCategory = "ROUTE_MISREAD",
                driverNotes = "VOTE_NEGATIVE (Distancia o tiempo erróneo)"
            )
        }

        attachDragAndClick(btnCategoryFrozen) {
            cancelErrorCountdown()
            sendQuickFeedback(
                isPositive = false,
                errorCategory = "FROZEN_HUD",
                driverNotes = "VOTE_NEGATIVE (HUD congelado o pantalla vieja)"
            )
        }

        attachDragAndClick(btnCategoryCancel) {
            cancelErrorCountdown()
            Toast.makeText(appContext, "Reporte cancelado", Toast.LENGTH_SHORT).show()
        }

        attachDragAndClick(btnOpenUberAction) {
            try {
                currentPendingIntent?.send()
            } catch (e: Exception) {
                // Fallback to opening Uber Driver by package
                val launchIntent = appContext.packageManager.getLaunchIntentForPackage("com.ubercab.driver")
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    appContext.startActivity(launchIntent)
                }
            }
            com.uberprofit.calculator.service.ScreenOcrService.requestImmediateScan()
            mainHandler.postDelayed({
                com.uberprofit.calculator.service.ScreenOcrService.requestImmediateScan()
            }, 300L)
            mainHandler.postDelayed({
                com.uberprofit.calculator.service.ScreenOcrService.requestImmediateScan()
            }, 650L)
        }

        val density = appContext.resources.displayMetrics.density
        val prefs = appContext.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        val savedX = prefs.getInt(KEY_HUD_POS_X, -1)
        val savedY = prefs.getInt(KEY_HUD_POS_Y, -1)
        val initialPos = OverlayCoordinateCalculator.resolvePosition(savedX, savedY, density)
        val dockWidthPx = (52 * density).toInt()
        val params = WindowManager.LayoutParams(
            dockWidthPx,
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
            hudView?.visibility = if (!isKeyboardVisible && (isUberForeground || isOfferActive || isAlertActive)) View.VISIBLE else View.GONE
            hudView?.alpha = 1.0f
            isHudAttached = true
            com.uberprofit.calculator.util.AppLogger.i("HUD", "Ventana flotante añadida exitosamente a la pantalla (x=${params.x}, y=${params.y}) ✅")
        } catch (e: Exception) {
            isHudAttached = false
            com.uberprofit.calculator.util.AppLogger.e("HUD", "Error al añadir ventana flotante: ${e.javaClass.simpleName} - ${e.message}")
            e.printStackTrace()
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
                        val viewW = (52 * metrics.density).toInt()
                        val viewH = hudView?.height?.takeIf { it > 0 } ?: (140 * metrics.density).toInt()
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
                            e.printStackTrace()
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (isDragging) {
                        saveHudPosition(params.x, params.y)
                    } else {
                        onClick?.invoke()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun toggleCollapse() {
        isCollapsed = !isCollapsed
        if (isCollapsed) {
            btnToggleCollapse?.text = "+"
            cancelErrorCountdown()
            dismissTripCompleted()
            layoutOfferSection?.visibility = View.GONE
            layoutOfferDetailsExpanded?.visibility = View.GONE
            layoutErrorCategories?.visibility = View.GONE
            layoutTripCompleted?.visibility = View.GONE
            tvLiveStatusMessage?.visibility = View.GONE
            btnOpenUberAction?.visibility = View.GONE
            btnQuickFeedback?.visibility = View.GONE
        } else {
            btnToggleCollapse?.text = "—"
            layoutOfferSection?.visibility = View.VISIBLE
            if (!isOfferActive) {
                tvVerdictBadge?.text = "--\n/h"
                tvVerdictBadge?.background?.mutate()?.setTint(Color.parseColor("#334155"))
                tvVerdictBadge?.setTextColor(Color.parseColor("#94A3B8"))
                tvSafetyBadge?.text = "🛡️\nOK"
                tvSafetyBadge?.background?.mutate()?.setTint(Color.parseColor("#334155"))
                tvSafetyBadge?.setTextColor(Color.parseColor("#94A3B8"))
                tvSafetyBadge?.visibility = View.VISIBLE
            }
            if (isAlertActive) {
                btnOpenUberAction?.visibility = View.VISIBLE
            }
            btnQuickFeedback?.visibility = View.GONE
        }
    }

    fun getHudBounds(): Rect? {
        val view = hudView ?: return null
        if (!isHudAttached || view.visibility != View.VISIBLE) return null
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        val left = location[0]
        val top = location[1]
        val width = (52 * appContext.resources.displayMetrics.density).toInt()
        val height = view.height.takeIf { it > 0 } ?: (140 * appContext.resources.displayMetrics.density).toInt()
        return Rect(left, top, left + width, top + height)
    }

    private var lastStatusText: String? = null
    private var lastMessageText: String? = null
    private var lastPillColor: Int? = null
    private var lastCompactStatus: String? = null
    private var hideHudRunnable: Runnable? = null

    // Stable memory of driver state so dismissing an offer/alert never resets to ⏸️
    private var lastKnownDriverStatus: String = "🟢 EN LÍNEA"
    private var lastKnownDriverColor: Int = Color.parseColor("#10B981")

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
        if (isKeyboardVisible == visible) return
        isKeyboardVisible = visible
        mainHandler.post {
            if (visible) {
                // If keyboard is open, hide HUD so it doesn't obstruct typing or keys
                hudView?.visibility = View.GONE
            } else {
                // Keyboard closed: restore visibility if Uber is in foreground or offer is active
                if (isUberForeground || isOfferActive || isAlertActive) {
                    ensureHudAttached()
                    hudView?.visibility = View.VISIBLE
                }
            }
        }
    }

    fun setUberForeground(inForeground: Boolean) {
        if (isUberForeground == inForeground) return
        isUberForeground = inForeground
        mainHandler.post {
            hideHudRunnable?.let {
                mainHandler.removeCallbacks(it)
                hideHudRunnable = null
            }
            if (inForeground) {
                if (!isKeyboardVisible) {
                    ensureHudAttached()
                    hudView?.visibility = View.VISIBLE
                }
            } else {
                // Debounce hiding HUD by 750ms to prevent flickering during transient window switches, dialogs, or popups
                val runnable = Runnable {
                    if (!isUberForeground && !isOfferActive && !isAlertActive) {
                        hudView?.visibility = View.GONE
                    }
                }
                hideHudRunnable = runnable
                mainHandler.postDelayed(runnable, 750L)
            }
        }
    }

    private var alertDismissRunnable: Runnable? = null
    private var offerDismissRunnable: Runnable? = null

    fun updateStatus(
        status: String,
        pillColor: Int = Color.parseColor("#10B981"),
        source: String = "UBER",
        message: String = "Buscando viajes..."
    ) {
        if (!status.contains("AVISO", ignoreCase = true) && !status.contains("DETECTADO", ignoreCase = true)) {
            lastKnownDriverStatus = status
            lastKnownDriverColor = pillColor
        }

        // Do not overwrite an active offer card or an incoming notification alert!
        if (isOfferActive || isAlertActive) {
            return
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
            if (isKeyboardVisible) {
                hideHudRunnable?.let { mainHandler.removeCallbacks(it); hideHudRunnable = null }
                hudView?.visibility = View.GONE
                return@post
            }
            if (!isUberForeground && !isOfferActive && !isAlertActive) {
                if (hideHudRunnable == null) {
                    val runnable = Runnable {
                        if (!isUberForeground && !isOfferActive && !isAlertActive) {
                            hudView?.visibility = View.GONE
                        }
                    }
                    hideHudRunnable = runnable
                    mainHandler.postDelayed(runnable, 750L)
                }
                return@post
            }
            hideHudRunnable?.let {
                mainHandler.removeCallbacks(it)
                hideHudRunnable = null
            }
            ensureHudAttached()
            hudView?.visibility = View.VISIBLE
            if (tvStatusBadge?.text != compactStatus) {
                tvStatusBadge?.text = compactStatus
            }
            tvStatusBadge?.background?.mutate()?.setTint(pillColor)
            if (tvSourceBadge?.text != source) {
                tvSourceBadge?.text = source
            }
            tvLiveStatusMessage?.text = message

            // Permanent Vertical Dock: Keep pills visible in idle with neutral gray styling
            if (isCollapsed) {
                layoutOfferSection?.visibility = View.GONE
            } else {
                layoutOfferSection?.visibility = View.VISIBLE
                if (!isOfferActive) {
                    resetIdleBadgesIfNecessary()
                }
            }

            layoutOfferDetailsExpanded?.visibility = View.GONE
            layoutErrorCategories?.visibility = View.GONE
            tvLiveStatusMessage?.visibility = View.GONE
            btnOpenUberAction?.visibility = View.GONE
            btnQuickFeedback?.visibility = View.GONE
        }
    }

    private fun resetIdleBadgesIfNecessary() {
        if (tvVerdictBadge?.text != "--\n/h") {
            tvVerdictBadge?.text = "--\n/h"
            tvVerdictBadge?.background?.mutate()?.setTint(Color.parseColor("#334155"))
            tvVerdictBadge?.setTextColor(Color.parseColor("#94A3B8"))
        }
        if (tvSafetyBadge?.text != "🛡️\nOK" || tvSafetyBadge?.visibility != View.VISIBLE) {
            tvSafetyBadge?.text = "🛡️\nOK"
            tvSafetyBadge?.background?.mutate()?.setTint(Color.parseColor("#334155"))
            tvSafetyBadge?.setTextColor(Color.parseColor("#94A3B8"))
            tvSafetyBadge?.visibility = View.VISIBLE
        }
    }

    fun showOfferEvaluation(evaluation: TripEvaluation, source: String = "PANTALLA", autoDismissMs: Long? = null) {
        val isIdenticalOffer = isOfferActive && lastEvaluation?.let { last ->
            last.offer.pay == evaluation.offer.pay &&
            last.offer.totalDistanceKm == evaluation.offer.totalDistanceKm &&
            last.offer.totalDurationMinutes == evaluation.offer.totalDurationMinutes &&
            last.category == evaluation.category &&
            last.safety?.detectedRating == evaluation.safety?.detectedRating &&
            last.safety?.isSafe == evaluation.safety?.isSafe
        } ?: false

        if (isIdenticalOffer) {
            return
        }

        lastEvaluation = evaluation
        isOfferActive = true
        isAlertActive = false
        lastStatusText = null
        lastCompactStatus = null
        hideHudRunnable?.let {
            mainHandler.removeCallbacks(it)
            hideHudRunnable = null
        }
        alertDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        offerDismissRunnable?.let { mainHandler.removeCallbacks(it) }

        // Start auto-dismiss timer only if an explicit duration is requested (e.g. for notifications)
        if (autoDismissMs != null && autoDismissMs > 0L) {
            val offerDismiss = Runnable {
                if (isOfferActive) {
                    clearOfferEvaluation()
                }
            }
            offerDismissRunnable = offerDismiss
            mainHandler.postDelayed(offerDismiss, autoDismissMs)
        }

        mainHandler.post {
            ensureHudAttached()
            hudView?.visibility = View.VISIBLE

            // 1. Rentabilidad Financiera (Veredicto y Ganancia Neta)
            val profitBadgeBgColor = when (evaluation.category) {
                Category.GREAT -> Color.parseColor("#059669")
                Category.GOOD -> Color.parseColor("#10B981")
                Category.ACCEPTABLE -> Color.parseColor("#D97706")
                Category.POOR -> Color.parseColor("#DC2626")
                Category.UNKNOWN -> Color.parseColor("#475569")
            }

            // 2. Seguridad Física / Zonas / Pasajero (Píldora RDD)
            val safety = evaluation.safety
            val isUnsafe = safety?.isSafe == false
            val (safetyShortText, safetyBadgeBgColor) = when {
                safety == null -> "🛡️\nOK" to Color.parseColor("#2563EB")
                safety.matchedDangerZone != null -> "🚨\nROJA" to Color.parseColor("#DC2626")
                safety.flags.contains(SafetyFlag.LOW_TRIPS_COUNT) && safety.isCash -> "🚨\nEFEC" to Color.parseColor("#DC2626")
                safety.flags.contains(SafetyFlag.LOW_TRIPS_COUNT) -> {
                    val trips = safety.detectedTripsCount ?: 0
                    "⚠️\n${trips}v" to Color.parseColor("#D97706")
                }
                safety.flags.contains(SafetyFlag.LOW_RATING) -> {
                    val rStr = safety.detectedRating?.let { String.format(Locale.US, "%.1f★", it) } ?: "BAJA"
                    "⚠️\n$rStr" to Color.parseColor("#D97706")
                }
                safety.isCash -> "💵\nEFEC" to Color.parseColor("#D97706")
                safety.hasMultipleStops -> "🛑\nPARAD" to Color.parseColor("#EA580C")
                isUnsafe -> "⚠️\nRIESG" to Color.parseColor("#DC2626")
                safety.matchedGoodZone != null -> {
                    val ratingStr = safety.detectedRating?.let { String.format(Locale.US, "%.1f★", it) } ?: "TOP"
                    "⭐\n$ratingStr" to Color.parseColor("#059669")
                }
                else -> {
                    val ratingStr = safety.detectedRating?.let { String.format(Locale.US, "%.1f★", it) } ?: "OK"
                    "🛡️\n$ratingStr" to Color.parseColor("#2563EB")
                }
            }

            // Ensure HUD is expanded so offer is visible
            if (isCollapsed) {
                isCollapsed = false
                btnToggleCollapse?.text = "—"
            }

            // Update Header
            tvStatusBadge?.text = "🚗"
            tvStatusBadge?.background?.mutate()?.setTint(Color.parseColor("#334155"))
            tvSourceBadge?.text = source
            btnQuickFeedback?.visibility = View.GONE

            // Show Offer Section
            layoutOfferSection?.visibility = View.VISIBLE

            // Render 3-Pill Glance Mode (Automotive Ergonomics)
            // Pill 1: Hourly Rate with Dynamic Traffic-Light Color (2-line dock format)
            tvVerdictBadge?.text = String.format(Locale.US, "$%.1f\n/h", evaluation.metrics.effectiveHourlyRate)
            tvVerdictBadge?.background?.mutate()?.setTint(profitBadgeBgColor)
            tvVerdictBadge?.setTextColor(Color.WHITE)

            // Pill 2: Safety Indicator & Passenger Rating
            tvSafetyBadge?.text = safetyShortText
            tvSafetyBadge?.background?.mutate()?.setTint(safetyBadgeBgColor)
            tvSafetyBadge?.setTextColor(Color.WHITE)
            tvSafetyBadge?.visibility = View.VISIBLE

            // Collapsed secondary details setup (compact format for 52dp dock)
            val sign = if (evaluation.metrics.netProfit >= 0) "+" else ""
            tvNetProfit?.text = String.format(
                Locale.US,
                "%s$%.1f",
                sign,
                evaluation.metrics.netProfit
            )
            tvNetProfit?.setTextColor(if (evaluation.metrics.netProfit >= 0) Color.parseColor("#34D399") else Color.parseColor("#F87171"))

            tvRateDetails?.text = String.format(
                Locale.US,
                "$%.2f/k",
                evaluation.metrics.netRatePerKm
            )

            tvOfferSummary?.text = String.format(
                Locale.US,
                "%.1fk\n%dm",
                evaluation.offer.totalDistanceKm,
                evaluation.offer.totalDurationMinutes
            )
            tvLiveStatusMessage?.visibility = View.GONE

            val ratingStr = safety?.detectedRating?.let { String.format(Locale.US, "%.1f★", it) } ?: ""
            val tripsStr = safety?.detectedTripsCount?.let { "\n${it}v" } ?: ""
            tvSafetyFullDetails?.text = "$ratingStr$tripsStr"
            tvSafetyFullDetails?.visibility = if (ratingStr.isNotEmpty() || tripsStr.isNotEmpty()) View.VISIBLE else View.GONE

            // 3. Context alerts (Mountain / Long pickup)
            val contextAlerts = mutableListOf<String>()
            if (!evaluation.metrics.pickupWarning.isNullOrEmpty()) {
                contextAlerts.add(evaluation.metrics.pickupWarning)
            }
            if (safety?.matchedMountainZone != null) {
                contextAlerts.add("⛰️ ${safety.matchedMountainZone.take(4).uppercase(Locale.US)}")
            }

            if (contextAlerts.isNotEmpty()) {
                tvContextBadge?.text = contextAlerts.joinToString("\n")
                tvContextBadge?.background?.mutate()?.setTint(Color.parseColor("#334155"))
                tvContextBadge?.visibility = View.VISIBLE
            } else {
                tvContextBadge?.visibility = View.GONE
            }

            // Always reset secondary details to collapsed on new offer
            layoutOfferDetailsExpanded?.visibility = View.GONE

            btnOpenUberAction?.visibility = View.GONE
        }
    }

    fun showIncomingNotificationAlert(notificationText: String, pendingIntent: PendingIntent?) {
        com.uberprofit.calculator.util.AppLogger.d("HUD", "Alerta de notificación entrante: $notificationText")
        if (isOfferActive) {
            com.uberprofit.calculator.util.AppLogger.d("HUD", "Ignorando alerta de notificación porque ya hay una oferta activa en pantalla")
            return
        }
        isAlertActive = true
        lastStatusText = null
        lastCompactStatus = null
        hideHudRunnable?.let {
            mainHandler.removeCallbacks(it)
            hideHudRunnable = null
        }
        offerDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        alertDismissRunnable?.let { mainHandler.removeCallbacks(it) }

        mainHandler.post {
            ensureHudAttached()
            hudView?.visibility = View.VISIBLE
            currentPendingIntent = pendingIntent

            if (isCollapsed) {
                isCollapsed = false
                btnToggleCollapse?.text = "—"
            }

            tvStatusBadge?.text = "🔔"
            tvStatusBadge?.background?.mutate()?.setTint(Color.parseColor("#D97706"))
            tvSourceBadge?.text = "NOTIF"

            layoutOfferSection?.visibility = View.VISIBLE
            resetIdleBadgesIfNecessary()

            tvLiveStatusMessage?.visibility = View.GONE
            btnOpenUberAction?.text = "📲"
            btnOpenUberAction?.visibility = View.VISIBLE
            btnQuickFeedback?.visibility = View.GONE

            val runnable = Runnable {
                if (isAlertActive) {
                    isAlertActive = false
                    btnOpenUberAction?.visibility = View.GONE
                    if (!isUberForeground) {
                        hideHudRunnable?.let { mainHandler.removeCallbacks(it) }
                        val hideRun = Runnable {
                            if (!isUberForeground && !isOfferActive && !isAlertActive) {
                                hudView?.visibility = View.GONE
                            }
                        }
                        hideHudRunnable = hideRun
                        mainHandler.postDelayed(hideRun, 750L)
                    } else {
                        updateStatus(
                            status = lastKnownDriverStatus,
                            pillColor = lastKnownDriverColor,
                            source = "ASISTENTE",
                            message = "Monitoreando solicitudes de Uber..."
                        )
                    }
                }
            }
            alertDismissRunnable = runnable
            mainHandler.postDelayed(runnable, 4_000L)
        }
    }

    fun showTripCompletedPrompt(
        record: CompletedTripRecord,
        onConfirmed: ((verdict: String, notes: String?) -> Unit)? = null
    ) {
        pendingCompletedTripConfirmation?.invoke("OK", "Auto-confirmado por nuevo evento")
        pendingCompletedTripConfirmation = onConfirmed
        tripCompletedDismissRunnable?.let { mainHandler.removeCallbacks(it) }

        mainHandler.post {
            ensureHudAttached()
            hudView?.visibility = View.VISIBLE
            if (isCollapsed) {
                isCollapsed = false
                btnToggleCollapse?.text = "—"
            }

            tvStatusBadge?.text = "🎉"
            tvStatusBadge?.background?.mutate()?.setTint(Color.parseColor("#059669"))

            layoutOfferSection?.visibility = View.GONE
            layoutErrorCategories?.visibility = View.GONE
            layoutTripCompleted?.visibility = View.VISIBLE

            tvCompletedTitle?.text = "🎉"
            val fareStr = String.format(Locale.US, "$%.1f", record.actualPay)
            tvCompletedDetails?.text = "+$fareStr\n${record.actualDurationMin}m"
            btnTripCompletedOk?.text = "👍"
            btnTripCompletedProblem?.text = "👎"

            btnTripCompletedOk?.setOnClickListener {
                val cb = pendingCompletedTripConfirmation
                pendingCompletedTripConfirmation = null
                dismissTripCompleted()
                cb?.invoke("OK", null)
                Toast.makeText(appContext, "✅ Viaje registrado: $fareStr", Toast.LENGTH_SHORT).show()
            }

            btnTripCompletedProblem?.setOnClickListener {
                val cb = pendingCompletedTripConfirmation
                pendingCompletedTripConfirmation = null
                dismissTripCompleted()
                cb?.invoke("PROBLEM", "Discrepancia o problema reportado por el chofer")
                sendQuickFeedback(
                    isPositive = false,
                    errorCategory = "GENERAL_BUG",
                    driverNotes = "VOTE_NEGATIVE (Problema fin de viaje)"
                )
            }

            // Auto-dismiss after 12s as OK
            val autoDismiss = Runnable {
                val cb = pendingCompletedTripConfirmation
                pendingCompletedTripConfirmation = null
                dismissTripCompleted()
                cb?.invoke("OK", "Auto-confirmado")
            }
            tripCompletedDismissRunnable = autoDismiss
            mainHandler.postDelayed(autoDismiss, 12_000L)
        }
    }

    fun dismissTripCompleted() {
        val cb = pendingCompletedTripConfirmation
        pendingCompletedTripConfirmation = null
        tripCompletedDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        tripCompletedDismissRunnable = null
        mainHandler.post {
            layoutTripCompleted?.visibility = View.GONE
            if (isKeyboardVisible) {
                hideHudRunnable?.let { mainHandler.removeCallbacks(it); hideHudRunnable = null }
                hudView?.visibility = View.GONE
                return@post
            }
            if (!isUberForeground) {
                hideHudRunnable?.let { mainHandler.removeCallbacks(it) }
                val runnable = Runnable {
                    if (!isUberForeground && !isOfferActive && !isAlertActive) {
                        hudView?.visibility = View.GONE
                    }
                }
                hideHudRunnable = runnable
                mainHandler.postDelayed(runnable, 750L)
                return@post
            }
            if (!isCollapsed) {
                layoutOfferSection?.visibility = View.VISIBLE
                resetIdleBadgesIfNecessary()
            }
        }
        cb?.invoke("OK", "Auto-confirmado")
    }

    fun clearOfferEvaluation() {
        isOfferActive = false
        isAlertActive = false
        currentPendingIntent = null
        lastEvaluation = null
        cancelErrorCountdown()
        dismissTripCompleted()
        alertDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        offerDismissRunnable?.let { mainHandler.removeCallbacks(it) }

        mainHandler.post {
            if (isKeyboardVisible) {
                hideHudRunnable?.let { mainHandler.removeCallbacks(it); hideHudRunnable = null }
                hudView?.visibility = View.GONE
                return@post
            }
            if (!isUberForeground) {
                hideHudRunnable?.let { mainHandler.removeCallbacks(it) }
                val runnable = Runnable {
                    if (!isUberForeground && !isOfferActive && !isAlertActive) {
                        hudView?.visibility = View.GONE
                    }
                }
                hideHudRunnable = runnable
                mainHandler.postDelayed(runnable, 750L)
                return@post
            }

            if (isCollapsed) {
                layoutOfferSection?.visibility = View.GONE
            } else {
                layoutOfferSection?.visibility = View.VISIBLE
                resetIdleBadgesIfNecessary()
            }
            layoutOfferDetailsExpanded?.visibility = View.GONE
            layoutErrorCategories?.visibility = View.GONE
            layoutTripCompleted?.visibility = View.GONE
            tvLiveStatusMessage?.visibility = View.GONE
            btnOpenUberAction?.visibility = View.GONE
            btnQuickFeedback?.visibility = View.GONE
            tvContextBadge?.visibility = View.GONE

            // Restore the last known driver status instead of forcing ⏸️
            val currentStatus = lastKnownDriverStatus
            val currentColor = lastKnownDriverColor
            val compactStatus = when {
                currentStatus.contains("DESCONECTADO", ignoreCase = true) -> "🔴"
                currentStatus.contains("EN LÍNEA", ignoreCase = true) || currentStatus.contains("UBER", ignoreCase = true) -> "🟢"
                currentStatus.contains("VIAJE", ignoreCase = true) -> "🚗"
                currentStatus.contains("PAUSA", ignoreCase = true) || currentStatus.contains("ESPERA", ignoreCase = true) || currentStatus.contains("SEGUNDO PLANO", ignoreCase = true) -> "⏸️"
                else -> currentStatus.take(3)
            }
            if (tvStatusBadge?.text != compactStatus) {
                tvStatusBadge?.text = compactStatus
            }
            tvStatusBadge?.background?.mutate()?.setTint(currentColor)

            // Sync cache so subsequent identical updateStatus calls don't re-render or flicker
            lastCompactStatus = compactStatus
            lastPillColor = currentColor
            lastStatusText = currentStatus
        }
    }

    private fun promptErrorCategory() {
        if (layoutErrorCategories?.visibility == View.VISIBLE) {
            cancelErrorCountdown()
            sendQuickFeedback(
                isPositive = false,
                errorCategory = "GENERAL_BUG",
                driverNotes = "VOTE_NEGATIVE (Sin especificar motivo)"
            )
            return
        }

        layoutErrorCategories?.visibility = View.VISIBLE
        countdownSeconds = 5
        tvErrorPrompt?.text = "🚨 ¿Qué falló? (Auto en 5s)"

        val runnable = object : Runnable {
            override fun run() {
                countdownSeconds--
                if (countdownSeconds > 0) {
                    tvErrorPrompt?.text = "🚨 ¿Qué falló? (Auto en ${countdownSeconds}s)"
                    mainHandler.postDelayed(this, 1000L)
                } else {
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

    private fun cancelErrorCountdown() {
        errorCountdownRunnable?.let { mainHandler.removeCallbacks(it) }
        errorCountdownRunnable = null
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
            tvStatusBadge?.text?.contains("EN VIAJE") == true -> "IN_TRIP"
            tvStatusBadge?.text?.contains("EN ESPERA") == true -> "WAITING"
            tvStatusBadge?.text?.contains("DESCONECTADO") == true -> "OFFLINE"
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
        if (isPositive) {
            tvStatusBadge?.text = "👍 OFERTA VÁLIDA"
            tvStatusBadge?.background?.setTint(Color.parseColor("#166534"))
        } else {
            btnVoteNegative?.text = "✓ Listo"
            val badgeText = when (resolvedCategory) {
                "FARE_MISREAD" -> "💵 ERROR TARIFA"
                "ROUTE_MISREAD" -> "📍 ERROR KM/MIN"
                "FROZEN_HUD" -> "❄️ HUD PEGADO"
                else -> "🚨 ERROR REPORTADO"
            }
            tvStatusBadge?.text = badgeText
            tvStatusBadge?.background?.setTint(Color.parseColor("#991B1B"))
        }

        Toast.makeText(appContext, if (isPositive) "👍 Calificación registrada" else "🚨 Reporte registrado al instante", Toast.LENGTH_SHORT).show()

        mainHandler.postDelayed({
            btnVoteNegative?.isEnabled = true
            btnVoteNegative?.text = "👎 Reportar error de lectura"
        }, 3000L)

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val prefs = appContext.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
                val supabaseUrl = prefs.getString(MainActivity.KEY_SUPABASE_URL, null).takeUnless { it.isNullOrBlank() } ?: MainActivity.DEFAULT_SUPABASE_URL
                val supabaseKey = prefs.getString(MainActivity.KEY_SUPABASE_KEY, null).takeUnless { it.isNullOrBlank() } ?: MainActivity.DEFAULT_SUPABASE_KEY
                val client = SupabaseClient(SupabaseConfig(supabaseUrl, supabaseKey))

                var screenshotUrl: String? = null
                if (jpegBytes != null && jpegBytes.isNotEmpty()) {
                    val fileName = "report_${if (isPositive) "pos" else "neg"}_${System.currentTimeMillis()}.jpg"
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
            } catch (_: Exception) {}
            isHudAttached = false
            hudView = null
        }
    }

    fun hideOverlay() {
        clearOfferEvaluation()
        hideHudRunnable?.let {
            mainHandler.removeCallbacks(it)
            hideHudRunnable = null
        }
        mainHandler.post {
            hudView?.visibility = View.GONE
        }
    }

    fun showDebugBanner(source: String, text: String, status: String, isOffer: Boolean) {
        mainHandler.post {
            ensureHudAttached()
            hudView?.visibility = View.VISIBLE
            val color = if (isOffer) Color.parseColor("#059669") else Color.parseColor("#2563EB")
            updateStatus(if (isOffer) "🚗 OFERTA DETECTADA" else status, color, source, text)
        }
    }

    companion object {
        const val KEY_HUD_POS_X = "hud_pos_x"
        const val KEY_HUD_POS_Y = "hud_pos_y"
        private const val OFFER_AUTO_DISMISS_DELAY_MS = 14_000L

        @Volatile
        private var instance: OverlayManager? = null

        fun getInstance(context: Context): OverlayManager {
            return instance ?: synchronized(this) {
                instance ?: OverlayManager(context).also { instance = it }
            }
        }
    }
}
