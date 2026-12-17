package com.uberprofit.calculator.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.uberprofit.calculator.BuildConfig
import com.uberprofit.calculator.data.remote.DriverHistoryRuntimeHolder
import com.uberprofit.calculator.data.remote.SupabaseClient
import com.uberprofit.calculator.data.remote.SupabaseConfig
import com.uberprofit.calculator.data.remote.SupabaseCompletedTripPayload
import com.uberprofit.calculator.data.TripDayCountStore
import com.uberprofit.calculator.data.remote.TripRatingSync
import com.uberprofit.calculator.data.remote.TripLifecycleDiagnostics
import com.uberprofit.calculator.domain.CompletedTripRecord
import com.uberprofit.calculator.domain.CompletionPayParser
import com.uberprofit.calculator.domain.OfferCardAnchorValidator
import com.uberprofit.calculator.domain.OfferStabilizer
import com.uberprofit.calculator.domain.StabilizationResult
import com.uberprofit.calculator.domain.TripEvaluation
import com.uberprofit.calculator.domain.TripProfitabilityCalculator
import com.uberprofit.calculator.domain.UberDriverState
import com.uberprofit.calculator.domain.UberTripStateMachine
import com.uberprofit.calculator.ui.MainActivity
import com.uberprofit.calculator.ui.OverlayManager
import com.uberprofit.calculator.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.text.SimpleDateFormat
import java.util.UUID
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

import com.google.mlkit.vision.text.TextRecognizer

class ScreenOcrService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var textRecognizer: TextRecognizer? = null
    private val calculator = TripProfitabilityCalculator()
    private val anchorValidator = OfferCardAnchorValidator()
    private val screenTextClassifier = OcrScreenClassifier(anchorValidator)
    private val roiCalculator = ScreenRoiCalculator()
    @Volatile
    private var lastUsedCropRatio: Float = ScreenRoiCalculator.DEFAULT_TOP_CROP_RATIO
    private lateinit var overlayManager: OverlayManager

    private val serviceScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var backgroundThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null

    @Volatile
    private var isProcessingFrame = false
    private var frameProcessingStartTime = 0L
    private var ocrWatchdogJob: Job? = null
    private var lastScanTimestamp = 0L
    private val throttlePolicy = OcrThrottlePolicy(
        scanIntervalMs = SCAN_INTERVAL_IDLE_MS,
        activeOfferScanIntervalMs = SCAN_INTERVAL_ACTIVE_OFFER_MS,
        inTripScanIntervalMs = SCAN_INTERVAL_IN_TRIP_MS,
        burstScanIntervalMs = SCAN_INTERVAL_BURST_MS,
        backgroundScanIntervalMs = SCAN_INTERVAL_BACKGROUND_MS
    )
    private var lastProcessedText = ""
    private var lastProcessedWasOffer = false
    private var lastNonOfferLogSignature = ""
    private var clearOfferJob: Job? = null
    private val offerStabilizer = OfferStabilizer(offerWindowMs = 12_000L)
    private val screenshotCaptureLock = Any()
    private val pendingScreenshotCallbacks = ArrayList<(ByteArray?) -> Unit>()
    @Volatile
    private var pendingScreenshotCallbackCount = 0

    private val stateMachine = UberTripStateMachine(
        onStateChanged = { oldState, newState ->
            throttlePolicy.isInTrip = (newState == UberDriverState.IN_TRIP)
            AppLogger.i(TAG, "🔄 Estado del conductor: $oldState -> $newState")
            TripLifecycleDiagnostics.record(
                context = applicationContext,
                scope = serviceScope,
                source = "STATE_MACHINE",
                eventType = "STATE_TRANSITION",
                screenText = ScreenOcrService.latestOcrText,
                oldState = oldState.name,
                newState = newState.name,
                isUberForeground = throttlePolicy.isUberForeground
            )
        },
        onTripCompleted = { record ->
            throttlePolicy.isInTrip = false
            TripLifecycleDiagnostics.record(
                context = applicationContext,
                scope = serviceScope,
                source = "STATE_MACHINE",
                eventType = "TRIP_COMPLETED",
                screenText = ScreenOcrService.latestOcrText,
                oldState = "IN_TRIP_OR_OFFER",
                newState = "TRIP_COMPLETED",
                isUberForeground = throttlePolicy.isUberForeground,
                extra = String.format(
                    java.util.Locale.US,
                    "est=%.2f actual=%.2f estKm=%.2f estMin=%d durMin=%d cat=%s",
                    record.estimatedPay,
                    record.actualPay,
                    record.estimatedDistanceKm,
                    record.estimatedDurationMin,
                    record.actualDurationMin,
                    record.profitCategory
                )
            )
            // Exclusive destination selection (spec S2/S5). One synchronous claim decides
            // where this trip belongs before anything is dispatched: a completion bound to
            // a signed-in private origin goes only to that owner's private queue, even
            // offline, signed out/switched or when the private write itself fails. Only a
            // genuinely legacy/guest completion keeps the pre-existing public analytics
            // write. There is no fallback and no dual write in either direction.
            val runtime = DriverHistoryRuntimeHolder.current()
            if (runtime == null) {
                // Private history is not available in this process, so no private flow can
                // be in flight: keep the previous public behaviour unchanged.
                syncCompletedTripToSupabase(record)
            } else {
                runtime.onTripCompleted(record) { syncCompletedTripToSupabase(record) }
            }
            val tripCountToday = TripDayCountStore.incrementAndGet(applicationContext)
            overlayManager.showTripRating(record, tripCountToday) { rating ->
                TripRatingSync.submitAndFlush(applicationContext, record, rating, serviceScope)
            }
        }
    )

    private var screenWidth = 1080
    private var screenHeight = 2400
    private var screenDensity = 400
    private var captureWidth = 720
    private var captureHeight = 1600
    private var captureDensity = 266

    // Pre-allocated reusable buffer to eliminate GC allocations on every frame
    private var rawBufferBitmap: Bitmap? = null
    @Volatile
    private var lastEffectiveRoi: ScreenRoi? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        overlayManager = OverlayManager.getInstance(this)

        // Lower-priority worker so frame draining/OCR never competes with the foreground UI.
        backgroundThread = HandlerThread("ScreenOcrWorker", android.os.Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
        backgroundHandler = Handler(backgroundThread!!.looper)

        val metrics = resources.displayMetrics
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        screenDensity = metrics.densityDpi

        // Optimize resolution for OCR: max 720 horizontal pixels to eliminate CPU overheating, save RAM and battery
        val scale = if (screenWidth > 720) 720f / screenWidth else 1.0f
        captureWidth = (screenWidth * scale).toInt()
        captureHeight = (screenHeight * scale).toInt()
        captureDensity = (screenDensity * scale).toInt()

        createNotificationChannel()

        try {
            textRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        } catch (e: Throwable) {
            AppLogger.e(TAG, "Error inicializando TextRecognizer: ${e.message}")
        }

        AppLogger.i(TAG, "ScreenOcrService iniciado (${captureWidth}x${captureHeight} @ ${captureDensity}dpi)")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            return if (isServiceRunning && mediaProjection != null) START_STICKY else START_NOT_STICKY
        }

        val action = intent.action
        if (action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            startInForeground()
        } catch (t: Throwable) {
            AppLogger.e(TAG, "Error iniciando servicio en primer plano: ${t.message}")
            stopSelf()
            return START_NOT_STICKY
        }

        val resultCode = pendingResultCode
        val resultData = pendingResultData
        // Consume tokens immediately (one-time rule)
        pendingResultCode = null
        pendingResultData = null

        val isTokenValid = ScreenCaptureTokenValidator.isValid(resultCode, resultData != null)

        if (isTokenValid && resultData != null && resultCode != null) {
            try {
                initMediaProjection(resultCode, resultData)
                isServiceRunning = true
                overlayManager.setBotActive(true)
                throttlePolicy.requestImmediate()
                AppLogger.i(TAG, "Lector OCR de Pantalla activado y vinculado a MediaProjection ✅")
                overlayManager.ensureHudAttached()
                overlayManager.updateStatus(
                    status = "🟢 OCR ACTIVO",
                    pillColor = OverlayManager.COLOR_GREEN_LIGHT,
                    source = "OCR",
                    message = "Lector OCR de pantalla activo e inmune a bloqueos"
                )
            } catch (t: Throwable) {
                AppLogger.e(TAG, "Error iniciando MediaProjection / OCR: ${t.javaClass.simpleName} - ${t.message}")
                Log.e(TAG, "Error iniciando MediaProjection", t)
                isServiceRunning = false
                stopSelf()
                return START_NOT_STICKY
            }
        } else if (mediaProjection == null) {
            AppLogger.e(TAG, "Faltan resultCode ($resultCode) o resultData ($resultData) válidos para iniciar MediaProjection")
            stopSelf()
            return START_NOT_STICKY
        }

        return START_STICKY
    }

    private fun startInForeground() {
        val notificationIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, notificationIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Danub · Monitor Activo")
            .setContentText("Monitoreando ofertas de viajes en pantalla en tiempo real")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun initMediaProjection(resultCode: Int, resultData: Intent) {
        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjection = projectionManager.getMediaProjection(resultCode, resultData)

        if (mediaProjection == null) {
            AppLogger.e(TAG, "No se pudo obtener MediaProjection de Android")
            stopSelf()
            return
        }

        mediaProjection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                AppLogger.w(TAG, "MediaProjection detenido por el sistema")
                isServiceRunning = false
                stopSelf()
            }
        }, Handler(Looper.getMainLooper()))

        imageReader = ImageReader.newInstance(
            captureWidth,
            captureHeight,
            PixelFormat.RGBA_8888,
            2
        )

        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "UberScreenCapture",
            captureWidth,
            captureHeight,
            captureDensity,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            backgroundHandler
        )

        // Sample/drain the ImageReader on a 150ms tick instead of every mirrored frame (~60fps),
        // keeping recent frames available while avoiding per-frame acquire/close work.
        backgroundHandler?.removeCallbacks(framePollRunnable)
        backgroundHandler?.postDelayed(framePollRunnable, FRAME_POLL_INTERVAL_MS)

        ocrWatchdogJob?.cancel()
        ocrWatchdogJob = serviceScope.launch {
            while (isServiceRunning) {
                delay(4000L)
                val now = SystemClock.uptimeMillis()
                // Only recover from stuck frames, do NOT force idle scans
                if (isProcessingFrame && (now - frameProcessingStartTime > 3500L)) {
                    AppLogger.w(TAG, "Watchdog OCR: liberando frame trabado tras ${now - frameProcessingStartTime}ms")
                    isProcessingFrame = false
                    frameProcessingStartTime = 0L
                }
            }
        }
    }

    private var totalFramesScanned: Long = 0L

    private val framePollRunnable = object : Runnable {
        override fun run() {
            if (!isServiceRunning) return
            val handler = backgroundHandler ?: return
            try {
                imageReader?.let { handleIncomingImage(it) }
            } finally {
                if (isServiceRunning) {
                    handler.postDelayed(this, FRAME_POLL_INTERVAL_MS)
                }
            }
        }
    }

    private fun handleIncomingImage(reader: ImageReader) {
        val now = SystemClock.uptimeMillis()

        // Watchdog: If frame processing has been stuck for > 4000ms, force release lock
        if (isProcessingFrame) {
            if (now - frameProcessingStartTime > 4000L) {
                AppLogger.w(TAG, "⚠️ Watchdog OCR: Frame anterior trabado por más de 4s. Forzando liberación.")
                isProcessingFrame = false
                frameProcessingStartTime = 0L
            } else {
                try { reader.acquireLatestImage()?.close() } catch (_: Exception) {}
                return
            }
        }

        val hasPendingScreenshot = hasPendingScreenshotCallbacks()
        val isImmediate = throttlePolicy.isImmediateRequested || hasPendingScreenshot
        throttlePolicy.isAccessibilityActive = UberAccessibilityService.isAccessibilityRunning

        // Fast evaluate without acquiring heavy JNI buffers if throttled
        val policyShouldScan = throttlePolicy.shouldProcess(
            currentTimeMs = now,
            lastScanTimeMs = lastScanTimestamp,
            isProcessing = isProcessingFrame
        )
        val shouldScan = hasPendingScreenshot || policyShouldScan

        if (!shouldScan) {
            try { reader.acquireLatestImage()?.close() } catch (_: Exception) {}
            return
        }

        val image = try {
            reader.acquireLatestImage()
        } catch (e: Exception) {
            null
        }
        if (image == null) {
            // No queued frame right now; keep the capture request pending so the next frame
            // emitted by MediaProjection delivers a fresh screenshot.
            return
        }

        isProcessingFrame = true
        frameProcessingStartTime = now
        lastScanTimestamp = now

        try {
            val captureCallbacks = drainPendingScreenshotCallbacks()
            if (captureCallbacks.isNotEmpty()) {
                var bytes: ByteArray? = latestScreenshotJpeg
                try {
                    val full = imageToBitmap(image, cropToOfferRoi = false)
                    if (full != null) {
                        try {
                            val out = java.io.ByteArrayOutputStream()
                            full.compress(Bitmap.CompressFormat.JPEG, 70, out)
                            bytes = out.toByteArray()
                            latestScreenshotJpeg = bytes
                        } finally {
                            full.recycle()
                        }
                    }
                } catch (_: Throwable) {
                    // Fall back to the previous screenshot when the frame cannot be encoded.
                }
                captureCallbacks.forEach { callback ->
                    try { callback(bytes) } catch (_: Throwable) {}
                }
            }

            val bitmap = imageToBitmap(image)
            image.close()

            if (bitmap == null) {
                isProcessingFrame = false
                frameProcessingStartTime = 0L
                return
            }

            val recognizer = textRecognizer
            if (recognizer == null) {
                bitmap.recycle()
                isProcessingFrame = false
                frameProcessingStartTime = 0L
                return
            }

            val inputImage = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(inputImage)
                .addOnSuccessListener { visionText ->
                    totalFramesScanned++

                    // Exclude Danub's own overlay rectangles (floating bubble + card pills) and sort
                    // lines vertically by geometric top coordinate.
                    val exclusionRects = overlayManager.getOcrExclusionRects()
                    val isInsideUber = throttlePolicy.isUberForeground
                    val roiTop = (captureHeight * lastUsedCropRatio).toInt()
                    val scaleToScreen = screenWidth.toFloat() / captureWidth.toFloat()

                    val cleanLines = ArrayList<com.google.mlkit.vision.text.Text.Line>()
                    for (block in visionText.textBlocks) {
                        for (line in block.lines) {
                            val box = line.boundingBox
                            if (box != null && exclusionRects.isNotEmpty()) {
                                val screenBox = OcrOverlayExclusionFilter.toScreenBounds(
                                    left = box.left,
                                    top = box.top,
                                    right = box.right,
                                    bottom = box.bottom,
                                    roiTopPx = roiTop,
                                    scaleToScreen = scaleToScreen
                                )
                                if (exclusionRects.any { OcrOverlayExclusionFilter.intersects(screenBox, it) }) continue
                            }
                            cleanLines.add(line)
                        }
                    }

                    // Sort lines top-to-bottom so card reading order is 100% consistent and deterministic
                    if (cleanLines.size > 1) {
                        cleanLines.sortBy { it.boundingBox?.top ?: 0 }
                    }

                    val fullText = cleanLines.joinToString("\n") { it.text }.trim()

                    // Identify the true card lines (from fare/type to action button)
                    if (cleanLines.isNotEmpty() && screenTextClassifier.isOfferCardText(fullText)) {
                        // Card lines are located in the lower area if inside Uber, or anywhere if in Maps/Waze overlay
                        val candidateLines = if (isInsideUber) {
                            cleanLines.filter { line ->
                                val b = line.boundingBox ?: return@filter false
                                val screenTop = (b.top + roiTop) * scaleToScreen
                                screenTop >= (screenHeight * 0.25f)
                            }
                        } else {
                            cleanLines
                        }

                        // Anchor to the first vehicle/fare header line and stop at the action button,
                        // dropping map labels/POIs above and below the offer card.
                        val lineRange = OfferCardLinePolicy.cardLineRange(candidateLines.map { it.text.trim() })
                        val cardLines = if (lineRange != null) {
                            candidateLines.subList(lineRange.first, lineRange.last + 1)
                        } else {
                            emptyList()
                        }

                        if (cardLines.isNotEmpty()) {
                            var minL = Int.MAX_VALUE
                            var minT = Int.MAX_VALUE
                            var maxR = Int.MIN_VALUE
                            var maxB = Int.MIN_VALUE

                            for (line in cardLines) {
                                val b = line.boundingBox ?: continue
                                if (b.left < minL) minL = b.left
                                if (b.top < minT) minT = b.top
                                if (b.right > maxR) maxR = b.right
                                if (b.bottom > maxB) maxB = b.bottom
                            }

                            if (minL < maxR && minT < maxB) {
                                val cardTextTopScreen = ((minT + roiTop) * scaleToScreen).toInt().coerceIn(0, screenHeight)
                                val cardTextBottomScreen = ((maxB + roiTop) * scaleToScreen).toInt().coerceIn(0, screenHeight)
                                val bounds = OcrCardBoundsPolicy.resolveBounds(
                                    cardTextTopScreen = cardTextTopScreen,
                                    cardTextBottomScreen = cardTextBottomScreen,
                                    screenWidth = screenWidth,
                                    screenHeight = screenHeight,
                                    density = resources.displayMetrics.density
                                )

                                if (bounds.height > 200) {
                                    updateActiveCardBounds(
                                        Rect(bounds.left, bounds.top, bounds.right, bounds.bottom),
                                        isAuthoritative = false
                                    )
                                }
                            }
                        }
                    }

                    latestOcrText = fullText

                    // Trigger any pending on-demand test callback
                    val callback = onScanResultCallback
                    onScanResultCallback = null
                    callback?.invoke(fullText)

                    if (fullText.isNotBlank()) {
                        // Diagnostic log: first frame, immediate/manual test, or every 6th periodic frame
                        if (totalFramesScanned == 1L || isImmediate || totalFramesScanned % 6L == 0L) {
                            val preview = if (fullText.length > 70) {
                                fullText.take(70).replace("\n", " ") + "..."
                            } else {
                                fullText.replace("\n", " ")
                            }
                            AppLogger.i(TAG, "📸 OCR Frame #$totalFramesScanned: ${fullText.length} caracteres leídos: '$preview'")
                        }

                        analyzeScreenText(fullText)
                    } else if (totalFramesScanned == 1L || isImmediate) {
                        AppLogger.i(TAG, "📸 OCR Frame #$totalFramesScanned: Pantalla limpia (sin texto detectable)")
                    }
                }
                .addOnFailureListener { e ->
                    Log.e(TAG, "Error en reconocimiento de texto OCR: ${e.message}")
                    AppLogger.e(TAG, "Error en reconocimiento OCR: ${e.message}")
                }
                .addOnCompleteListener {
                    bitmap.recycle()
                    isProcessingFrame = false
                    frameProcessingStartTime = 0L
                }
        } catch (t: Throwable) {
            Log.e(TAG, "Error procesando frame de pantalla: ${t.message}")
            AppLogger.e(TAG, "Error procesando frame: ${t.message}")
            try { image.close() } catch (_: Throwable) {}
            isProcessingFrame = false
            frameProcessingStartTime = 0L
        }
    }

    private fun hasPendingScreenshotCallbacks(): Boolean = pendingScreenshotCallbackCount > 0

    private fun drainPendingScreenshotCallbacks(): List<(ByteArray?) -> Unit> =
        synchronized(screenshotCaptureLock) {
            if (pendingScreenshotCallbacks.isEmpty()) emptyList()
            else ArrayList(pendingScreenshotCallbacks).also {
                pendingScreenshotCallbacks.clear()
                pendingScreenshotCallbackCount = 0
            }
        }

    private fun deliverPendingScreenshotFallback() {
        val callbacks = drainPendingScreenshotCallbacks()
        val bytes = latestScreenshotJpeg
        callbacks.forEach { callback ->
            try { callback(bytes) } catch (_: Throwable) {}
        }
    }

    private fun enqueueScreenshotCapture(callback: (ByteArray?) -> Unit) {
        val delivered = java.util.concurrent.atomic.AtomicBoolean(false)
        val once = { bytes: ByteArray? ->
            if (delivered.compareAndSet(false, true)) {
                if (bytes != null) latestScreenshotJpeg = bytes
                callback(bytes)
            }
        }
        synchronized(screenshotCaptureLock) {
            pendingScreenshotCallbacks.add(once)
            pendingScreenshotCallbackCount = pendingScreenshotCallbacks.size
        }
        throttlePolicy.requestImmediate()
        val handler = backgroundHandler
        if (handler == null || imageReader == null) {
            deliverPendingScreenshotFallback()
            return
        }
        val posted = try {
            handler.post {
                imageReader?.let { reader -> handleIncomingImage(reader) }
            }
        } catch (_: Throwable) {
            false
        }
        if (!posted) deliverPendingScreenshotFallback()
    }

    private fun imageToBitmap(image: Image, cropToOfferRoi: Boolean = true): Bitmap? {
        return try {
            val planes = image.planes
            if (planes.isEmpty()) return null

            val buffer = planes[0].buffer
            val pixelStride = planes[0].pixelStride
            val rowStride = planes[0].rowStride
            val rowPadding = rowStride - pixelStride * captureWidth
            val targetWidth = captureWidth + rowPadding / pixelStride

            // Allocate or reuse single cached buffer to eliminate memory churn
            var cached = rawBufferBitmap
            if (cached == null || cached.isRecycled || cached.width != targetWidth || cached.height != captureHeight) {
                cached?.recycle()
                cached = Bitmap.createBitmap(targetWidth, captureHeight, Bitmap.Config.ARGB_8888)
                rawBufferBitmap = cached
            }

            buffer.rewind()
            cached.copyPixelsFromBuffer(buffer)

            if (!cropToOfferRoi) {
                return Bitmap.createBitmap(cached, 0, 0, captureWidth, captureHeight)
            }

            val isInsideUber = throttlePolicy.isUberForeground
            val effectiveCropRatio = if (isInsideUber && !throttlePolicy.isInTrip) ScreenRoiCalculator.DEFAULT_TOP_CROP_RATIO else 0.04f
            lastUsedCropRatio = effectiveCropRatio

            val roi = roiCalculator.calculateOfferCardRoi(captureWidth, captureHeight, customCropRatio = effectiveCropRatio)
            if (roi.height > 0 && roi.top >= 0 && roi.width > 0 && (roi.top + roi.height <= captureHeight) && (roi.left + roi.width <= targetWidth)) {
                Bitmap.createBitmap(cached, roi.left, roi.top, roi.width, roi.height)
            } else {
                Bitmap.createBitmap(cached, 0, 0, captureWidth, captureHeight)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Error creando Bitmap desde Image: ${t.message}")
            null
        }
    }

    private fun analyzeScreenText(text: String) {
        if (text == lastProcessedText) {
            if (overlayManager.isOfferActive) return
            if (!lastProcessedWasOffer) return
        }

        serviceScope.launch(Dispatchers.Default) {
            try {
                val classification = screenTextClassifier.classify(
                    text,
                    isUberForeground = throttlePolicy.isUberForeground
                )
                if (!classification.isOffer) {
                    handleNonOfferScreen(text, classification)
                    return@launch
                }
                lastProcessedWasOffer = true
                val costConfig = MainActivity.getCostConfig(this@ScreenOcrService)
                val safetyGuard = MainActivity.getSafetyGuard(this@ScreenOcrService)
                val rawEvaluation = calculator.evaluateOfferText(text, costConfig, safetyGuard)

                // Pass through OfferStabilizer for multi-frame consensus & anti-flicker
                val now = SystemClock.uptimeMillis()
                val stabilization = offerStabilizer.process(rawEvaluation, now)

                when (stabilization) {
                    is StabilizationResult.Publish -> {
                        lastProcessedText = text
                        val evaluation = stabilization.evaluation
                        clearOfferJob?.cancel()
                        throttlePolicy.isOfferActive = true
                        stateMachine.onOfferDetected(evaluation)
                        val isNotif = anchorValidator.isNotificationOffer(text) || !throttlePolicy.isUberForeground
                        val sourceBadge = if (isNotif) "OCR (NOTIF)" else "OCR"
                        val autoDismiss = if (isNotif) 12_000L else null
                        overlayManager.showOfferEvaluation(evaluation, sourceBadge, autoDismissMs = autoDismiss)

                        val actionStr = if (stabilization.isUpgrade) "Mejora de datos" else "Nueva oferta"
                        AppLogger.i(
                            TAG,
                            "✅ Oferta estabilizada ($actionStr): Tarifa=$${String.format(java.util.Locale.US, "%.2f", evaluation.offer.pay)}, Dist=${evaluation.offer.totalDistanceKm}km, Dur=${evaluation.offer.totalDurationMinutes}min -> Veredicto=${evaluation.category}"
                        )
                        AppLogger.i(
                            "DISPARO_OCR",
                            "🎯 [OFERTA OCR DETECTADA] Tarifa=$${String.format(java.util.Locale.US, "%.2f", evaluation.offer.pay)} · ${evaluation.offer.totalDistanceKm}km -> ${evaluation.category}"
                        )
                        // Private history capture of the new card (spec S2/S5). Only a
                        // genuinely new stable card is captured - an upgrade frame of the
                        // same card must not duplicate it or reopen the trip's owner - and
                        // the owner is snapshotted here, in this frame, not when the
                        // background write runs. HUD and events above are untouched.
                        DriverHistoryRuntimeHolder.current()
                            ?.onOfferPublished(evaluation, stabilization.isUpgrade)
                    }
                    is StabilizationResult.Retain -> {
                        lastProcessedText = text
                        // Keep HUD stable with current best reading, do not flicker!
                        clearOfferJob?.cancel()
                        throttlePolicy.isOfferActive = true
                        if (!overlayManager.isOfferActive) {
                            // The overlay auto-dismissed (or was dismissed externally) while the
                            // same offer card is still visible: republish it instead of staying hidden.
                            val isNotif = anchorValidator.isNotificationOffer(text) || !throttlePolicy.isUberForeground
                            overlayManager.showOfferEvaluation(
                                stabilization.currentEvaluation,
                                if (isNotif) "OCR (NOTIF)" else "OCR",
                                autoDismissMs = if (isNotif) 12_000L else null
                            )
                        }
                    }
                    is StabilizationResult.Discrepancy -> {
                        // Reset lastProcessedText so confirming frame with identical text is not dropped!
                        lastProcessedText = ""
                        AppLogger.w(
                            TAG,
                            "⚠️ Discrepancia OCR en misma tarjeta: actual=$${stabilization.current.offer.pay}, candidata=$${stabilization.candidate.offer.pay}. Esperando confirmación..."
                        )
                        // No more automatic telemetry: a conflicting double reading is not a driver
                        // report. The stabilizer keeps protecting the HUD; nothing is filed to Supabase.
                    }
                }
            } catch (e: IllegalArgumentException) {
                // Anchored as a card but its numbers could not be parsed: classify the screen.
                val snippet = if (text.length > 100) text.take(100) + "..." else text
                AppLogger.w(TAG, "Tarjeta de oferta sin números interpretables: '$snippet'")
                handleNonOfferScreen(
                    text,
                    screenTextClassifier.classify(text, isUberForeground = throttlePolicy.isUberForeground)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLogger.e(TAG, "Error seguro procesando texto OCR de pantalla: ${e.message}")
            }
        }
    }

    /**
     * Non-offer screen path: records the frame and classifies the screen for the trip state machine
     * and the HUD. A frame lands here either because it has no offer card anchor or because the
     * anchored card numbers could not be parsed.
     */
    private fun handleNonOfferScreen(text: String, classification: OcrScreenClassification) {
        lastProcessedText = text
        lastProcessedWasOffer = false
        val logSignature = classification.statusDescription
        if (logSignature != lastNonOfferLogSignature) {
            lastNonOfferLogSignature = logSignature
            AppLogger.i(
                "DISPARO_OCR",
                "🔍 [OCR PANTALLA] Sin tarjeta de oferta. Estado: '${classification.statusDescription}'"
            )
        }

        val isUberScreen = throttlePolicy.isUberForeground
        val stateBefore = stateMachine.snapshotState()
        if (classification.isCompletedScreen) {
            TripLifecycleDiagnostics.record(
                context = applicationContext,
                scope = serviceScope,
                source = "OCR",
                eventType = "COMPLETION_SCREEN",
                screenText = text,
                oldState = stateBefore.name,
                isUberForeground = isUberScreen,
                extra = "completed=${isUberScreen} pay=${CompletionPayParser.parse(text)}"
            )
        } else if (
            stateBefore == UberDriverState.IN_TRIP &&
            !classification.isActiveTrip &&
            !classification.isOnline &&
            !classification.isOffline &&
            !classification.hasTripMarker
        ) {
            TripLifecycleDiagnostics.record(
                context = applicationContext,
                scope = serviceScope,
                source = "OCR",
                eventType = "IN_TRIP_UNKNOWN_SCREEN",
                screenText = text,
                oldState = stateBefore.name,
                isUberForeground = isUberScreen,
                extra = classification.statusDescription
            )
        }
        if (classification.isCompletedScreen) {
            // A summary/rating screen completes the trip only when Uber is the foreground app.
            // Other apps, installers or notifications must never end the active trip or open
            // the rating overlay.
            if (isUberScreen) {
                stateMachine.onTripCompletedDetected(actualPay = CompletionPayParser.parse(text))
            }
        } else if (classification.hasTripMarker) {
            val snippet = if (text.length > 100) text.take(100) + "..." else text
            AppLogger.w(TAG, "Posible oferta en pantalla leída por OCR sin números completos: '$snippet'")
        } else {
            // Only Uber's own screen text may drive the trip state machine.
            if (isUberScreen) {
                if (classification.isActiveTrip) {
                    stateMachine.onInTripDetected()
                } else if (classification.isOffline) {
                    stateMachine.onOfflineDetected()
                } else if (classification.isOnline) {
                    stateMachine.onSearchingDetected()
                }
            }

            if (!UberAccessibilityService.isAccessibilityRunning && isUberScreen) {
                if (classification.isActiveTrip) {
                    overlayManager.updateStatus(
                        status = "🚗 EN VIAJE",
                        pillColor = OverlayManager.COLOR_PRIMARY_BLUE,
                        source = "OCR",
                        message = "Viaje en curso con pasajero"
                    )
                } else if (classification.isConnecting) {
                    overlayManager.updateStatus(
                        status = "🟡 CONECTANDO",
                        pillColor = OverlayManager.COLOR_AMBER,
                        source = "OCR",
                        message = "Conectando a Uber..."
                    )
                } else if (classification.isOffline) {
                    overlayManager.updateStatus(
                        status = "🔴 DESCONECTADO",
                        pillColor = OverlayManager.COLOR_RED,
                        source = "OCR",
                        message = "Estás fuera de línea en Uber. Conéctate para recibir viajes."
                    )
                } else if (classification.isOnline) {
                    overlayManager.updateStatus(
                        status = "🟢 EN LÍNEA",
                        pillColor = OverlayManager.COLOR_GREEN_LIGHT,
                        source = "OCR",
                        message = "Buscando viajes... Monitoreando ofertas."
                    )
                }
            }
        }

        scheduleOfferClear()
        val stateAfter = stateMachine.snapshotState()
        if (stateBefore != stateAfter) {
            TripLifecycleDiagnostics.record(
                context = applicationContext,
                scope = serviceScope,
                source = "OCR",
                eventType = "STATE_SCREEN",
                screenText = text,
                oldState = stateBefore.name,
                newState = stateAfter.name,
                isUberForeground = isUberScreen,
                extra = classification.statusDescription
            )
        }
    }

    private fun scheduleOfferClear() {
        if (throttlePolicy.isOfferActive && clearOfferJob?.isActive != true) {
            clearOfferJob = serviceScope.launch {
                delay(DISMISS_GRACE_PERIOD_MS)
                overlayManager.clearOfferEvaluation()
                lastProcessedText = ""
                throttlePolicy.isOfferActive = false
                offerStabilizer.clear()
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Lector OCR Danub",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Notificación persistente para el lector OCR de ofertas de viajes"
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        isServiceRunning = false
        overlayManager.setBotActive(false)
        UberAccessibilityService.onSessionStopped()
        clearOfferJob?.cancel()
        ocrWatchdogJob?.cancel()
        clearActiveCardBounds()
        overlayManager.clearOfferEvaluation()
        offerStabilizer.clear()
        serviceScope.cancel()

        backgroundHandler?.removeCallbacks(framePollRunnable)
        try {
            virtualDisplay?.release()
            imageReader?.close()
            mediaProjection?.stop()
            rawBufferBitmap?.recycle()
        rawBufferBitmap = null
        textRecognizer?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error liberando recursos: ${e.message}")
        }

        backgroundThread?.quitSafely()
        activeInstance = null
        AppLogger.i(TAG, "ScreenOcrService destruido y recursos liberados")
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun syncCompletedTripToSupabase(record: CompletedTripRecord) {
        serviceScope.launch(Dispatchers.IO) {
            try {
                val prefs = getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
                val supabaseUrl = prefs.getString(MainActivity.KEY_SUPABASE_URL, null).takeUnless { it.isNullOrBlank() } ?: MainActivity.DEFAULT_SUPABASE_URL
                val supabaseKey = prefs.getString(MainActivity.KEY_SUPABASE_KEY, null).takeUnless { it.isNullOrBlank() } ?: MainActivity.DEFAULT_SUPABASE_KEY
                val client = SupabaseClient(SupabaseConfig(supabaseUrl, supabaseKey))

                // Flush previous offline queued trips first
                flushPendingCompletedTrips(this@ScreenOcrService, client)

                val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }

                val payload = SupabaseCompletedTripPayload(
                    startedAt = isoFormat.format(Date(record.startedAt)),
                    completedAt = isoFormat.format(Date(record.completedAt)),
                    estimatedPay = record.estimatedPay,
                    actualPay = record.actualPay,
                    estimatedDistanceKm = record.estimatedDistanceKm,
                    estimatedDurationMin = record.estimatedDurationMin,
                    actualDurationMin = record.actualDurationMin,
                    profitCategory = record.profitCategory,
                    driverVerdict = record.driverVerdict,
                    driverNotes = record.driverNotes ?: "Auto-confirmado por ciclo de viaje",
                    offerRawText = record.offerRawText,
                    appVersion = "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                    deviceInfo = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} (Android ${android.os.Build.VERSION.RELEASE})"
                )

                val res = client.recordCompletedTrip(payload)
                if (res.isSuccess) {
                    AppLogger.i(TAG, "🏆 Viaje completado registrado en Supabase: +$${record.actualPay} (${record.actualDurationMin} min, cat=${record.profitCategory})")
                    TripRatingSync.flush(this@ScreenOcrService)
                } else {
                    AppLogger.w(TAG, "⚠️ Conexión no disponible, encolando viaje localmente para reintento: ${res.exceptionOrNull()?.message}")
                    enqueuePendingCompletedTrip(this@ScreenOcrService, payload)
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error de red sincronizando viaje, encolado localmente: ${e.message}")
            }
        }
    }

    private fun enqueuePendingCompletedTrip(context: Context, payload: SupabaseCompletedTripPayload) {
        try {
            val prefs = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
            val existingJson = prefs.getString("pending_completed_trips_queue", "[]") ?: "[]"
            val gson = Gson()
            val type = object : TypeToken<MutableList<SupabaseCompletedTripPayload>>() {}.type
            val list: MutableList<SupabaseCompletedTripPayload> = gson.fromJson(existingJson, type) ?: mutableListOf()
            list.add(payload)
            prefs.edit().putString("pending_completed_trips_queue", gson.toJson(list)).apply()
        } catch (_: Exception) {}
    }

    private suspend fun flushPendingCompletedTrips(context: Context, client: SupabaseClient) {
        try {
            val prefs = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
            val existingJson = prefs.getString("pending_completed_trips_queue", null) ?: return
            val gson = Gson()
            val type = object : TypeToken<MutableList<SupabaseCompletedTripPayload>>() {}.type
            val list: MutableList<SupabaseCompletedTripPayload> = gson.fromJson(existingJson, type) ?: return
            if (list.isEmpty()) return

            val iterator = list.iterator()
            while (iterator.hasNext()) {
                val item = iterator.next()
                val res = client.recordCompletedTrip(item)
                if (res.isSuccess) {
                    iterator.remove()
                    AppLogger.i(TAG, "🏆 Viaje completado pendiente sincronizado exitosamente desde cola offline")
                } else {
                    break
                }
            }
            prefs.edit().putString("pending_completed_trips_queue", gson.toJson(list)).apply()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {}
    }

    companion object {
        const val TAG = "ScreenOcrService"
        const val CHANNEL_ID = "uber_ocr_channel"
        const val NOTIFICATION_ID = 8888

        const val ACTION_START = "com.uberprofit.calculator.ACTION_START_OCR"
        const val ACTION_STOP = "com.uberprofit.calculator.ACTION_STOP_OCR"

        @Volatile
        var pendingResultCode: Int? = null

        @Volatile
        var pendingResultData: Intent? = null

        private const val SCAN_INTERVAL_IDLE_MS = 1200L
        private const val SCAN_INTERVAL_ACTIVE_OFFER_MS = 1500L
        private const val SCAN_INTERVAL_IN_TRIP_MS = 2500L
        private const val SCAN_INTERVAL_BURST_MS = 300L
        private const val SCAN_INTERVAL_BACKGROUND_MS = 3000L
        private const val DISMISS_GRACE_PERIOD_MS = 1500L
        private const val FRAME_POLL_INTERVAL_MS = 150L

        @Volatile
        var isServiceRunning: Boolean = false
            private set

        @Volatile
        var latestScreenshotJpeg: ByteArray? = null

        @Volatile
        var latestOcrText: String = ""

        @Volatile
        private var activeInstance: ScreenOcrService? = null

        fun currentTripState(): UberDriverState? =
            activeInstance?.stateMachine?.snapshotState()

        fun notifyInTripDetected() {
            activeInstance?.let { service ->
                service.serviceScope.launch(Dispatchers.Default) {
                    service.stateMachine.onInTripDetected()
                }
            }
        }

        fun notifyTripCompletedDetected(actualPay: Double? = null, notes: String? = null) {
            activeInstance?.let { service ->
                service.serviceScope.launch(Dispatchers.Default) {
                    service.stateMachine.onTripCompletedDetected(actualPay, notes)
                }
            }
        }

        fun notifySearchingDetected() {
            activeInstance?.let { service ->
                service.serviceScope.launch(Dispatchers.Default) {
                    service.stateMachine.onSearchingDetected()
                }
            }
        }

        fun notifyOfflineDetected() {
            activeInstance?.let { service ->
                service.serviceScope.launch(Dispatchers.Default) {
                    service.stateMachine.onOfflineDetected()
                }
            }
        }

        /**
         * Records an offer detected by the accessibility path in the same state machine instance
         * the OCR path uses, so the accepted card is still available when that trip completes.
         * The caller keeps owning the HUD/overlay and the private history publish.
         */
        fun notifyOfferDetected(evaluation: TripEvaluation) {
            activeInstance?.let { service ->
                service.serviceScope.launch(Dispatchers.Default) {
                    service.stateMachine.onOfferDetected(evaluation)
                }
            }
        }

        @Volatile
        var onScanResultCallback: ((String) -> Unit)? = null

        fun requestImmediateScan(callback: ((String) -> Unit)? = null) {
            onScanResultCallback = callback
            activeInstance?.let { service ->
                service.throttlePolicy.requestImmediate()
                service.backgroundHandler?.post {
                    service.imageReader?.let { reader ->
                        service.handleIncomingImage(reader)
                    }
                }
            }
        }

        /**
         * Captures a fresh JPEG from the active MediaProjection frame (or returns the last cached
         * one when the OCR service is not running). The callback runs once on the capture thread.
         */
        fun captureCurrentScreenshot(callback: (ByteArray?) -> Unit) {
            val service = activeInstance
            if (service == null || service.backgroundHandler == null) {
                callback(latestScreenshotJpeg)
                return
            }
            service.enqueueScreenshotCapture(callback)
        }

        fun triggerBurstMode(durationMs: Long = 3500L): Boolean {
            val service = activeInstance ?: return false
            val now = SystemClock.uptimeMillis()
            if (!service.throttlePolicy.triggerBurst(now, durationMs)) return false
            service.backgroundHandler?.post {
                service.imageReader?.let { reader ->
                    service.handleIncomingImage(reader)
                }
            }
            return true
        }

        @Volatile
        private var activeCardBounds: Rect? = null
        @Volatile
        private var isCardBoundsAuthoritative: Boolean = false
        @Volatile
        private var lastCardBoundsUpdateTimestamp: Long = 0L

        fun flushOfflineTrips(context: Context) {
            val service = activeInstance
            service?.serviceScope?.launch(Dispatchers.IO) {
                val prefs = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
                val supabaseUrl = prefs.getString(MainActivity.KEY_SUPABASE_URL, null).takeUnless { it.isNullOrBlank() } ?: MainActivity.DEFAULT_SUPABASE_URL
                val supabaseKey = prefs.getString(MainActivity.KEY_SUPABASE_KEY, null).takeUnless { it.isNullOrBlank() } ?: MainActivity.DEFAULT_SUPABASE_KEY
                val client = SupabaseClient(SupabaseConfig(supabaseUrl, supabaseKey))
                service.flushPendingCompletedTrips(context, client)
            }
        }

        fun updateActiveCardBounds(bounds: Rect, isAuthoritative: Boolean = false) {
            val now = SystemClock.uptimeMillis()
            // OCR text bounds now model the full visible card (header + action button). While they
            // are fresh, ignore accessibility node bounds, which only cover the card content area
            // and leave the action button (and sometimes the header) outside the frame.
            if (isAuthoritative && !isCardBoundsAuthoritative && (now - lastCardBoundsUpdateTimestamp < 4500L)) {
                return
            }
            activeCardBounds = Rect(bounds)
            isCardBoundsAuthoritative = isAuthoritative
            lastCardBoundsUpdateTimestamp = now
        }

        fun clearActiveCardBounds() {
            activeCardBounds = null
            isCardBoundsAuthoritative = false
            lastCardBoundsUpdateTimestamp = 0L
        }

        fun getActiveCardBounds(): Rect? {
            val b = activeCardBounds
            if (b != null && SystemClock.uptimeMillis() - lastCardBoundsUpdateTimestamp < 4500L) {
                return b
            }
            return null
        }

        @Volatile
        var isUberActive: Boolean = false

        fun setUberAppActive(active: Boolean) {
            val wasActive = isUberActive
            isUberActive = active
            activeInstance?.let { service ->
                val wasForeground = service.throttlePolicy.isUberForeground
                service.throttlePolicy.isUberForeground = active
                if (active && (!wasActive || !wasForeground)) {
                    requestImmediateScan()
                }
            }
        }

        fun setDriverOffline(offline: Boolean) {
            activeInstance?.throttlePolicy?.isDriverOffline = offline
        }
    }
}

/**
 * Classification of one raw OCR screen text, decided in a single place so that the offer vs.
 * completed-trip precedence (odd/tasks/detection-misses.md D4) is explicit and unit testable with
 * raw OCR text variants.
 */
data class OcrScreenClassification(
    val isOffer: Boolean,
    val isCompletedScreen: Boolean,
    val hasTripMarker: Boolean,
    val isActiveTrip: Boolean,
    val isOffline: Boolean,
    val isOnline: Boolean,
    val isConnecting: Boolean,
    val statusDescription: String
)

/**
 * Pure, Android-free classifier for scanned screen text. It owns the trip-marker / completed-screen
 * precedence: a summary or rating screen can still mention "UberX" and print fare, distance and
 * duration metrics, so [isCompletedScreen] must be evaluated before offer-card anchoring.
 */
class OcrScreenClassifier(
    private val anchorValidator: OfferCardAnchorValidator = OfferCardAnchorValidator()
) {

    fun classify(text: String, isUberForeground: Boolean = true): OcrScreenClassification {
        val lower = text.lowercase()

        val isConnecting = lower.contains("conectando") ||
                           lower.contains("iniciando sesión") ||
                           lower.contains("estableciendo conexión")

        val isOffline = !isConnecting && (
                        lower.contains("desconectado") ||
                        lower.contains("desconectada") ||
                        lower.contains("sin conexión") ||
                        lower.contains("fuera de línea") ||
                        lower.contains("offline") ||
                        lower.contains("no es posible conectarse"))

        val isOnline = !isConnecting && (
                       lower.contains("estás conectado") ||
                       lower.contains("estás conectada") ||
                       lower.contains("en línea") ||
                       lower.contains("buscando solicitud") ||
                       lower.contains("buscando viajes"))

        val hasTripMarker = lower.contains("aceptar") ||
                            lower.contains("accept") ||
                            lower.contains("toca para aceptar") ||
                            lower.contains("rechazar") ||
                            lower.contains("uberx") ||
                            lower.contains("flash") ||
                            lower.contains("comfort")

        val isActiveTrip = lower.contains("llegando al destino") ||
                           lower.contains("en camino al") ||
                           lower.contains("último destino") ||
                           lower.contains("hacia el destino") ||
                           lower.contains("recogiendo a") ||
                           lower.contains("dejar a") ||
                           lower.contains("detener las solicitudes") ||
                           lower.contains("código pin") ||
                           lower.contains("codigo pin") ||
                           lower.contains("iniciar viaje") ||
                           lower.contains("iniciar uber") ||
                           lower.contains("desliza para") ||
                           (lower.contains("navegar") && (lower.contains("destino") || lower.contains("llegando") || lower.contains("viaje") || lower.contains("pasajero")))

        val isCompletedScreen = hasCompletedScreenMarker(lower)

        val statusDescription = when {
            isOnline -> "En línea (Buscando viajes)"
            isOffline -> "Desconectado"
            isActiveTrip -> "En viaje activo"
            isCompletedScreen -> "Viaje finalizado"
            else -> text.lines().firstOrNull { it.isNotBlank() } ?: "Sin texto"
        }

        return OcrScreenClassification(
            // Completed-screen detection takes precedence over offer classification (D4): a summary
            // or rating screen still prints "UberX" plus fare/distance/duration metrics.
            // Outside Uber, only a heads-up notification banner may be an offer; full offer cards
            // belong to the Uber foreground app, never to chats, analytics or other apps.
            isOffer = !isCompletedScreen && text.isNotBlank() &&
                if (isUberForeground) anchorValidator.isOfferCardPresent(text)
                else anchorValidator.isNotificationOffer(text),
            isCompletedScreen = isCompletedScreen,
            hasTripMarker = hasTripMarker,
            isActiveTrip = isActiveTrip,
            isOffline = isOffline,
            isOnline = isOnline,
            isConnecting = isConnecting,
            statusDescription = statusDescription
        )
    }

    /** True when the text may be anchored as an offer card. */
    fun isOfferCardText(text: String): Boolean {
        if (text.isBlank()) return false
        if (hasCompletedScreenMarker(text.lowercase())) return false
        return anchorValidator.isOfferCardPresent(text)
    }

    private fun hasCompletedScreenMarker(lower: String): Boolean =
        lower.contains("calificar al usuario") ||
        lower.contains("calificar al pasajero") ||
        lower.contains("calificar usuario") ||
        lower.contains("calificar pasajero") ||
        lower.contains("cómo calificarías") ||
        lower.contains("como calificarías") ||
        lower.contains("cómo te fue con") ||
        lower.contains("como te fue con") ||
        lower.contains("cobro al usuario") ||
        lower.contains("viaje finalizado") ||
        lower.contains("viaje completado") ||
        lower.contains("viaje terminado") ||
        lower.contains("has completado el viaje") ||
        lower.contains("finalizaste el viaje")
}
