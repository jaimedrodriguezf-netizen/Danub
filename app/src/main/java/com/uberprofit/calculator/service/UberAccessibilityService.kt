package com.uberprofit.calculator.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.uberprofit.calculator.data.remote.DriverHistoryRuntimeHolder
import com.uberprofit.calculator.data.remote.TripLifecycleDiagnostics
import com.uberprofit.calculator.domain.CompletionPayParser
import com.uberprofit.calculator.domain.OfferCardAnchorValidator
import com.uberprofit.calculator.domain.OfferStabilizer
import com.uberprofit.calculator.domain.TripEvaluation
import com.uberprofit.calculator.domain.TripProfitabilityCalculator
import com.uberprofit.calculator.domain.UberDriverState
import com.uberprofit.calculator.ui.MainActivity
import com.uberprofit.calculator.ui.OverlayManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Suppress("DEPRECATION")
class UberAccessibilityService : AccessibilityService() {

    private val calculator = TripProfitabilityCalculator()
    private val anchorValidator = OfferCardAnchorValidator()
    private val screenTextClassifier = OcrScreenClassifier(anchorValidator)
    private val stateEvaluator = UberAppStateEvaluator()
    private val offerPresencePolicy = UberOfferPresencePolicy()
    private lateinit var overlayManager: OverlayManager
    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private var lastEventTimestamp = 0L
    private var lastProcessedText: String? = null
    private var clearOfferJob: Job? = null
    private var wasUberInForeground = false
    private var lastThirdPartyWindowCheck = 0L
    private var lastWindowsQueryTimestamp = 0L

    private fun isNavigationOrMapPackage(pkg: String): Boolean {
        if (pkg.isBlank()) return false
        val lower = pkg.lowercase(java.util.Locale.US)
        return lower.contains("maps") || lower.contains("waze") || lower.contains("navigation") || lower.contains("here")
    }

    override fun onCreate() {
        super.onCreate()
        isAccessibilityRunning = true
        overlayManager = OverlayManager.getInstance(this)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        isAccessibilityRunning = true
        activeInstance = this
        overlayManager.onOverlayHostChanged()
        // After an app update the process is recreated while the previous foreground app
        // (often Uber with a live offer) stays on screen. No AccessibilityEvent is emitted
        // until the screen changes, so evaluate the current window proactively.
        serviceScope.launch(Dispatchers.Main) {
            delay(300L)
            refreshActiveWindowAfterReconnect()
        }
    }

    private fun refreshActiveWindowAfterReconnect() {
        if (!isAccessibilityRunning || !ScreenOcrService.isServiceRunning) return
        val root = try { rootInActiveWindow } catch (_: Exception) { null } ?: return
        try {
            val pkg = root.packageName?.toString().orEmpty()
            if (!isUberPackage(pkg)) {
                wasUberInForeground = false
                ScreenOcrService.setUberAppActive(false)
                overlayManager.setUberForeground(false)
                ScreenOcrService.requestImmediateScan()
                return
            }
            wasUberInForeground = true
            ScreenOcrService.setUberAppActive(true)
            overlayManager.setUberForeground(true)
            val textBuilder = StringBuilder(512)
            extractTextFromNode(root, textBuilder, depth = 0, visitedCount = intArrayOf(0))
            val fullText = textBuilder.toString().trim()
            if (fullText.isBlank()) return
            val classification = screenTextClassifier.classify(fullText)
            if (classification.isCompletedScreen) {
                recordCompletionDiagnostic("ACCESSIBILITY_RECONNECT", fullText, "pay=${CompletionPayParser.parse(fullText)}")
                ScreenOcrService.notifyTripCompletedDetected(actualPay = CompletionPayParser.parse(fullText))
                overlayManager.updateStatus(
                    status = "🏁 VIAJE COMPLETADO",
                    pillColor = OverlayManager.COLOR_GREEN_LIGHT,
                    source = "UBER",
                    message = "Viaje finalizado"
                )
            } else if (classification.isOffer || anchorValidator.isOfferCardPresent(fullText)) {
                processExtractedOfferText(fullText, "PANTALLA (REINICIO)")
            } else {
                ScreenOcrService.requestImmediateScan()
            }
        } catch (_: Exception) {
            // Recovery on connect is best-effort; normal accessibility events continue after.
        } finally {
            try { root.recycle() } catch (_: Exception) {}
        }
    }


    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        // The floating HUD and all monitoring belong to the active bot session: pressing
        // "Detener bot" must stop OCR, accessibility processing, overlays and notifications.
        if (!ScreenOcrService.isServiceRunning) return

        // 1. Notification Events: Intercept notifications posted by Uber Driver / Uber / SystemUI
        if (event.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            handleNotificationAccessibilityEvent(event)
            return
        }

        val eventPkg = event.packageName?.toString().orEmpty()
        val isUber = isUberPackage(eventPkg)
        val isNavOrSystem = isNavigationOrMapPackage(eventPkg) || eventPkg.contains("systemui")

        // Battery Guard: Immediately bypass non-essential high-frequency events from unrelated third-party apps (social media, browser, chat)
        if (!isUber && !isNavOrSystem) {
            val isHighFrequency = event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED ||
                                  event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED ||
                                  event.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED
            if (isHighFrequency) {
                return
            }
            val nowMs = SystemClock.uptimeMillis()
            if (nowMs - lastThirdPartyWindowCheck < 350L) {
                return
            }
            lastThirdPartyWindowCheck = nowMs
        }

        val hasOfferHint = if (isUber) eventContainsOfferHint(event) else false

        // Strict Throttling BEFORE node inspection: ignore rapid non-priority events (map
        // animations, timer ticks). User clicks, window state changes and offer hints remain 0ms.
        val isPriorityEvent = hasOfferHint ||
                              event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                              event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
                              event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
        val now = SystemClock.uptimeMillis()
        val minInterval = if (isPriorityEvent) 0L else MIN_EVENT_INTERVAL_MS
        if (now - lastEventTimestamp < minInterval) {
            return
        }
        lastEventTimestamp = now

        if (isUber) {
            // Auto-dismiss anti-screenshot warning dialogs from Uber
            val probeNode = event.source ?: try { rootInActiveWindow } catch (_: Exception) { null }
            if (probeNode != null) {
                val dismissed = tryDismissUberScreenshotWarning(probeNode)
                if (probeNode != event.source) {
                    try { probeNode.recycle() } catch (_: Exception) {}
                }
                if (dismissed) return
            }

            // Fast-path: Trigger OCR burst on window state changes OR when event hints at an offer popup
            val isWindowState = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            if (isWindowState || hasOfferHint) {
                val reason = if (isWindowState && hasOfferHint) "Ventana + Tarjeta de oferta" else if (isWindowState) "Cambio de ventana" else "Indicio de oferta en pantalla"
                val burstAccepted = ScreenOcrService.triggerBurstMode(durationMs = if (hasOfferHint) 2500L else 2000L)
                if (burstAccepted) {
                    com.uberprofit.calculator.util.AppLogger.i("DISPARO_OCR", "📱 [EVENTO UBER] $reason -> Activando ráfaga OCR")
                }
            }

            // Fast-path: Immediate direct status classification from event payload!
            wasUberInForeground = true
            tryDirectStatusUpdate(event)
            ScreenOcrService.setUberAppActive(true)
            overlayManager.setUberForeground(true)
        }

        // 3. Locate the single best Uber node (prioritizing offer cards and floating widgets)
        val targetInfo = findBestUberTargetNode(event)
        if (targetInfo != null) {
            val (node, _) = targetInfo
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            if (bounds.width() > 180 && bounds.height() > 180) {
                ScreenOcrService.updateActiveCardBounds(bounds, isAuthoritative = true)
            }
            ScreenOcrService.setUberAppActive(true)
            overlayManager.setUberForeground(true)
            if (!overlayManager.isOfferActive) {
                ScreenOcrService.triggerBurstMode(durationMs = 2500L)
            }
            startCardWatchdog()
        } else if (overlayManager.isOfferActive && event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            // Fast check on user clicks (tapping 'X', 'Rechazar', or outside): check if card was dismissed
            serviceScope.launch(Dispatchers.Main) {
                delay(150L)
                // Check all visible windows via exhaustive presence policy so a floating
                // Uber card over another app is not mistaken for absence.
                if (evaluateOfferDismissal() && overlayManager.isOfferActive) {
                    com.uberprofit.calculator.util.AppLogger.i(TAG, "👆 Clic de usuario: tarjeta ausente en todas las ventanas -> Descartando overlay en 0ms")
                    releaseOfferOverlay("Clic de usuario: tarjeta ausente en todas las ventanas")
                }
            }
        }
        val activeRootForState = rootInActiveWindow
        val activeWindowPackage = activeRootForState?.packageName?.toString()
        val appState = try {
            stateEvaluator.evaluateState(
                eventPackage = event.packageName?.toString(),
                activeWindowPackage = activeWindowPackage,
                hasOfferCard = targetInfo != null,
                wasUberForeground = wasUberInForeground
            )
        } finally {
            activeRootForState?.recycle()
        }

        when (appState) {
            UberAppState.BACKGROUND -> {
                wasUberInForeground = false
                ScreenOcrService.setUberAppActive(false)
                overlayManager.setUberForeground(false)
                overlayManager.updateStatus(
                    status = "⏸️ ESPERA",
                    pillColor = OverlayManager.COLOR_TEXT_MUTED,
                    source = "STANDBY",
                    message = "Esperando ofertas o notificaciones de Uber..."
                )
                return
            }
            UberAppState.FOREGROUND_IDLE -> {
                wasUberInForeground = true
                ScreenOcrService.setUberAppActive(true)
                overlayManager.setUberForeground(true)
                // Fallback & Idle State Classification:
                // Extract full text from rootInActiveWindow or event.source
                val rootNode = rootInActiveWindow ?: event.source
                if (rootNode != null) {
                    try {
                        val pkg = rootNode.packageName?.toString().orEmpty()
                        if (isUberPackage(pkg)) {
                            val sb = StringBuilder(512)
                            val visited = intArrayOf(0)
                            extractTextFromNode(rootNode, sb, depth = 0, visitedCount = visited)
                            val fullText = sb.toString().trim()
                            if (fullText.isNotBlank()) {
                                val lower = fullText.lowercase()
                                val classification = screenTextClassifier.classify(fullText)
                                val hasOffer = anchorValidator.isOfferCardPresent(fullText)
                                val isActiveTrip = classification.isActiveTrip
                                val isCompletedTrip = classification.isCompletedScreen

                                // A summary/rating screen still prints the offer wording, the
                                // category and the metrics, so the completion marker decides
                                // first (D1/D4): otherwise the finished trip is treated as an offer.
                                if (isCompletedTrip) {
                                    recordCompletionDiagnostic("ACCESSIBILITY_ROOT", fullText, "pay=${CompletionPayParser.parse(fullText)}")
                                    ScreenOcrService.notifyTripCompletedDetected(actualPay = CompletionPayParser.parse(fullText))
                                    overlayManager.updateStatus(
                                        status = "🏁 VIAJE COMPLETADO",
                                        pillColor = OverlayManager.COLOR_GREEN_LIGHT,
                                        source = "UBER",
                                        message = "Viaje finalizado"
                                    )
                                } else if (hasOffer) {
                                    ScreenOcrService.requestImmediateScan()
                                    processExtractedOfferText(fullText, "PANTALLA (ROOT)")
                                } else if (isActiveTrip) {
                                    ScreenOcrService.notifyInTripDetected()
                                    overlayManager.updateStatus(
                                        status = "🚗 EN VIAJE",
                                        pillColor = OverlayManager.COLOR_PRIMARY_BLUE,
                                        source = "UBER",
                                        message = "Viaje en curso con pasajero"
                                    )
                                } else {
                                    val isConnecting = lower.contains("conectando") ||
                                                       lower.contains("iniciando sesión") ||
                                                       lower.contains("estableciendo conexión") ||
                                                       lower.contains("cargando...")

                                    val isOnline = !isConnecting && (
                                                   lower.contains("estás conectado") ||
                                                   lower.contains("estás conectada") ||
                                                   lower.contains("en línea") ||
                                                   lower.contains("buscando solicitud") ||
                                                   lower.contains("buscando viajes") ||
                                                   lower.contains("encontrar viajes") ||
                                                   lower.contains("buscando...") ||
                                                   lower.contains("buscando oportunidades") ||
                                                   lower.contains("online"))

                                    val isOffline = !isConnecting && !isOnline && (
                                                    lower.contains("desconectado") ||
                                                    lower.contains("desconectada") ||
                                                    lower.contains("sin conexión") ||
                                                    lower.contains("fuera de línea") ||
                                                    lower.contains("offline") ||
                                                    lower.contains("no es posible conectarse") ||
                                                    lower.contains("se requiere una acción") ||
                                                    lower.contains("acciones requeridas") ||
                                                    lower.contains("conéctate cuando") ||
                                                    lower.contains("tienes todo listo") ||
                                                    lower.contains("estás fuera de línea") ||
                                                    (lower.contains("conéctate") && !lower.contains("conectado")) ||
                                                    (lower.contains("iniciar") && !lower.contains("iniciar viaje") && !lower.contains("iniciar uber")))

                                    val isPaused = lower.contains("en pausa") ||
                                                   lower.contains("solicitudes en pausa") ||
                                                   lower.contains("nuevas solicitudes detenidas") ||
                                                   lower.contains("pausar solicitudes") ||
                                                   (lower.contains("pausa") && !lower.contains("sin pausa"))

                                    if (ScreenOcrService.currentTripState() == UberDriverState.IN_TRIP &&
                                        !hasOffer && !isActiveTrip && !isCompletedTrip &&
                                        !isConnecting && !isPaused && !isOnline && !isOffline
                                    ) {
                                        TripLifecycleDiagnostics.record(
                                            context = applicationContext,
                                            scope = serviceScope,
                                            source = "ACCESSIBILITY_ROOT",
                                            eventType = "IN_TRIP_UNKNOWN_SCREEN",
                                            screenText = fullText,
                                            oldState = UberDriverState.IN_TRIP.name,
                                            isUberForeground = true
                                        )
                                    }

                                    // Clear any active offer overlay if screen transitioned to idle map/status
                                    if (overlayManager.isOfferActive || ScreenOcrService.getActiveCardBounds() != null) {
                                        com.uberprofit.calculator.util.AppLogger.i(TAG, "🏁 Pantalla de estado Uber activa sin tarjeta -> Descartando overlay en 0ms")
                                        clearOfferJob?.cancel()
                                        releaseOfferOverlay("Pantalla de estado Uber sin tarjeta")
                                    }

                                    when {
                                        isConnecting -> {
                                            overlayManager.updateStatus(
                                                status = "🟡 CONECTANDO",
                                                pillColor = OverlayManager.COLOR_AMBER,
                                                source = "UBER",
                                                message = "Conectando a Uber..."
                                            )
                                        }
                                        isPaused -> {
                                            overlayManager.updateStatus(
                                                status = "⏸️ EN PAUSA",
                                                pillColor = OverlayManager.COLOR_AMBER,
                                                source = "UBER",
                                                message = "Solicitudes en pausa en Uber."
                                            )
                                        }
                                        isOnline -> {
                                            ScreenOcrService.notifySearchingDetected()
                                            ScreenOcrService.setDriverOffline(false)
                                            overlayManager.updateStatus(
                                                status = "🟢 EN LÍNEA",
                                                pillColor = OverlayManager.COLOR_GREEN_LIGHT,
                                                source = "UBER",
                                                message = "Buscando viajes... Monitoreando ofertas."
                                            )
                                        }
                                        isOffline -> {
                                            ScreenOcrService.notifyOfflineDetected()
                                            ScreenOcrService.setDriverOffline(true)
                                            overlayManager.updateStatus(
                                                status = "🔴 DESCONECTADO",
                                                pillColor = OverlayManager.COLOR_RED,
                                                source = "UBER",
                                                message = "Estás fuera de línea en Uber. Conéctate para recibir viajes."
                                            )
                                        }
                                        else -> {
                                            overlayManager.updateStatus(
                                                status = "🟢 UBER ABIERTO",
                                                pillColor = OverlayManager.COLOR_GREEN_LIGHT,
                                                source = "UBER",
                                                message = "Monitoreando Uber..."
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        if (rootNode != event.source) {
                            try { rootNode.recycle() } catch (e: Exception) {}
                        }
                    }
                }
                return
            }
            UberAppState.FOREGROUND_OFFER -> {
                ScreenOcrService.setUberAppActive(true)
                overlayManager.setUberForeground(true)
            }
        }

        if (targetInfo == null) return

        val (targetNode, sourceBadge) = targetInfo
        try {
            // 4. Fast bounded text extraction from the SINGLE target node
            val stringBuilder = StringBuilder(256)
            val visitedCount = intArrayOf(0)
            extractTextFromNode(targetNode, stringBuilder, depth = 0, visitedCount = visitedCount)
            val extractedText = stringBuilder.toString().trim()

            if (extractedText.isBlank()) return

            // 5. Text Deduplication
            if (extractedText == lastProcessedText) {
                return
            }
            lastProcessedText = extractedText

            // 6. Offload parsing and evaluation to background thread
            serviceScope.launch(Dispatchers.Default) {
                try {
                    if (!ScreenOcrService.isServiceRunning) return@launch
                    if (!anchorValidator.isOfferCardPresent(extractedText)) {
                        throw IllegalArgumentException("Texto sin ancla de tarjeta de oferta válida")
                    }
                    val costConfig = MainActivity.getCostConfig(this@UberAccessibilityService)
                    val safetyGuard = MainActivity.getSafetyGuard(this@UberAccessibilityService)
                    val evaluation = calculator.evaluateOfferText(extractedText, costConfig, safetyGuard)
                    if (!ScreenOcrService.isServiceRunning) return@launch

                    // Valid offer detected on screen or floating widget!
                    clearOfferJob?.cancel()
                    overlayManager.showOfferEvaluation(evaluation, sourceBadge)
                    publishOfferToTripFlow(evaluation)

                    com.uberprofit.calculator.util.AppLogger.i(
                        "ACCESSIBILITY",
                        "✅ Oferta evaluada ($sourceBadge): Tarifa=$${String.format(java.util.Locale.US, "%.2f", evaluation.offer.pay)}, Dist=${evaluation.offer.totalDistanceKm}km, Dur=${evaluation.offer.totalDurationMinutes}min -> Veredicto=${evaluation.category}"
                    )
                } catch (e: IllegalArgumentException) {
                    if (!ScreenOcrService.isServiceRunning) return@launch
                    // Non-offer screen in Uber: Accurately detect if driver is OFFLINE, ONLINE, or TRIPS!
                    val lower = extractedText.lowercase()

                    val isConnecting = lower.contains("conectando") ||
                                       lower.contains("iniciando sesión") ||
                                       lower.contains("estableciendo conexión") ||
                                       lower.contains("cargando...")

                    val isOffline = !isConnecting && (
                                    lower.contains("desconectado") ||
                                    lower.contains("desconectada") ||
                                    lower.contains("sin conexión") ||
                                    lower.contains("fuera de línea") ||
                                    lower.contains("offline") ||
                                    lower.contains("no es posible conectarse") ||
                                    lower.contains("se requiere una acción") ||
                                    lower.contains("acciones requeridas") ||
                                    lower.contains("conéctate cuando") ||
                                    lower.contains("tienes todo listo para conectarte") ||
                                    (lower.contains("conéctate") && !lower.contains("conectado")) ||
                                    (lower.contains("iniciar") && !lower.contains("iniciar viaje") && !lower.contains("iniciar uber")))

                    val isOnline = !isConnecting && (
                                   lower.contains("estás conectado") ||
                                   lower.contains("estás conectada") ||
                                   lower.contains("en línea") ||
                                   lower.contains("buscando solicitud de viaje") ||
                                   lower.contains("buscando viajes") ||
                                   lower.contains("encontrar viajes") ||
                                   (lower.contains("conectado") && !isOffline) ||
                                   lower.contains("online"))

                    // A real incoming trip MUST have an explicit action button (Aceptar/Accept)
                    // or a vehicle category accompanied by distance and time.
                    // Idle menus like "Agenda de solicitud de viaje" must NEVER trigger this!
                    val hasActionButton = lower.contains("aceptar") ||
                                          lower.contains("accept") ||
                                          lower.contains("toca para aceptar") ||
                                          lower.contains("rechazar")

                    val hasVehicleCategory = lower.contains("uberx") ||
                                             lower.contains("flash") ||
                                             lower.contains("moto") ||
                                             lower.contains("comfort") ||
                                             lower.contains("confort") ||
                                             lower.contains("black") ||
                                             lower.contains("promo") ||
                                             lower.contains("entrega")

                    val hasDistanceAndTime = (lower.contains("km") || lower.contains("mi")) &&
                                             (lower.contains("min") || lower.contains("minuto"))

                    val isPaused = lower.contains("en pausa") ||
                                   lower.contains("solicitudes en pausa") ||
                                   lower.contains("nuevas solicitudes detenidas") ||
                                   lower.contains("pausar solicitudes") ||
                                   (lower.contains("pausa") && !lower.contains("sin pausa"))

                    val hasTripIndicators = hasActionButton || (hasVehicleCategory && hasDistanceAndTime)

                    if (hasTripIndicators) {
                        if (!overlayManager.isOfferActive) {
                            ScreenOcrService.triggerBurstMode(durationMs = 2500L)
                        }
                        val snippet = if (extractedText.length > 90) extractedText.take(90) + "..." else extractedText
                        com.uberprofit.calculator.util.AppLogger.w(
                            "ACCESSIBILITY",
                            "⚠️ Solicitud de viaje entrante ($sourceBadge) detectada. Texto: '$extractedText'"
                        )
                        if (!overlayManager.isOfferActive) {
                            overlayManager.updateStatus(
                                status = "🚗 VIAJE DETECTADO",
                                pillColor = OverlayManager.COLOR_SLATE_BORDER,
                                source = sourceBadge,
                                message = snippet
                            )
                        }
                    } else if (isConnecting) {
                        overlayManager.updateStatus(
                            status = "🟡 CONECTANDO",
                            pillColor = OverlayManager.COLOR_AMBER,
                            source = "UBER",
                            message = "Conectando a Uber..."
                        )
                    } else if (isPaused) {
                        com.uberprofit.calculator.util.AppLogger.i("ACCESSIBILITY", "Estado Uber: ⏸️ EN PAUSA")
                        overlayManager.updateStatus(
                            status = "⏸️ EN PAUSA",
                            pillColor = OverlayManager.COLOR_AMBER,
                            source = "UBER",
                            message = "Solicitudes en pausa en Uber."
                        )
                    } else if (isOffline) {
                        com.uberprofit.calculator.util.AppLogger.i("ACCESSIBILITY", "Estado Uber: 🔴 DESCONECTADO")
                        overlayManager.updateStatus(
                            status = "🔴 DESCONECTADO",
                            pillColor = OverlayManager.COLOR_RED,
                            source = "UBER",
                            message = "Estás fuera de línea en Uber. Conéctate para recibir viajes."
                        )
                    } else if (isOnline) {
                        com.uberprofit.calculator.util.AppLogger.i("ACCESSIBILITY", "Estado Uber: 🟢 EN LÍNEA")
                        overlayManager.updateStatus(
                            status = "🟢 EN LÍNEA",
                            pillColor = OverlayManager.COLOR_GREEN_LIGHT,
                            source = "UBER",
                            message = "Buscando viajes... Monitoreando ofertas."
                        )
                    } else {
                        overlayManager.updateStatus(
                            status = "🟢 UBER ABIERTO",
                            pillColor = OverlayManager.COLOR_GREEN_LIGHT,
                            source = "UBER",
                            message = "Monitoreando Uber..."
                        )
                    }

                    // Keep offer clear timer active
                    if (clearOfferJob?.isActive != true) {
                        scheduleOfferClear()
                    }
                }
            }
        } finally {
            try {
                targetNode.recycle()
            } catch (e: Exception) {
                // already recycled
            }
        }
    }

    private fun scheduleOfferClear() {
        clearOfferJob?.cancel()
        clearOfferJob = serviceScope.launch {
            delay(DISMISS_GRACE_PERIOD_MS)
            releaseOfferOverlay("Clear programado de oferta")
            lastProcessedText = ""
        }
    }

    private var cardWatchdogJob: Job? = null
    @Volatile
    private var missingCardConsecutiveChecks = 0

    private fun startCardWatchdog() {
        if (!ScreenOcrService.isServiceRunning) return
        if (cardWatchdogJob?.isActive == true) return
        missingCardConsecutiveChecks = 0
        cardWatchdogJob = serviceScope.launch(Dispatchers.Main) {
            while (isActive && overlayManager.isOfferActive && ScreenOcrService.isServiceRunning) {
                delay(400L)
                // Check all visible windows via exhaustive presence policy so a floating
                // Uber card over Maps/WhatsApp is not mistaken for absence. See S1 fix.
                if (evaluateOfferDismissal()) {
                    missingCardConsecutiveChecks++
                    if (missingCardConsecutiveChecks >= 2) { // 2 checks x 400ms = 800ms
                        com.uberprofit.calculator.util.AppLogger.i(TAG, "🏁 Watchdog: Tarjeta ausente en todas las ventanas tras ${missingCardConsecutiveChecks * 400}ms -> Removiendo marco y HUD")
                        // El watchdog se detiene a sí mismo: no debe cancelar su propia corrutina.
                        releaseOfferOverlay("Watchdog: tarjeta ausente en todas las ventanas", stopWatchdog = false)
                        missingCardConsecutiveChecks = 0
                        break
                    }
                } else {
                    // Card confirmed present or scan incomplete/uncertain — be conservative
                    missingCardConsecutiveChecks = 0
                }
            }
        }
    }

    /**
     * Evaluates whether the active offer overlay should be dismissed by performing
     * an exhaustive inspection across all windows using [offerPresencePolicy].
     *
     * Incomplete scans (e.g. windows query throws, window roots unavailable) are
     * treated as uncertain — returning false to prevent false dismissal.
     * Dismissal requires confirmed absence across all relevant windows.
     */
    private fun evaluateOfferDismissal(): Boolean {
        return offerPresencePolicy.shouldDismissOverlay(
            activeWindowScan = {
                val activeRoot = try { rootInActiveWindow } catch (_: Exception) { null }
                if (activeRoot == null) {
                    UberOfferPresencePolicy.ScanOutcome.UNAVAILABLE
                } else {
                    try {
                        val card = findOfferCard(activeRoot)
                        if (card != null) {
                            try { card.recycle() } catch (_: Exception) {}
                            UberOfferPresencePolicy.ScanOutcome.CARD_FOUND
                        } else {
                            UberOfferPresencePolicy.ScanOutcome.NO_CARD
                        }
                    } finally {
                        try { activeRoot.recycle() } catch (_: Exception) {}
                    }
                }
            },
            floatingWindowsScan = {
                try {
                    val screenWindows = windows
                    if (screenWindows.isNullOrEmpty()) {
                        UberOfferPresencePolicy.ScanOutcome.UNAVAILABLE
                    } else {
                        var cardFound = false
                        var allRootsInspected = true

                        for (window in screenWindows) {
                            val root = window.root
                            if (root == null) {
                                allRootsInspected = false
                                continue
                            }
                            try {
                                var pkg = root.packageName?.toString().orEmpty()
                                if (pkg.isEmpty() && root.childCount > 0) {
                                    try {
                                        pkg = root.getChild(0)?.packageName?.toString().orEmpty()
                                    } catch (_: Exception) {}
                                }
                                val isSystemUi = pkg.contains("systemui")
                                if (isUberPackage(pkg) || isSystemUi) {
                                    val card = findOfferCard(root)
                                    if (card != null) {
                                        cardFound = true
                                        try { card.recycle() } catch (_: Exception) {}
                                        break
                                    }
                                }
                            } finally {
                                try { root.recycle() } catch (_: Exception) {}
                            }
                        }

                        if (cardFound) {
                            UberOfferPresencePolicy.ScanOutcome.CARD_FOUND
                        } else if (!allRootsInspected) {
                            UberOfferPresencePolicy.ScanOutcome.UNAVAILABLE
                        } else {
                            UberOfferPresencePolicy.ScanOutcome.NO_CARD
                        }
                    }
                } catch (_: Exception) {
                    UberOfferPresencePolicy.ScanOutcome.UNAVAILABLE
                }
            }
        )
    }

    private fun stopCardWatchdog() {
        cardWatchdogJob?.cancel()
        cardWatchdogJob = null
        missingCardConsecutiveChecks = 0
    }

    /**
     * Single release path for every external dismissal of the offer overlay: the accessibility
     * dismiss click, the card watchdog, the idle status screen, the scheduled clear and the
     * immediate dismiss requests all end here, so the HUD/overlay cleanup and the stabilizer
     * segment release can never drift apart.
     *
     * Clearing the overlay alone left the OfferStabilizer holding the previous card, so the next
     * similar card was retained (never shown nor published) for the rest of the offer window and
     * the OCR throttle kept its active-offer state forever.
     */
    private fun releaseOfferOverlay(reason: String, stopWatchdog: Boolean = true) {
        if (stopWatchdog) stopCardWatchdog()
        ScreenOcrService.clearActiveCardBounds()
        overlayManager.clearOfferEvaluation()
        OfferStabilizer.signalExternalDismissal()
        com.uberprofit.calculator.util.AppLogger.d(TAG, "🔓 Oferta liberada: $reason")
    }

    /**
     * Records an offer seen by the accessibility path in the single trip state machine and in the
     * private history flow (D1). Without this, a card detected only here never reached the state
     * machine, so its trip completed with `estimated_pay = 0` and `profit_category = 'UNKNOWN'` on
     * the legacy public table.
     *
     * The runtime drops a card the OCR path already published, so the card is pinned and captured
     * once even when both paths see it. HUD/overlay appearance is untouched.
     */
    private fun publishOfferToTripFlow(evaluation: TripEvaluation) {
        ScreenOcrService.notifyOfferDetected(evaluation)
        DriverHistoryRuntimeHolder.current()?.onOfferPublished(evaluation, isUpgrade = false)
    }

    private fun processExtractedOfferText(text: String, sourceBadge: String) {
        if (text.isBlank()) return
        if (text == lastProcessedText && overlayManager.isOfferActive) return
        lastProcessedText = text

        serviceScope.launch(Dispatchers.Default) {
            try {
                if (!ScreenOcrService.isServiceRunning) return@launch
                if (!anchorValidator.isOfferCardPresent(text)) {
                    return@launch
                }
                val costConfig = MainActivity.getCostConfig(this@UberAccessibilityService)
                val safetyGuard = MainActivity.getSafetyGuard(this@UberAccessibilityService)
                val evaluation = calculator.evaluateOfferText(text, costConfig, safetyGuard)
                if (!ScreenOcrService.isServiceRunning) return@launch

                overlayManager.showOfferEvaluation(evaluation, sourceBadge)
                publishOfferToTripFlow(evaluation)
                scheduleOfferClear()

                com.uberprofit.calculator.util.AppLogger.i(
                    "ACCESSIBILITY",
                    "✅ Oferta evaluada ($sourceBadge): Tarifa=$${String.format(java.util.Locale.US, "%.2f", evaluation.offer.pay)}, Dist=${evaluation.offer.totalDistanceKm}km, Dur=${evaluation.offer.totalDurationMinutes}min -> Veredicto=${evaluation.category}"
                )
            } catch (e: IllegalArgumentException) {
                com.uberprofit.calculator.util.AppLogger.w(
                    "ACCESSIBILITY",
                    "⚠️ Fallback ROOT: texto con ancla pero sin métricas completas: ${e.message}"
                )
            }
        }
    }

    private fun eventContainsOfferHint(event: AccessibilityEvent): Boolean {
        for (t in event.text) {
            if (hasOfferKeyword(t.toString())) return true
        }
        event.contentDescription?.let {
            if (hasOfferKeyword(it.toString())) return true
        }
        event.source?.let { src ->
            try {
                src.text?.let { if (hasOfferKeyword(it.toString())) return true }
                src.contentDescription?.let { if (hasOfferKeyword(it.toString())) return true }
            } catch (_: Exception) {}
        }
        return false
    }

    private fun hasOfferKeyword(text: String): Boolean {
        if (text.isBlank()) return false
        val lower = text.lowercase()
        return lower.contains("aceptar") ||
               lower.contains("accept") ||
               lower.contains("toca para aceptar") ||
               lower.contains("me interesa") ||
               lower.contains("interesa") ||
               lower.contains("radar de solicitud") ||
               lower.contains("radar") ||
               lower.contains("solicitud de viaje") ||
               lower.contains("solicitudes de viaje") ||
               lower.contains("nueva solicitud") ||
               lower.contains("nuevo viaje") ||
               lower.contains("nueva oferta") ||
               lower.contains("oferta de viaje") ||
               lower.contains("uberx") ||
               lower.contains("flash") ||
               lower.contains("comfort") ||
               lower.contains("confort") ||
               lower.contains("black") ||
               lower.contains("exclusivo") ||
               lower.contains("exclusiva") ||
               lower.contains("prioritario") ||
               lower.contains("priority") ||
               lower.contains("planet") ||
               lower.contains("green") ||
               lower.contains("rideshare") ||
               (lower.contains("$") && (lower.contains("km") || lower.contains("min")))
    }

    private fun tryDirectStatusUpdate(event: AccessibilityEvent): Boolean {
        val directTexts = ArrayList<String>(8)
        event.text.forEach { if (it.isNotBlank()) directTexts.add(it.toString()) }
        event.contentDescription?.let { if (it.isNotBlank()) directTexts.add(it.toString()) }

        try {
            event.source?.let { source ->
                source.text?.let { if (it.isNotBlank()) directTexts.add(it.toString()) }
                source.contentDescription?.let { if (it.isNotBlank()) directTexts.add(it.toString()) }
                val childLimit = source.childCount.coerceAtMost(6)
                for (i in 0 until childLimit) {
                    val child = source.getChild(i) ?: continue
                    try {
                        child.text?.let { if (it.isNotBlank()) directTexts.add(it.toString()) }
                        child.contentDescription?.let { if (it.isNotBlank()) directTexts.add(it.toString()) }
                    } finally {
                        child.recycle()
                    }
                }
            }
        } catch (e: Exception) {
            // Safe ignore
        }

        if (directTexts.isEmpty()) return false
        val combined = directTexts.joinToString(" ").lowercase()
        if (combined.isBlank()) return false

        // A summary/rating/cash-collection screen still carries the offer keywords, so the
        // completion marker is evaluated first (D1/D4) instead of after the offer fast-path.
        val classification = screenTextClassifier.classify(combined)
        if (classification.isCompletedScreen) {
            recordCompletionDiagnostic("ACCESSIBILITY_EVENT", combined, "pay=${CompletionPayParser.parse(combined)}")
            ScreenOcrService.notifyTripCompletedDetected(actualPay = CompletionPayParser.parse(combined))
            overlayManager.updateStatus(
                status = "🏁 VIAJE COMPLETADO",
                pillColor = OverlayManager.COLOR_GREEN_LIGHT,
                source = "UBER",
                message = "Viaje finalizado"
            )
            return true
        }

        val hasOffer = classification.isOffer || hasOfferKeyword(combined)
        if (hasOffer) {
            if (!overlayManager.isOfferActive) {
                ScreenOcrService.triggerBurstMode(durationMs = 2000L)
            }
            return true
        }

        val isActiveTrip = classification.isActiveTrip
        if (isActiveTrip) {
            ScreenOcrService.notifyInTripDetected()
            overlayManager.updateStatus(
                status = "🚗 EN VIAJE",
                pillColor = OverlayManager.COLOR_PRIMARY_BLUE,
                source = "UBER",
                message = "Viaje en curso con pasajero"
            )
            return true
        }

        if (combined.contains("conectando") || combined.contains("iniciando sesión") || combined.contains("cargando...")) {
            overlayManager.updateStatus(
                status = "🟡 CONECTANDO",
                pillColor = OverlayManager.COLOR_AMBER,
                source = "UBER",
                message = "Conectando a Uber..."
            )
            return true
        }

        if (combined.contains("en pausa") || combined.contains("solicitudes en pausa") || combined.contains("pausar solicitudes")) {
            overlayManager.updateStatus(
                status = "⏸️ EN PAUSA",
                pillColor = OverlayManager.COLOR_AMBER,
                source = "UBER",
                message = "Solicitudes en pausa en Uber."
            )
            return true
        }

        val isOnline = combined.contains("estás conectado") ||
                       combined.contains("estás conectada") ||
                       combined.contains("en línea") ||
                       combined.contains("buscando solicitud") ||
                       combined.contains("buscando viajes") ||
                       combined.contains("encontrar viajes") ||
                       combined.contains("online")

        // Try extracting Uber daily earnings from the online map header without OCR
        tryExtractUberDailyEarnings(combined)

        if (isOnline) {
            ScreenOcrService.notifySearchingDetected()
            ScreenOcrService.setDriverOffline(false)
            if (overlayManager.isOfferActive || ScreenOcrService.getActiveCardBounds() != null) {
                com.uberprofit.calculator.util.AppLogger.i(TAG, "🏁 tryDirectStatusUpdate: 'EN LÍNEA' detectado sin tarjeta -> Limpiando overlay")
                requestImmediateDismiss("Detectado EN LÍNEA en tryDirectStatusUpdate")
            }
            overlayManager.updateStatus(
                status = "🟢 EN LÍNEA",
                pillColor = OverlayManager.COLOR_GREEN_LIGHT,
                source = "UBER",
                message = "Buscando viajes... Monitoreando ofertas."
            )
            return true
        }

        val isOffline = !isOnline && (
            combined.contains("desconectado") ||
            combined.contains("desconectada") ||
            combined.contains("sin conexión") ||
            combined.contains("fuera de línea") ||
            combined.contains("offline") ||
            combined.contains("no es posible conectarse") ||
            combined.contains("estás fuera de línea") ||
            combined.contains("conéctate cuando") ||
            combined.contains("tienes todo listo") ||
            (combined.contains("conéctate") && !combined.contains("conectado")) ||
            (combined.contains("iniciar") && !combined.contains("iniciar viaje") && !combined.contains("iniciar uber"))
        )

        if (isOffline) {
            ScreenOcrService.notifyOfflineDetected()
            ScreenOcrService.setDriverOffline(true)
            overlayManager.updateStatus(
                status = "🔴 DESCONECTADO",
                pillColor = OverlayManager.COLOR_RED,
                source = "UBER",
                message = "Estás fuera de línea en Uber. Conéctate para recibir viajes."
            )
            return true
        }

        return false
    }

    private fun findBestUberTargetNode(event: AccessibilityEvent?): Pair<AccessibilityNodeInfo, String>? {
        val eventPkg = event?.packageName?.toString().orEmpty()
        val activeRoot = rootInActiveWindow
        val isUberForeground = isUberPackage(eventPkg) || isUberPackage(activeRoot?.packageName?.toString().orEmpty())

        // Fast path for foreground Uber: avoid querying all system windows!
        if (isUberForeground && activeRoot != null) {
            var returnedCard: AccessibilityNodeInfo? = null
            try {
                if (isUberPackage(activeRoot.packageName?.toString().orEmpty())) {
                    val card = findOfferCard(activeRoot)
                    if (card != null) {
                        returnedCard = card
                        return card to "PANTALLA"
                    }
                }
            } finally {
                if (returnedCard == null) {
                    try { activeRoot.recycle() } catch (_: Exception) {}
                }
            }
            event?.source?.let { source ->
                if (isUberPackage(source.packageName?.toString().orEmpty())) {
                    val card = findOfferCard(source)
                    if (card != null) return card to "VENTANA UBER"
                }
            }
            // Fall through to windows inspection if activeRoot did not contain the card
        } else {
            try { activeRoot?.recycle() } catch (_: Exception) {}
        }

        // 1. Priority: Floating Overlay Window (Uber widget floating over Google Maps / Waze)
        val now = SystemClock.uptimeMillis()
        if (!isUberForeground && (now - lastWindowsQueryTimestamp < 300L)) {
            return null
        }
        lastWindowsQueryTimestamp = now

        try {
            val screenWindows = windows
            for (window in screenWindows) {
                val root = window.root ?: continue
                var returnedCard: AccessibilityNodeInfo? = null
                try {
                    var pkg = root.packageName?.toString().orEmpty()
                    if (pkg.isEmpty() && root.childCount > 0) {
                        try {
                            pkg = root.getChild(0)?.packageName?.toString().orEmpty()
                        } catch (e: Exception) {
                            // ignore
                        }
                    }
                    val isSystemUi = pkg.contains("systemui")
                    if (isUberPackage(pkg) || isSystemUi) {
                        val card = findOfferCard(root)
                        if (card != null) {
                            returnedCard = card
                            return card to (if (isSystemUi) "NOTIFICACIÓN (BANNER)" else "VENTANA FLOTANTE")
                        }
                    }
                } finally {
                    if (returnedCard == null) {
                        try { root.recycle() } catch (_: Exception) {}
                    }
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Error querying windows: ${e.message}")
        }

        return null
    }

    private fun findOfferCard(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        // Fast-path 0ms: Direct lookup by native Uber Driver View IDs
        val knownIds = listOf(
            "com.ubercab.driver:id/primary_touch_area",
            "com.ubercab.driver:id/driver_offers_job_board_recycler_view",
            "com.ubercab.driver:id/ub__trip_request",
            "com.ubercab.driver:id/ub__action_button",
            "com.ubercab.driver:id/ub__accept_button",
            "primary_touch_area",
            "driver_offers_job_board_recycler_view"
        )
        for (viewId in knownIds) {
            try {
                val nodes = root.findAccessibilityNodeInfosByViewId(viewId)
                if (!nodes.isNullOrEmpty()) {
                    for (node in nodes) {
                        val bounds = Rect()
                        node.getBoundsInScreen(bounds)
                        if (bounds.width() > 180 && bounds.height() > 180) {
                            com.uberprofit.calculator.util.AppLogger.i(TAG, "🎯 Tarjeta de oferta Uber detectada por ID nativo '$viewId' (${bounds.width()}x${bounds.height()}) en 0ms")
                            return node
                        }
                        node.recycle()
                    }
                }
            } catch (_: Exception) {
                // Ignore fallback to full tree traversal
            }
        }

        return searchForOfferMarker(root, depth = 0)
    }

    private fun isMapNode(node: AccessibilityNodeInfo): Boolean {
        val className = node.className?.toString().orEmpty()
        if (className.contains("MapView", ignoreCase = true) ||
            className.contains("TextureView", ignoreCase = true) ||
            className.contains("SurfaceView", ignoreCase = true)) {
            return true
        }
        val viewId = node.viewIdResourceName.orEmpty()
        return viewId.contains("map", ignoreCase = true) || viewId.contains("radar", ignoreCase = true)
    }

    private fun searchForOfferMarker(node: AccessibilityNodeInfo?, depth: Int): AccessibilityNodeInfo? {
        if (node == null || depth > 20) return null
        if (isMapNode(node)) return null

        val text = node.text?.toString()?.lowercase().orEmpty()
        val desc = node.contentDescription?.toString()?.lowercase().orEmpty()

        val isOfferMarker = text.contains("aceptar") || text.contains("accept") || text.contains("toca para aceptar") ||
                            text.contains("me interesa") || text.contains("interesa") ||
                            text.contains("exclusivo") || text.contains("exclusiva") ||
                            text.contains("uberx") || text.contains("priority") || text.contains("flash") ||
                            text.contains("comfort") || text.contains("confort") || text.contains("moto") ||
                            text.contains("black") || text.contains("promo") || text.contains("entrega") ||
                            text.contains("planet") || text.contains("green") || text.contains("rideshare") ||
                            desc.contains("aceptar") || desc.contains("accept") || desc.contains("toca para aceptar") ||
                            desc.contains("me interesa") || desc.contains("interesa") || desc.contains("exclusivo")

        if (isOfferMarker) {
            var card = node
            var parent = node.parent
            var levels = 0
            while (parent != null && levels < 6) {
                if (parent.parent == null) break
                card = parent
                levels++
                // Only stop ascending when card has enough children AND contains trip metrics
                if (card.childCount >= 3 && nodeContainsTripMetrics(card)) {
                    return card
                }
                parent = parent.parent
            }
            if (card != null && nodeContainsTripMetrics(card)) {
                return card
            }
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = searchForOfferMarker(child, depth + 1)
            if (found != null) {
                if (child != found) child.recycle()
                return found
            }
            child.recycle()
        }

        return null
    }

    private fun isUberPackage(pkg: String): Boolean {
        if (pkg == applicationContext.packageName) return false
        return pkg == UBER_DRIVER_PACKAGE ||
               pkg.contains("ubercab") ||
               (pkg.contains("driver") && !pkg.contains("uberprofit"))
    }

    private fun nodeContainsTripMetrics(node: AccessibilityNodeInfo): Boolean {
        val sb = StringBuilder(128)
        val visited = intArrayOf(0)
        extractTextFromNode(node, sb, depth = 0, visitedCount = visited)
        val text = sb.toString().lowercase()
        val hasDistance = text.contains("km") || text.contains("mi")
        val hasDuration = text.contains("min") || text.contains("hora") || text.contains("hour")
        return hasDistance && hasDuration
    }

    private fun extractTextFromNode(
        node: AccessibilityNodeInfo?,
        builder: StringBuilder,
        depth: Int,
        visitedCount: IntArray
    ) {
        if (node == null || depth > MAX_HIERARCHY_DEPTH || visitedCount[0] >= MAX_NODES_TO_VISIT) return
        if (isMapNode(node)) return
        visitedCount[0]++

        val text = node.text?.toString()
        if (!text.isNullOrBlank() && !isIgnoredSystemString(text)) {
            builder.append(text).append(" ")
        }
        val desc = node.contentDescription?.toString()
        if (!desc.isNullOrBlank() && !isIgnoredSystemString(desc)) {
            builder.append(desc).append(" ")
        }

        val childCount = node.childCount
        for (i in 0 until childCount) {
            val child = node.getChild(i) ?: continue
            try {
                extractTextFromNode(child, builder, depth + 1, visitedCount)
            } finally {
                child.recycle()
            }
        }
    }

    private fun isIgnoredSystemString(text: String): Boolean {
        val lower = text.lowercase()
        return lower.contains("mapa de google") ||
               lower.contains("google maps") ||
               lower.contains("términos del servicio") ||
               lower.contains("notificar un error") ||
               lower == "google"
    }

    private fun recordCompletionDiagnostic(source: String, text: String, extra: String? = null) {
        TripLifecycleDiagnostics.record(
            context = applicationContext,
            scope = serviceScope,
            source = source,
            eventType = "COMPLETION_SCREEN",
            screenText = text,
            oldState = ScreenOcrService.currentTripState()?.name,
            isUberForeground = wasUberInForeground,
            extra = extra
        )
    }

    private fun handleNotificationAccessibilityEvent(event: AccessibilityEvent) {
        val eventPkg = event.packageName?.toString().orEmpty()
        // Strict exclusion of own package
        if (eventPkg == applicationContext.packageName) return

        val notification = event.parcelableData as? android.app.Notification
        val builder = StringBuilder()

        // 1. Text from event text list
        event.text.forEach { text ->
            val str = text.toString()
            if (str.isNotBlank() && !isIgnoredSystemString(str)) {
                builder.append(str).append(" · ")
            }
        }

        // 2. Text from notification extras if available
        if (notification != null) {
            val extras = notification.extras
            if (extras != null) {
                val title = extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString().orEmpty()
                val text = extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString().orEmpty()
                val bigText = extras.getCharSequence(android.app.Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
                val subText = extras.getCharSequence(android.app.Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
                if (title.isNotBlank() && !builder.contains(title)) builder.append(title).append(" · ")
                if (text.isNotBlank() && !builder.contains(text)) builder.append(text).append(" · ")
                if (bigText.isNotBlank() && bigText != text) builder.append(bigText).append(" · ")
                if (subText.isNotBlank() && !builder.contains(subText)) builder.append(subText).append(" · ")
            }
        }

        val fullText = builder.toString().trimEnd(' ', '·')
        if (fullText.isBlank()) return

        val lowerText = fullText.lowercase()
        val hasRideTerms = lowerText.contains("solicitud") ||
                           lowerText.contains("viaje") ||
                           lowerText.contains("trip") ||
                           lowerText.contains("oferta") ||
                           lowerText.contains("carrera") ||
                           lowerText.contains("servicio") ||
                           lowerText.contains("uberx") ||
                           lowerText.contains("radar") ||
                           lowerText.contains("delivery")

        val isUberRelated = eventPkg == UBER_DRIVER_PACKAGE ||
                            eventPkg.contains("ubercab") ||
                            (eventPkg.contains("driver") && !eventPkg.contains("uberprofit")) ||
                            fullText.contains("Uber", ignoreCase = true) ||
                            (eventPkg.contains("systemui") && hasRideTerms)

        if (!isUberRelated) return

        com.uberprofit.calculator.util.AppLogger.i("DISPARO_OCR", "⚡ [NOTIFICACIÓN] Interceptada de '$eventPkg': '$fullText'")

        serviceScope.launch(Dispatchers.Default) {
            try {
                if (!ScreenOcrService.isServiceRunning) return@launch
                // If notification has stacked lines (EXTRA_TEXT_LINES), check if the newest line has offer info
                val candidateText = if (notification != null) {
                    val extras = notification.extras
                    val textLines = extras?.getCharSequenceArray(android.app.Notification.EXTRA_TEXT_LINES)
                    if (textLines != null && textLines.isNotEmpty()) {
                        val latestLine = textLines.lastOrNull { !it.isNullOrBlank() }?.toString().orEmpty()
                        if (latestLine.isNotBlank() && (latestLine.contains("$") || latestLine.contains("km", ignoreCase = true))) {
                            latestLine
                        } else {
                            fullText
                        }
                    } else {
                        fullText
                    }
                } else {
                    fullText
                }

                val costConfig = MainActivity.getCostConfig(this@UberAccessibilityService)
                val safetyGuard = MainActivity.getSafetyGuard(this@UberAccessibilityService)
                val evaluation = try {
                    calculator.evaluateOfferText(candidateText, costConfig, safetyGuard)
                } catch (pe: IllegalArgumentException) {
                    if (candidateText != fullText) {
                        calculator.evaluateOfferText(fullText, costConfig, safetyGuard)
                    } else {
                        throw pe
                    }
                }

                overlayManager.showOfferEvaluation(evaluation, "NOTIFICACIÓN (ACC)", autoDismissMs = 12_000L)
                publishOfferToTripFlow(evaluation)
                com.uberprofit.calculator.util.AppLogger.i(
                    "DISPARO_OCR",
                    "🎯 [OFERTA NOTIFICACIÓN] Evaluada directo: Tarifa=$${String.format(java.util.Locale.US, "%.2f", evaluation.offer.pay)} · ${evaluation.offer.totalDistanceKm}km -> ${evaluation.category}"
                )
            } catch (e: IllegalArgumentException) {
                val lower = fullText.lowercase()

                if (screenTextClassifier.classify(fullText).isCompletedScreen) {
                    recordCompletionDiagnostic("NOTIFICATION", fullText, "pay=${CompletionPayParser.parse(fullText)}")
                    ScreenOcrService.notifyTripCompletedDetected(actualPay = CompletionPayParser.parse(fullText))
                    overlayManager.updateStatus(
                        status = "🏁 VIAJE COMPLETADO",
                        pillColor = OverlayManager.COLOR_GREEN_LIGHT,
                        source = "NOTIF (ACC)",
                        message = "Viaje finalizado"
                    )
                    return@launch
                }

                val isOfflineNotif = lower.contains("desconectado") ||
                                     lower.contains("desconectada") ||
                                     lower.contains("sin conexión") ||
                                     lower.contains("fuera de línea") ||
                                     lower.contains("offline")

                val isOnlineNotif = lower.contains("en línea") ||
                                    lower.contains("buscando viajes") ||
                                    lower.contains("conectado") ||
                                    lower.contains("online")

                val isRideRequest = hasRideTerms ||
                                    lower.contains("request") ||
                                    lower.contains("nuevo") ||
                                    lower.contains("orden")

                if (isRideRequest) {
                    com.uberprofit.calculator.util.AppLogger.i("DISPARO_OCR", "🚀 [DISPARO OCR] Notificación de viaje detectada -> Activando ráfaga OCR de 4s")
                    overlayManager.showIncomingNotificationAlert(
                        notificationText = fullText,
                        pendingIntent = notification?.contentIntent
                    )
                    // Burst OCR mode: scans every 300ms for 4 seconds so calculations appear immediately as soon as offer lands
                    ScreenOcrService.triggerBurstMode(durationMs = 4000L)
                } else if (isOfflineNotif) {
                    overlayManager.updateStatus(
                        status = "🔴 DESCONECTADO",
                        pillColor = OverlayManager.COLOR_RED,
                        source = "NOTIF (ACC)",
                        message = fullText
                    )
                } else if (isOnlineNotif) {
                    overlayManager.updateStatus(
                        status = "🟢 EN LÍNEA",
                        pillColor = OverlayManager.COLOR_GREEN_LIGHT,
                        source = "NOTIF (ACC)",
                        message = fullText
                    )
                } else {
                    overlayManager.updateStatus(
                        status = "🔔 AVISO UBER",
                        pillColor = OverlayManager.COLOR_PRIMARY_BLUE,
                        source = "NOTIF (ACC)",
                        message = fullText
                    )
                }
            }
        }
    }

    override fun onInterrupt() {
        clearOfferJob?.cancel()
        overlayManager.setUberForeground(false)
        // Interruption drops the card from screen without passing through the stabilizer, so the
        // segment must be released here too or the next similar card is retained forever (D2).
        releaseOfferOverlay("onInterrupt")
    }

    /** Releases offer/watchdog work when the bot session stops; the service itself stays registered. */
    private fun onSessionStopped() {
        clearOfferJob?.cancel()
        // A new session must re-evaluate the same screen: keeping the previous text would drop
        // the offer as a duplicate until the Uber screen changes.
        lastProcessedText = ""
        wasUberInForeground = false
        releaseOfferOverlay("Sesión detenida")
        overlayManager.setUberForeground(false)
    }

    /** Hides every overlay and asks the system to disable this accessibility service. */
    internal fun shutdownSelf() {
        clearOfferJob?.cancel()
        lastProcessedText = ""
        wasUberInForeground = false
        overlayManager.setUberForeground(false)
        overlayManager.setBotActive(false)
        overlayManager.clearOfferEvaluation()
        overlayManager.detachHud()
        disableSelf()
    }

    override fun onDestroy() {
        super.onDestroy()
        isAccessibilityRunning = false
        if (activeInstance == this) activeInstance = null
        clearOfferJob?.cancel()
        releaseOfferOverlay("onDestroy")
        overlayManager.setUberForeground(false)
        overlayManager.onOverlayHostChanged()
        serviceScope.cancel()
    }

    private fun tryExtractUberDailyEarnings(text: String) {
        val match = UBER_EARNINGS_REGEX.find(text)
        if (match != null) {
            val amountStr = (match.groupValues[1].ifBlank { match.groupValues[2] }).replace(',', '.')
            val amount = amountStr.toDoubleOrNull()
            if (amount != null && amount > 0.0) {
                latestUberDailyEarnings = amount
                latestUberDailyEarningsTimestamp = System.currentTimeMillis()
                try {
                    getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .putFloat(KEY_LATEST_UBER_DAILY_EARNINGS, amount.toFloat())
                        .putLong(KEY_LATEST_UBER_EARNINGS_TIMESTAMP, System.currentTimeMillis())
                        .apply()
                } catch (e: Exception) {
                    // Safe ignore
                }
            }
        }
    }

    private fun tryDismissUberScreenshotWarning(root: AccessibilityNodeInfo?): Boolean {
        if (root == null) return false
        val textSb = StringBuilder()
        val visited = intArrayOf(0)
        extractTextFromNode(root, textSb, depth = 0, visitedCount = visited)
        val fullText = textSb.toString()
        val lower = fullText.lowercase(java.util.Locale.US)

        if ((lower.contains("capturas de pantalla") || lower.contains("información del usuario") || lower.contains("screenshot")) &&
            (lower.contains("desactivación de la cuenta") || lower.contains("guías comunitarias") || lower.contains("términos y condiciones") || lower.contains("terminos y condiciones"))) {
            com.uberprofit.calculator.util.AppLogger.w(TAG, "⚠️ Detectada advertencia de captura de pantalla de Uber -> Auto-pulsando 'Aceptar'")
            val acceptNodes = root.findAccessibilityNodeInfosByText("Aceptar")
            if (!acceptNodes.isNullOrEmpty()) {
                for (btn in acceptNodes) {
                    if (btn.isClickable) {
                        btn.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                        btn.recycle()
                        return true
                    }
                    var p = btn.parent
                    var levels = 0
                    while (p != null && levels < 4) {
                        if (p.isClickable) {
                            p.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                            p.recycle()
                            btn.recycle()
                            return true
                        }
                        val next = p.parent
                        p.recycle()
                        p = next
                        levels++
                    }
                    btn.recycle()
                }
            }
        }
        return false
    }

    private fun isKeyboardVisible(): Boolean {
        return try {
            val screenWindows = windows ?: return false
            for (window in screenWindows) {
                if (window.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                    val rect = Rect()
                    window.getBoundsInScreen(rect)
                    if (rect.height() > 100 && rect.width() > 0) {
                        return true
                    }
                }
            }
            false
        } catch (e: Exception) {
            false
        }
    }

    companion object {
        const val TAG = "UberAccessibility"
        const val UBER_DRIVER_PACKAGE = "com.ubercab.driver"

        @Volatile
        var isAccessibilityRunning: Boolean = false
            internal set

        @Volatile
        var activeInstance: UberAccessibilityService? = null
            internal set

        /**
         * Context used to add trusted TYPE_ACCESSIBILITY_OVERLAY windows while the service is
         * running. Trusted accessibility overlays stay touchable over apps that hide or block
         * non-system application overlays (for example Uber's offer screen).
         */
        fun overlayHostContext(): Context? = activeInstance

        /** Stops monitoring work when the bot is deactivated, keeping the permission registered. */
        fun onSessionStopped() {
            activeInstance?.onSessionStopped()
        }

        /** Full shutdown used by "Cerrar todo": stops events, removes the HUD and disables the service. */
        fun shutdown() {
            activeInstance?.shutdownSelf()
        }

        fun requestCardWatchdog() {
            activeInstance?.startCardWatchdog()
        }

        fun requestImmediateDismiss(reason: String = "Llamada externa") {
            com.uberprofit.calculator.util.AppLogger.d(TAG, "requestImmediateDismiss: $reason")
            activeInstance?.let { service ->
                service.clearOfferJob?.cancel()
                service.releaseOfferOverlay("requestImmediateDismiss: $reason")
            }
        }

        @Volatile
        var latestUberDailyEarnings: Double? = null
            internal set

        @Volatile
        var latestUberDailyEarningsTimestamp: Long = 0L
            internal set

        const val KEY_LATEST_UBER_DAILY_EARNINGS = "latest_uber_daily_earnings"
        const val KEY_LATEST_UBER_EARNINGS_TIMESTAMP = "latest_uber_earnings_timestamp"

        private val UBER_EARNINGS_REGEX = Regex(
            """(?:(?:hoy|ganancias)[\s:]*\$?([0-9]+(?:[.,][0-9]{2}))|\$([0-9]+(?:[.,][0-9]{2}))\s+(?:hoy|ganancias))""",
            RegexOption.IGNORE_CASE
        )

        private const val MIN_EVENT_INTERVAL_MS = 250L // Maximum ~4 non-priority inspections per second; priority events stay 0ms
        private const val MAX_HIERARCHY_DEPTH = 35     // Deep inspection for Compose & BottomSheet views
        private const val MAX_NODES_TO_VISIT = 450     // Expanded node cap to ensure full offer card is read
        private const val DISMISS_GRACE_PERIOD_MS = 10_000L
    }
}
