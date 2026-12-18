package com.danub.v2.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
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
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.danub.v2.detection.OfferDetectionEngine
import com.danub.v2.overlay.OfferOverlayController
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Minimal MVP screen reader: captures the display through MediaProjection, runs on-device
 * ML Kit text recognition, evaluates complete offer cards and shows the floating HUD.
 */
class ScreenOcrService : Service() {

    companion object {
        private const val CHANNEL_ID = "danub2_detection"
        private const val NOTIFICATION_ID = 4102
        private const val ACTION_START = "com.danub.v2.action.START_OCR"
        private const val ACTION_STOP = "com.danub.v2.action.STOP_OCR"
        private const val EXTRA_RESULT_CODE = "resultCode"
        private const val EXTRA_RESULT_DATA = "resultData"
        private const val FRAME_INTERVAL_MS = 700L
        private const val SCREEN_SCALE = 0.75f

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenOcrService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_RESULT_DATA, data)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ScreenOcrService::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val engine = OfferDetectionEngine()
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val handlerThread = HandlerThread("Danub2Ocr").apply { start() }
    private val backgroundHandler = Handler(handlerThread.looper)

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var processing = false
    private var lastFrameAt = 0L
    private var lastOfferText = ""
    private var nonOfferFrames = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                startInForeground()
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                val data = intent.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
                if (data == null || resultCode == 0) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                initProjection(resultCode, data)
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    private fun startInForeground() {
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ScreenOcrService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Danub 2")
            .setContentText("Leyendo ofertas de Uber…")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "Detener", stopIntent)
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

    private fun initProjection(resultCode: Int, data: Intent) {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = manager.getMediaProjection(resultCode, data) ?: run {
            stopSelf()
            return
        }
        mediaProjection = projection
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stopSelf()
            }
        }, backgroundHandler)

        val metrics = resources.displayMetrics
        val width = (metrics.widthPixels * SCREEN_SCALE).toInt().coerceAtLeast(1)
        val height = (metrics.heightPixels * SCREEN_SCALE).toInt().coerceAtLeast(1)
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        reader.setOnImageAvailableListener({ onFrame(it) }, backgroundHandler)
        virtualDisplay = projection.createVirtualDisplay(
            "danub2-ocr",
            width,
            height,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            backgroundHandler
        )
    }

    private fun onFrame(reader: ImageReader) {
        val now = SystemClock.uptimeMillis()
        if (processing || now - lastFrameAt < FRAME_INTERVAL_MS) {
            try {
                reader.acquireLatestImage()?.close()
            } catch (_: Exception) {
                // No frame available.
            }
            return
        }
        val image = try {
            reader.acquireLatestImage()
        } catch (_: Exception) {
            null
        } ?: return
        val bitmap = try {
            imageToBitmap(image)
        } finally {
            image.close()
        } ?: return

        processing = true
        lastFrameAt = now
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { result ->
                handleRecognizedText(result.text)
                bitmap.recycle()
            }
            .addOnFailureListener {
                processing = false
                bitmap.recycle()
            }
    }

    private fun handleRecognizedText(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            processing = false
            return
        }
        scope.launch {
            val evaluation = withContext(Dispatchers.Default) { engine.evaluate(trimmed) }
            if (evaluation != null) {
                nonOfferFrames = 0
                if (trimmed != lastOfferText || !OfferOverlayController.isShowing) {
                    lastOfferText = trimmed
                    OfferOverlayController.showOffer(applicationContext, evaluation)
                }
            } else {
                if (lastOfferText.isNotEmpty()) {
                    nonOfferFrames++
                    if (nonOfferFrames >= 2) {
                        lastOfferText = ""
                        nonOfferFrames = 0
                        OfferOverlayController.hide()
                    }
                }
            }
            processing = false
        }
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        return try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * image.width
            val paddingBitmap = Bitmap.createBitmap(
                image.width + rowPadding / pixelStride,
                image.height,
                Bitmap.Config.ARGB_8888
            )
            paddingBitmap.copyPixelsFromBuffer(buffer)
            if (rowPadding == 0) {
                paddingBitmap
            } else {
                val cropped = Bitmap.createBitmap(paddingBitmap, 0, 0, image.width, image.height)
                paddingBitmap.recycle()
                cropped
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Lectura de ofertas",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        isRunning = false
        OfferOverlayController.hide()
        try {
            virtualDisplay?.release()
        } catch (_: Exception) {
        }
        virtualDisplay = null
        try {
            imageReader?.close()
        } catch (_: Exception) {
        }
        imageReader = null
        try {
            mediaProjection?.stop()
        } catch (_: Exception) {
        }
        mediaProjection = null
        try {
            recognizer.close()
        } catch (_: Exception) {
        }
        backgroundHandler.removeCallbacksAndMessages(null)
        handlerThread.quitSafely()
        scope.cancel()
        super.onDestroy()
    }
}
