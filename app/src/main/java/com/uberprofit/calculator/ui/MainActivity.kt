package com.uberprofit.calculator.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.uberprofit.calculator.BuildConfig
import com.uberprofit.calculator.R
import com.uberprofit.calculator.data.local.AppDatabase
import com.uberprofit.calculator.data.local.CompletedTripEntity
import com.uberprofit.calculator.data.remote.SupabaseClient
import com.uberprofit.calculator.data.remote.SupabaseConfig
import com.uberprofit.calculator.data.remote.SupabaseFeedbackPayload
import com.uberprofit.calculator.data.repository.TripRepository
import com.uberprofit.calculator.domain.CostConfiguration
import com.uberprofit.calculator.domain.SafetySecurityGuard
import com.uberprofit.calculator.service.ScreenOcrService
import com.uberprofit.calculator.service.UberAccessibilityService
import com.uberprofit.calculator.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var etFuelPriceGallon: EditText
    private lateinit var tvFuelPricePerLiterCalc: TextView
    private lateinit var etLitersPer100Km: EditText
    private lateinit var tvKmPerLiterCalc: TextView
    private lateinit var etDailyOdometerStart: EditText
    private lateinit var etDailyOdometerEnd: EditText
    private lateinit var etDailyFuelDollars: EditText
    private lateinit var tvDailyLogCalculations: TextView
    private lateinit var btnSaveDailyLog: Button
    private lateinit var etMaintenanceCost: EditText
    private lateinit var etDepreciationCost: EditText
    private lateinit var etMinAcceptableRate: EditText
    private lateinit var btnSaveOperatingCosts: Button
    private lateinit var btnResetOperatingCosts: Button
    private lateinit var etTargetHourly: EditText
    private lateinit var etGreenThreshold: EditText
    private lateinit var etMaxPickupMinutesDay: EditText
    private lateinit var etMaxPickupMinutesNight: EditText
    private lateinit var etMaxPickupDistanceKm: EditText
    private lateinit var etMinPassengerRating: EditText
    private lateinit var etMinPassengerTrips: EditText
    private lateinit var switchRejectCash: SwitchCompat
    private lateinit var switchRejectMultiStops: SwitchCompat
    private lateinit var etDangerZones: EditText
    private lateinit var btnResetDangerZones: Button
    private lateinit var etGoodZones: EditText
    private lateinit var btnResetGoodZones: Button
    private lateinit var etNoReturnZones: EditText
    private lateinit var btnResetNoReturnZones: Button
    private lateinit var switchExclusiveZoneMode: SwitchCompat
    private lateinit var etExclusiveZones: EditText
    private lateinit var btnResetExclusiveZones: Button
    private lateinit var etMountainZones: EditText
    private lateinit var btnResetMountainZones: Button
    private var btnSaveSecurityFilters: Button? = null
    private var etSupabaseUrl: EditText? = null
    private var etSupabaseKey: EditText? = null
    private lateinit var tvOverlayStatus: TextView
    private lateinit var tvAccessibilityStatus: TextView
    private lateinit var tvOcrStatus: TextView
    private lateinit var tvSyncStatus: TextView
    private lateinit var btnOverlayPermission: Button
    private lateinit var btnAccessibilityPermission: Button
    private lateinit var btnOcrPermission: Button
    private lateinit var btnTestOcrScan: Button
    private lateinit var btnRecenterHud: Button
    private lateinit var btnTestDebugBanner: Button
    private var btnSaveThresholds: Button? = null
    private lateinit var tvLiveLogs: TextView
    private lateinit var scrollLogs: ScrollView
    private lateinit var btnCopyLogs: Button
    private lateinit var btnShareLogs: Button
    private lateinit var btnClearLogs: Button

    // Tab Navigation & Header Views
    private lateinit var bottomNavigation: BottomNavigationView
    private lateinit var scrollTabTurno: ScrollView
    private lateinit var scrollTabZonas: ScrollView
    private lateinit var scrollTabAjustes: ScrollView
    private lateinit var cardPermissionWarning: View
    private lateinit var tvAssistantStatusChip: TextView
    private lateinit var btnHelp: Button
    private lateinit var btnToggleDiagnostics: View
    private lateinit var layoutDiagnosticsContent: View
    private lateinit var tvToggleDiagnosticsIcon: TextView

    // Feedback Views
    private lateinit var tripRepository: TripRepository
    private lateinit var tvDailyShiftTripCount: TextView
    private lateinit var pbDailyGoal: ProgressBar
    private lateinit var tvDailyNetProfit: TextView
    private lateinit var tvDailyRemaining: TextView
    private lateinit var tvDailyGrossFare: TextView
    private lateinit var tvDailyOperatingCost: TextView
    private lateinit var layoutUberComparison: LinearLayout
    private lateinit var tvUberReportedTotal: TextView
    private lateinit var tvUberDiscrepancyDelta: TextView
    private lateinit var tvDailyTacticalTip: TextView
    private lateinit var layoutDailyTripsList: LinearLayout
    private lateinit var tvNoDailyTripsNotice: TextView

    private lateinit var etFeedbackNotes: EditText
    private lateinit var btnAttachScreenshot: Button
    private lateinit var tvScreenshotStatus: TextView
    private lateinit var btnSendFeedback: Button
    private lateinit var cardFeedback: android.view.View
    private lateinit var scrollMain: ScrollView
    private var selectedScreenshotUri: Uri? = null
    private lateinit var pickImageLauncher: ActivityResultLauncher<String>

    private lateinit var mediaProjectionLauncher: ActivityResultLauncher<Intent>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        etFuelPriceGallon = findViewById(R.id.etFuelPriceGallon)
        tvFuelPricePerLiterCalc = findViewById(R.id.tvFuelPricePerLiterCalc)
        etLitersPer100Km = findViewById(R.id.etLitersPer100Km)
        tvKmPerLiterCalc = findViewById(R.id.tvKmPerLiterCalc)
        etDailyOdometerStart = findViewById(R.id.etDailyOdometerStart)
        etDailyOdometerEnd = findViewById(R.id.etDailyOdometerEnd)
        etDailyFuelDollars = findViewById(R.id.etDailyFuelDollars)
        tvDailyLogCalculations = findViewById(R.id.tvDailyLogCalculations)
        btnSaveDailyLog = findViewById(R.id.btnSaveDailyLog)

        etDailyOdometerStart.doAfterTextChanged { updateDailyOdometerCalculationsLive() }
        etDailyOdometerEnd.doAfterTextChanged { updateDailyOdometerCalculationsLive() }
        etDailyFuelDollars.doAfterTextChanged { updateDailyOdometerCalculationsLive() }

        btnSaveDailyLog.setOnClickListener {
            saveDailyLog()
        }

        // Initialize TripRepository & Daily Shift UI
        tripRepository = TripRepository(this)
        tvDailyShiftTripCount = findViewById(R.id.tvDailyShiftTripCount)
        pbDailyGoal = findViewById(R.id.pbDailyGoal)
        tvDailyNetProfit = findViewById(R.id.tvDailyNetProfit)
        tvDailyRemaining = findViewById(R.id.tvDailyRemaining)
        tvDailyGrossFare = findViewById(R.id.tvDailyGrossFare)
        tvDailyOperatingCost = findViewById(R.id.tvDailyOperatingCost)
        layoutUberComparison = findViewById(R.id.layoutUberComparison)
        tvUberReportedTotal = findViewById(R.id.tvUberReportedTotal)
        tvUberDiscrepancyDelta = findViewById(R.id.tvUberDiscrepancyDelta)
        tvDailyTacticalTip = findViewById(R.id.tvDailyTacticalTip)
        layoutDailyTripsList = findViewById(R.id.layoutDailyTripsList)
        tvNoDailyTripsNotice = findViewById(R.id.tvNoDailyTripsNotice)

        observeDailyShift()

        etFuelPriceGallon.doAfterTextChanged { updateFuelCalculationsLive() }
        etLitersPer100Km.doAfterTextChanged { updateFuelCalculationsLive() }
        etMaintenanceCost = findViewById(R.id.etMaintenanceCost)
        etDepreciationCost = findViewById(R.id.etDepreciationCost)
        etMinAcceptableRate = findViewById(R.id.etMinAcceptableRate)
        btnSaveOperatingCosts = findViewById(R.id.btnSaveOperatingCosts)
        btnResetOperatingCosts = findViewById(R.id.btnResetOperatingCosts)
        etTargetHourly = findViewById(R.id.etTargetHourly)
        etGreenThreshold = findViewById(R.id.etGreenThreshold)
        etMaxPickupMinutesDay = findViewById(R.id.etMaxPickupMinutesDay)
        etMaxPickupMinutesNight = findViewById(R.id.etMaxPickupMinutesNight)
        etMaxPickupDistanceKm = findViewById(R.id.etMaxPickupDistanceKm)
        etMinPassengerRating = findViewById(R.id.etMinPassengerRating)
        etMinPassengerTrips = findViewById(R.id.etMinPassengerTrips)
        switchRejectCash = findViewById(R.id.switchRejectCash)
        switchRejectMultiStops = findViewById(R.id.switchRejectMultiStops)
        etDangerZones = findViewById(R.id.etDangerZones)
        btnResetDangerZones = findViewById(R.id.btnResetDangerZones)
        etGoodZones = findViewById(R.id.etGoodZones)
        btnResetGoodZones = findViewById(R.id.btnResetGoodZones)
        etNoReturnZones = findViewById(R.id.etNoReturnZones)
        btnResetNoReturnZones = findViewById(R.id.btnResetNoReturnZones)
        switchExclusiveZoneMode = findViewById(R.id.switchExclusiveZoneMode)
        etExclusiveZones = findViewById(R.id.etExclusiveZones)
        btnResetExclusiveZones = findViewById(R.id.btnResetExclusiveZones)
        etMountainZones = findViewById(R.id.etMountainZones)
        btnResetMountainZones = findViewById(R.id.btnResetMountainZones)
        btnSaveSecurityFilters = findViewById(R.id.btnSaveSecurityFilters)

        switchExclusiveZoneMode.setOnCheckedChangeListener { _, isChecked ->
            saveConfig()
            val msg = if (isChecked) "🎯 Modo Zona Exclusiva (Turbo+) ACTIVADO" else "Modo Zona Exclusiva DESACTIVADO"
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }

        btnResetExclusiveZones.setOnClickListener {
            val defaults = SafetySecurityGuard.DEFAULT_QUITO_EXCLUSIVE_ZONES.sorted().joinToString(", ")
            etExclusiveZones.setText(defaults)
            Toast.makeText(this, "Polígono Turbo+ restablecido 🎯", Toast.LENGTH_SHORT).show()
        }

        btnSaveOperatingCosts.setOnClickListener {
            saveConfig()
        }

        btnResetOperatingCosts.setOnClickListener {
            resetOperatingCostsToGrooveDefaults()
            Toast.makeText(this, "Valores de Chevrolet Groove (Ecuador) restablecidos ✅", Toast.LENGTH_SHORT).show()
        }

        btnSaveSecurityFilters?.setOnClickListener {
            saveConfig()
            Toast.makeText(this, "Filtros de seguridad y zonas guardados ✅", Toast.LENGTH_SHORT).show()
        }
        tvOverlayStatus = findViewById(R.id.tvOverlayStatus)
        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus)
        tvOcrStatus = findViewById(R.id.tvOcrStatus)
        tvSyncStatus = findViewById(R.id.tvSyncStatus)
        btnOverlayPermission = findViewById(R.id.btnOverlayPermission)
        btnAccessibilityPermission = findViewById(R.id.btnAccessibilityPermission)
        btnOcrPermission = findViewById(R.id.btnOcrPermission)
        btnTestOcrScan = findViewById(R.id.btnTestOcrScan)
        btnRecenterHud = findViewById(R.id.btnRecenterHud)
        btnTestDebugBanner = findViewById(R.id.btnTestDebugBanner)

        // Tab Navigation Binding
        bottomNavigation = findViewById(R.id.bottomNavigation)
        scrollTabTurno = findViewById(R.id.scrollTabTurno)
        scrollTabZonas = findViewById(R.id.scrollTabZonas)
        scrollTabAjustes = findViewById(R.id.scrollTabAjustes)
        cardPermissionWarning = findViewById(R.id.cardPermissionWarning)
        tvAssistantStatusChip = findViewById(R.id.tvAssistantStatusChip)
        btnHelp = findViewById(R.id.btnHelp)
        btnToggleDiagnostics = findViewById(R.id.btnToggleDiagnostics)
        layoutDiagnosticsContent = findViewById(R.id.layoutDiagnosticsContent)
        tvToggleDiagnosticsIcon = findViewById(R.id.tvToggleDiagnosticsIcon)

        bottomNavigation.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_turno -> {
                    scrollTabTurno.visibility = View.VISIBLE
                    scrollTabZonas.visibility = View.GONE
                    scrollTabAjustes.visibility = View.GONE
                    true
                }
                R.id.nav_zonas -> {
                    scrollTabTurno.visibility = View.GONE
                    scrollTabZonas.visibility = View.VISIBLE
                    scrollTabAjustes.visibility = View.GONE
                    true
                }
                R.id.nav_ajustes -> {
                    scrollTabTurno.visibility = View.GONE
                    scrollTabZonas.visibility = View.GONE
                    scrollTabAjustes.visibility = View.VISIBLE
                    true
                }
                else -> false
            }
        }

        btnHelp.setOnClickListener {
            showHudHelpDialog()
        }

        tvAssistantStatusChip.setOnClickListener {
            btnOcrPermission.performClick()
        }

        btnToggleDiagnostics.setOnClickListener {
            val isExpanded = layoutDiagnosticsContent.visibility == View.VISIBLE
            layoutDiagnosticsContent.visibility = if (isExpanded) View.GONE else View.VISIBLE
            tvToggleDiagnosticsIcon.text = if (isExpanded) "▼" else "▲"
        }

        btnResetDangerZones.setOnClickListener {
            val defaults = SafetySecurityGuard.DEFAULT_QUITO_DANGER_ZONES.sorted().joinToString(", ")
            etDangerZones.setText(defaults)
            Toast.makeText(this, "Zonas predeterminadas de Quito restablecidas", Toast.LENGTH_SHORT).show()
        }

        btnResetGoodZones.setOnClickListener {
            val defaults = SafetySecurityGuard.DEFAULT_QUITO_GOOD_ZONES.sorted().joinToString(", ")
            etGoodZones.setText(defaults)
            Toast.makeText(this, "Destinos frecuentes restablecidos ⭐", Toast.LENGTH_SHORT).show()
        }

        btnResetNoReturnZones.setOnClickListener {
            val defaults = SafetySecurityGuard.DEFAULT_QUITO_NO_RETURN_ZONES.sorted().joinToString(", ")
            etNoReturnZones.setText(defaults)
            Toast.makeText(this, "Sectores sin retorno restablecidos 🟠", Toast.LENGTH_SHORT).show()
        }

        btnResetMountainZones.setOnClickListener {
            val defaults = SafetySecurityGuard.DEFAULT_QUITO_MOUNTAIN_ZONES.sorted().joinToString(", ")
            etMountainZones.setText(defaults)
            Toast.makeText(this, "Sectores de pendiente restablecidos ⛰️", Toast.LENGTH_SHORT).show()
        }

        mediaProjectionLauncher = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            try {
                if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                    ScreenOcrService.pendingResultCode = result.resultCode
                    ScreenOcrService.pendingResultData = result.data

                    val intent = Intent(this, ScreenOcrService::class.java).apply {
                        action = ScreenOcrService.ACTION_START
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        startForegroundService(intent)
                    } else {
                        startService(intent)
                    }
                    Toast.makeText(this, "Lector OCR de pantalla iniciado ✅", Toast.LENGTH_SHORT).show()
                    btnOcrPermission.postDelayed({ updatePermissionStatus() }, 500)
                } else {
                    AppLogger.w("OCR", "Permiso de captura cancelado o rechazado por el usuario (código=${result.resultCode})")
                    Toast.makeText(this, "Permiso de captura OCR cancelado", Toast.LENGTH_SHORT).show()
                    updatePermissionStatus()
                }
            } catch (e: Exception) {
                AppLogger.e("OCR", "Error lanzando servicio OCR: ${e.javaClass.simpleName} - ${e.message}")
                Toast.makeText(this, "Error al activar OCR: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }

        tvLiveLogs = findViewById(R.id.tvLiveLogs)
        scrollLogs = findViewById(R.id.scrollLogs)
        btnCopyLogs = findViewById(R.id.btnCopyLogs)
        btnShareLogs = findViewById(R.id.btnShareLogs)
        btnClearLogs = findViewById(R.id.btnClearLogs)

        val tvAppVersion = findViewById<TextView>(R.id.tvAppVersion)
        tvAppVersion.text = "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"

        checkAndShowPreviousCrash()
        loadSavedConfig()
        observeTripHistory()
        observeLiveLogs()

        btnOverlayPermission.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } else {
                AlertDialog.Builder(this)
                    .setTitle("Permiso Ventana Flotante (Xiaomi / HyperOS)")
                    .setMessage("En dispositivos Xiaomi / HyperOS se necesitan DOS permisos:\n\n1. 'Mostrar sobre otras aplicaciones' (Concedido ✅)\n\n2. 'Ventanas emergentes en segundo plano':\nAjustes > Aplicaciones > Administrar aplicaciones > Danub > Otros permisos > Activá 'Mostrar ventanas emergentes mientras se ejecuta en segundo plano' (Permitir siempre).")
                    .setPositiveButton("Abrir Permisos de la App") { _, _ ->
                        openXiaomiPermissionsOrDetails()
                    }
                    .setNegativeButton("Cerrar", null)
                    .show()
            }
        }

        btnAccessibilityPermission.setOnClickListener {
            if (isAccessibilityServiceEnabled()) {
                Toast.makeText(this, "El servicio de accesibilidad ya está activado ✅", Toast.LENGTH_SHORT).show()
            } else {
                showAccessibilityGuideDialog()
            }
        }

        btnOcrPermission.setOnClickListener {
            if (ScreenOcrService.isServiceRunning) {
                val stopIntent = Intent(this, ScreenOcrService::class.java).apply {
                    action = ScreenOcrService.ACTION_STOP
                }
                startService(stopIntent)
                Toast.makeText(this, "Lector OCR detenido 🛑", Toast.LENGTH_SHORT).show()
                btnOcrPermission.postDelayed({ updatePermissionStatus() }, 300)
            } else {
                val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                mediaProjectionLauncher.launch(projectionManager.createScreenCaptureIntent())
            }
        }

        btnTestOcrScan.setOnClickListener {
            if (!ScreenOcrService.isServiceRunning) {
                AlertDialog.Builder(this)
                    .setTitle("Lector OCR no está activo")
                    .setMessage("Para probar el reconocimiento OCR en pantalla, primero activá el botón:\n\n'3. Activar Lector OCR'\n\ny aceptá la captura de pantalla de Android.")
                    .setPositiveButton("Entendido", null)
                    .show()
            } else {
                Toast.makeText(this, "Escaneando pantalla con OCR... 📸", Toast.LENGTH_SHORT).show()
                ScreenOcrService.requestImmediateScan { textRead ->
                    runOnUiThread {
                        val trimmed = textRead.trim()
                        val charCount = trimmed.length
                        val preview = if (trimmed.length > 500) trimmed.take(500) + "\n[...resto recortado]" else trimmed

                        AlertDialog.Builder(this)
                            .setTitle("📸 Resultado Escaneo OCR")
                            .setMessage(
                                if (charCount > 0) {
                                    "¡Visión artificial funcionando correctamente! ✅\n\n" +
                                    "• Caracteres detectados: $charCount\n" +
                                    "• Texto leído de tu pantalla actual:\n\n$preview"
                                } else {
                                    "⚠️ Escaneo completado, pero la pantalla no contenía texto legible en este frame. Probá abrir la app de viajes y volver a tocar este botón."
                                }
                            )
                            .setPositiveButton("Aceptar", null)
                            .show()
                    }
                }
            }
        }

        btnRecenterHud.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Primero autorizá la Ventana Flotante (Paso 1)", Toast.LENGTH_LONG).show()
            } else {
                val overlayMgr = OverlayManager.getInstance(this)
                overlayMgr.recenterHud()
                Toast.makeText(this, "Ventana flotante recentrada en pantalla ✅", Toast.LENGTH_SHORT).show()
            }
        }

        btnTestDebugBanner.text = "👁️ Activar Asistente Flotante Permanente"
        btnTestDebugBanner.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Primero autorizá la Ventana Flotante (Paso 1)", Toast.LENGTH_LONG).show()
            } else {
                val overlayMgr = OverlayManager.getInstance(this)
                overlayMgr.ensureHudAttached()
                if (overlayMgr.isHudAttached) {
                    overlayMgr.updateStatus(
                        status = "⏸️ EN ESPERA",
                        pillColor = Color.parseColor("#64748B"),
                        source = "ACTIVO",
                        message = "Asistente listo. Monitoreando Uber..."
                    )
                    Toast.makeText(this, "Asistente flotante activado y visible en pantalla ✅", Toast.LENGTH_SHORT).show()
                } else {
                    AlertDialog.Builder(this)
                        .setTitle("Ventana Bloqueada por Xiaomi / HyperOS")
                        .setMessage("Android tiene el permiso de superposición, pero el gestor de seguridad de Xiaomi bloquea las ventanas emergentes en segundo plano.\n\nPara activarlo:\n1. Tocá 'Abrir Ajustes de la App'\n2. Entrá en 'Otros permisos'\n3. Activá 'Mostrar ventanas emergentes mientras se ejecuta en segundo plano' (Marcar 'Permitir siempre').")
                        .setPositiveButton("Abrir Ajustes de la App") { _, _ ->
                            openXiaomiPermissionsOrDetails()
                        }
                        .setNegativeButton("Entendido", null)
                        .show()
                }
            }
        }

        btnCopyLogs.setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText("Uber Profit Logs", AppLogger.getFullReport("v${BuildConfig.VERSION_NAME}"))
            clipboard.setPrimaryClip(clip)
            Toast.makeText(this, "Logs copiados al portapapeles 📋", Toast.LENGTH_SHORT).show()
        }

        btnShareLogs.setOnClickListener {
            val report = AppLogger.getFullReport("v${BuildConfig.VERSION_NAME}")
            val sendIntent = Intent().apply {
                action = Intent.ACTION_SEND
                putExtra(Intent.EXTRA_TEXT, report)
                type = "text/plain"
            }
            startActivity(Intent.createChooser(sendIntent, "Enviar registro de diagnóstico"))
        }

        btnClearLogs.setOnClickListener {
            AppLogger.clear()
            Toast.makeText(this, "Logs limpiados 🗑️", Toast.LENGTH_SHORT).show()
        }

        // Feedback Views Setup
        cardFeedback = findViewById(R.id.cardFeedback)
        etFeedbackNotes = findViewById(R.id.etFeedbackNotes)
        btnAttachScreenshot = findViewById(R.id.btnAttachScreenshot)
        tvScreenshotStatus = findViewById(R.id.tvScreenshotStatus)
        btnSendFeedback = findViewById(R.id.btnSendFeedback)

        pickImageLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null) {
                selectedScreenshotUri = uri
                tvScreenshotStatus.text = "✅ Captura lista"
                tvScreenshotStatus.setTextColor(Color.parseColor("#10B981"))
            }
        }

        btnAttachScreenshot.setOnClickListener {
            pickImageLauncher.launch("image/*")
        }

        btnSendFeedback.setOnClickListener {
            val notes = etFeedbackNotes.text.toString().trim()
            if (notes.isEmpty() && selectedScreenshotUri == null) {
                Toast.makeText(this, "Escribí una nota o adjuntá una captura para enviar el reporte", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            btnSendFeedback.isEnabled = false
            btnSendFeedback.text = "⏳ Subiendo a Supabase..."

            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    val supabaseUrl = prefs.getString(KEY_SUPABASE_URL, null).takeUnless { it.isNullOrBlank() } ?: DEFAULT_SUPABASE_URL
                    val supabaseKey = prefs.getString(KEY_SUPABASE_KEY, null).takeUnless { it.isNullOrBlank() } ?: DEFAULT_SUPABASE_KEY
                    val client = SupabaseClient(SupabaseConfig(supabaseUrl, supabaseKey))

                    var uploadedUrl: String? = null
                    selectedScreenshotUri?.let { uri ->
                        val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        if (bytes != null && bytes.isNotEmpty()) {
                            val fileName = "screenshot_${System.currentTimeMillis()}.jpg"
                            val uploadRes = client.uploadScreenshot(fileName, bytes, "image/jpeg")
                            uploadedUrl = uploadRes.getOrNull()
                        }
                    }

                    val payload = SupabaseFeedbackPayload(
                        appVersion = "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                        driverNotes = if (notes.isNotEmpty()) notes else "Reporte manual desde app principal",
                        screenshotUrl = uploadedUrl,
                        deviceInfo = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})",
                        screenState = "MANUAL_APP_FORM",
                        errorCategory = "MANUAL_REPORT"
                    )

                    val sendRes = client.sendFeedback(payload)
                    withContext(Dispatchers.Main) {
                        btnSendFeedback.isEnabled = true
                        btnSendFeedback.text = "🚀 Enviar Reporte a Supabase"
                        if (sendRes.isSuccess) {
                            Toast.makeText(this@MainActivity, "✅ ¡Reporte guardado en Supabase con éxito!", Toast.LENGTH_LONG).show()
                            etFeedbackNotes.setText("")
                            selectedScreenshotUri = null
                            tvScreenshotStatus.text = "Sin captura"
                            tvScreenshotStatus.setTextColor(Color.parseColor("#64748B"))
                        } else {
                            Toast.makeText(this@MainActivity, "❌ Error al enviar a Supabase: ${sendRes.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        btnSendFeedback.isEnabled = true
                        btnSendFeedback.text = "🚀 Enviar Reporte a Supabase"
                        Toast.makeText(this@MainActivity, "❌ Error: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        if (intent.getBooleanExtra("OPEN_FEEDBACK_DIALOG", false)) {
            bottomNavigation.selectedItemId = R.id.nav_ajustes
            scrollTabAjustes.post {
                scrollTabAjustes.smoothScrollTo(0, cardFeedback.top)
                etFeedbackNotes.requestFocus()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("OPEN_FEEDBACK_DIALOG", false)) {
            bottomNavigation.selectedItemId = R.id.nav_ajustes
            scrollTabAjustes.post {
                scrollTabAjustes.smoothScrollTo(0, cardFeedback.top)
                etFeedbackNotes.requestFocus()
            }
        }
    }

    private fun getStartOfDayTimestamp(): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun observeDailyShift() {
        val startOfDay = getStartOfDayTimestamp()
        lifecycleScope.launch {
            try {
                tripRepository.syncCompletedTripsFromCloud(startOfDay)
            } catch (e: Exception) {
                // Ignore sync errors
            }
        }
        lifecycleScope.launch {
            tripRepository.getCompletedTripsTodayFlow(startOfDay).collect { trips ->
                updateDailyShiftUI(trips)
            }
        }
    }

    private fun updateDailyShiftUI(trips: List<CompletedTripEntity>) {
        val count = trips.size
        val totalGross = trips.sumOf { it.actualPay }
        val totalKm = trips.sumOf { it.estimatedDistanceKm }
        val cfg = getCostConfig(this)
        val kmPerLiter = if (cfg.kmPerLiter > 0.0) cfg.kmPerLiter else CostConfiguration.DEFAULT_KM_PER_LITER
        val costPerKm = (cfg.fuelPricePerLiter / kmPerLiter) + cfg.maintenanceCostPerKm + cfg.depreciationCostPerKm
        val totalCost = totalKm * costPerKm
        val netProfit = (totalGross - totalCost).coerceAtLeast(0.0)
        val goal = 60.00
        val pct = ((netProfit / goal) * 100).toInt().coerceIn(0, 100)
        val remaining = (goal - netProfit).coerceAtLeast(0.0)

        tvDailyShiftTripCount.text = "$count viajes"
        pbDailyGoal.progress = pct
        tvDailyNetProfit.text = "Neto: $${String.format(Locale.US, "%.2f", netProfit)} ($pct%)"
        tvDailyRemaining.text = "Faltan: $${String.format(Locale.US, "%.2f", remaining)}"
        tvDailyGrossFare.text = "$${String.format(Locale.US, "%.2f", totalGross)}"
        tvDailyOperatingCost.text = "-$${String.format(Locale.US, "%.2f", totalCost)}"

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val uberDaily = prefs.getFloat(UberAccessibilityService.KEY_LATEST_UBER_DAILY_EARNINGS, -1f).toDouble()
        val uberTimestamp = prefs.getLong(UberAccessibilityService.KEY_LATEST_UBER_EARNINGS_TIMESTAMP, 0L)
        val startOfDay = getStartOfDayTimestamp()

        if (uberDaily > 0.0 && uberTimestamp >= startOfDay) {
            layoutUberComparison.visibility = View.VISIBLE
            tvUberReportedTotal.text = "$${String.format(Locale.US, "%.2f", uberDaily)}"
            val delta = uberDaily - totalGross
            if (Math.abs(delta) >= 0.05) {
                if (delta > 0) {
                    tvUberDiscrepancyDelta.text = "Diferencia: +$${String.format(Locale.US, "%.2f", delta)} (Incentivos Boost / Ajustes de Uber)"
                } else {
                    tvUberDiscrepancyDelta.text = "Diferencia: -$${String.format(Locale.US, "%.2f", -delta)}"
                }
            } else {
                tvUberDiscrepancyDelta.text = "Coincidencia exacta con Uber (100%)"
            }
        } else {
            layoutUberComparison.visibility = View.GONE
        }

        updateTacticalTip()

        layoutDailyTripsList.removeAllViews()
        if (trips.isEmpty()) {
            tvNoDailyTripsNotice.visibility = View.VISIBLE
        } else {
            tvNoDailyTripsNotice.visibility = View.GONE
            val timeFormat = SimpleDateFormat("HH:mm", Locale.US)
            for (trip in trips) {
                val row = createTripRowView(trip, timeFormat)
                layoutDailyTripsList.addView(row)
            }
        }
    }

    private fun updateTacticalTip() {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val tip = when (hour) {
            in 6..9 -> "📍 Mañana Pico (06:00-09:59): Tráfico lento en norte (18 km/h). Quedate en Hipercentro (Carolina/Quicentro). Veto a valles sin dinámica. Evitá circular en vacío."
            in 10..13 -> "📍 Media Mañana (10:00-13:59): Tráfico fluido. Conectores hacia centros comerciales, CCI, El Jardín y bancos."
            in 14..18 -> "🔥 Tarde Pico (14:00-18:59): Horas doradas (65% más rentables). Salida corporativa de oficinas y dinámicas activas."
            in 19..23 -> "⚡ Noche (19:00-23:59): Alta velocidad (24 km/h, sin trancones). Ideal para cerrar la meta de $60 netos sin desgastar embrague."
            else -> "🌙 Madrugada (00:00-05:59): Tráfico despejado. Priorizá seguridad y viajes con usuarios verificados."
        }
        tvDailyTacticalTip.text = tip
    }

    private fun createTripRowView(trip: CompletedTripEntity, timeFormat: SimpleDateFormat): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = getDrawable(R.drawable.bg_tip_box)
            setPadding(24, 20, 24, 20)
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 0, 0, 16)
            }
            layoutParams = params
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val tvTime = TextView(this).apply {
            text = timeFormat.format(Date(trip.completedAt))
            setTextColor(getColor(R.color.text_secondary))
            textSize = 12.5f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val tvFare = TextView(this).apply {
            text = "+$${String.format(Locale.US, "%.2f", trip.actualPay)}"
            setTextColor(Color.parseColor("#10B981"))
            textSize = 14f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, 0, 16, 0)
        }

        val categoryColor = when (trip.profitCategory.uppercase()) {
            "GREAT" -> "#10B981"
            "GOOD" -> "#3B82F6"
            "ACCEPTABLE" -> "#F59E0B"
            else -> "#EF4444"
        }

        val tvCategory = TextView(this).apply {
            text = trip.profitCategory
            setTextColor(Color.WHITE)
            textSize = 10.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            background = getDrawable(R.drawable.bg_debug_tag)
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor(categoryColor))
            setPadding(16, 6, 16, 6)
        }

        topRow.addView(tvTime)
        topRow.addView(tvFare)
        topRow.addView(tvCategory)
        container.addView(topRow)

        val tvMetrics = TextView(this).apply {
            text = "${trip.actualDurationMin} min • ${String.format(Locale.US, "%.1f", trip.estimatedDistanceKm)} km"
            setTextColor(getColor(R.color.text_muted))
            textSize = 11.5f
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 6, 0, 0)
            }
            layoutParams = params
        }
        container.addView(tvMetrics)

        trip.offerRawText?.let { raw ->
            val routeRegex = Regex("""Viaje: [^\n]+""")
            val match = routeRegex.find(raw)
            val snippet = match?.value ?: run {
                val lines = raw.lines().filter { it.isNotBlank() && !it.contains("$") && !it.contains("Uber") }
                if (lines.isNotEmpty()) lines.take(2).joinToString(" ➔ ") else null
            }
            if (!snippet.isNullOrBlank()) {
                val tvRoute = TextView(this).apply {
                    text = snippet
                    setTextColor(getColor(R.color.text_secondary))
                    textSize = 11f
                    val params = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        setMargins(0, 6, 0, 0)
                    }
                    layoutParams = params
                }
                container.addView(tvRoute)
            }
        }

        return container
    }

    override fun onResume() {
        super.onResume()
        updatePermissionStatus()
        val startOfDay = getStartOfDayTimestamp()
        lifecycleScope.launch {
            try {
                tripRepository.syncCompletedTripsFromCloud(startOfDay)
            } catch (e: Exception) {
                // Ignore sync errors
            }
        }
        if (Settings.canDrawOverlays(this)) {
            OverlayManager.getInstance(this).ensureHudAttached()
        }
    }

    private fun updatePermissionStatus() {
        val hasOverlay = Settings.canDrawOverlays(this)
        if (hasOverlay) {
            tvOverlayStatus.text = "Ventana Flotante: Concedido ✅"
            tvOverlayStatus.setTextColor(Color.parseColor("#10B981"))
        } else {
            tvOverlayStatus.text = "Ventana Flotante: Pendiente ❌"
            tvOverlayStatus.setTextColor(Color.parseColor("#F87171"))
        }

        val hasAccessibility = isAccessibilityServiceEnabled()
        if (hasAccessibility) {
            tvAccessibilityStatus.text = "Servicio Accesibilidad: Activo ✅"
            tvAccessibilityStatus.setTextColor(Color.parseColor("#10B981"))
        } else {
            tvAccessibilityStatus.text = "Servicio Accesibilidad: Desactivado ❌"
            tvAccessibilityStatus.setTextColor(Color.parseColor("#F87171"))
        }

        if (ScreenOcrService.isServiceRunning) {
            tvOcrStatus.text = "Lector OCR: Activo y Escaneando ✅"
            tvOcrStatus.setTextColor(Color.parseColor("#10B981"))
            btnOcrPermission.text = "🛑 DETENER"
            btnOcrPermission.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#EF4444"))
        } else {
            tvOcrStatus.text = "Lector OCR: Inactivo ⭕"
            tvOcrStatus.setTextColor(Color.parseColor("#F59E0B"))
            btnOcrPermission.text = "▶ INICIAR"
            btnOcrPermission.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#059669"))
        }

        val allOk = hasOverlay && hasAccessibility && ScreenOcrService.isServiceRunning
        if (allOk) {
            cardPermissionWarning.visibility = View.GONE
            tvAssistantStatusChip.text = "🟢 ACTIVO"
            tvAssistantStatusChip.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#059669"))
        } else if (hasOverlay && hasAccessibility) {
            cardPermissionWarning.visibility = View.GONE
            tvAssistantStatusChip.text = "⭕ INICIAR"
            tvAssistantStatusChip.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#F59E0B"))
        } else {
            cardPermissionWarning.visibility = View.VISIBLE
            tvAssistantStatusChip.text = "⚠️ PERMISOS"
            tvAssistantStatusChip.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#DC2626"))
        }
    }

    private fun showHudHelpDialog() {
        AlertDialog.Builder(this)
            .setTitle("📖 Guía del Asistente Flotante (HUD)")
            .setMessage(
                "• 🟢 Píldora 1 (Destino): Indica zona verde (comercial), naranja (residencial) o roja (peligro).\n\n" +
                "• ⏱️ Píldora 2 (Horario): Indica ganancia $/hora proyectada y velocidad del viaje. Alerta en rojo si hay trancón (<16 km/h).\n\n" +
                "• 💵 Píldora 3 (Ganancia Neta): Lo que te queda limpio tras descontar gasolina y desgaste del auto.\n\n" +
                "• 💎 Insignia CORTO ORO: Carreras de menos de 3.5 km que pagan más de $0.50/km neto.\n\n" +
                "• 🚫 VALLE SIN RETORNO: Viajes largos a valles que no pagan el regreso vacío."
            )
            .setPositiveButton("Entendido", null)
            .show()
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expectedComponentName = ComponentName(this, UberAccessibilityService::class.java)
        val enabledServicesSetting = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val colonSplitter = TextUtils.SimpleStringSplitter(':')
        colonSplitter.setString(enabledServicesSetting)
        while (colonSplitter.hasNext()) {
            val componentNameString = colonSplitter.next()
            val enabledComponent = ComponentName.unflattenFromString(componentNameString)
            if (enabledComponent != null && enabledComponent == expectedComponentName) {
                return true
            }
        }
        return false
    }

    private fun showAccessibilityGuideDialog() {
        AlertDialog.Builder(this)
            .setTitle("Cómo activar el servicio")
            .setMessage(
                "Seguí estos pasos para activar el monitor de Danub:\n\n" +
                "1. Tocá 'Abrir Accesibilidad' abajo.\n" +
                "2. Buscá 'Apps instaladas' o 'Servicios descargados'.\n" +
                "3. Seleccioná 'Danub Monitor Service'.\n" +
                "4. Encendé el interruptor y aceptá los permisos.\n\n" +
                "⚠️ ¿Aparece en gris o dice 'Ajuste restringido'?\n" +
                "En Android 13/14 tocá 'Info de la App' > tocá los 3 puntos (⋮) arriba a la derecha > 'Permitir ajustes restringidos' y volvé acá."
            )
            .setPositiveButton("Abrir Accesibilidad") { _, _ ->
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            .setNeutralButton("Info de la App") { _, _ ->
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun updateFuelCalculationsLive() {
        val gallonPrice = etFuelPriceGallon.text.toString().toDoubleOrNull() ?: 0.0
        val litersPer100 = etLitersPer100Km.text.toString().toDoubleOrNull() ?: 0.0

        val pricePerLiter = if (gallonPrice > 0.0) gallonPrice / CostConfiguration.LITERS_PER_GALLON else 0.0
        val kmPerL = if (litersPer100 > 0.0) 100.0 / litersPer100 else 0.0
        val fuelCostPerKm = if (litersPer100 > 0.0 && pricePerLiter > 0.0) (litersPer100 / 100.0) * pricePerLiter else 0.0

        tvFuelPricePerLiterCalc.text = String.format(
            Locale.US,
            "⚡ Equivale a: $%.3f por litro (1 galón = 3.785 L)",
            pricePerLiter
        )

        tvKmPerLiterCalc.text = String.format(
            Locale.US,
            "⚡ Equivale a: %.1f km/L · Costo combustible: $%.3f/km",
            kmPerL,
            fuelCostPerKm
        )

        updateDailyOdometerCalculationsLive()
    }

    private fun updateDailyOdometerCalculationsLive() {
        val startKm = etDailyOdometerStart.text.toString().toDoubleOrNull() ?: 0.0
        val endKm = etDailyOdometerEnd.text.toString().toDoubleOrNull() ?: 0.0
        val fuelDollars = etDailyFuelDollars.text.toString().toDoubleOrNull() ?: 0.0
        val gallonPrice = etFuelPriceGallon.text.toString().toDoubleOrNull() ?: DEFAULT_FUEL_PRICE_GALLON.toDouble()

        val kmDriven = if (endKm > startKm) endKm - startKm else 0.0
        val gallonsLoaded = if (gallonPrice > 0.0) fuelDollars / gallonPrice else 0.0
        val costPerKm = if (kmDriven > 0.0 && fuelDollars > 0.0) fuelDollars / kmDriven else 0.0
        val kmPerGal = if (gallonsLoaded > 0.0 && kmDriven > 0.0) kmDriven / gallonsLoaded else 0.0

        if (startKm == 0.0 && endKm == 0.0 && fuelDollars == 0.0) {
            tvDailyLogCalculations.text = "📊 Ingresá tus km y combustible para ver el resumen del día."
            return
        }

        val sb = StringBuilder()
        if (kmDriven > 0.0) {
            sb.append(String.format(Locale.US, "🚗 Recorrido real hoy: %.1f km\n", kmDriven))
        } else if (startKm > 0.0 && endKm > 0.0 && endKm <= startKm) {
            sb.append("⚠️ El odómetro final debe ser mayor al inicial.\n")
        }
        if (fuelDollars > 0.0) {
            sb.append(String.format(Locale.US, "⛽ Gasolina cargada: $%.2f (~%.2f gal a $%.2f/gal)\n", fuelDollars, gallonsLoaded, gallonPrice))
        }
        if (kmDriven > 0.0 && fuelDollars > 0.0) {
            sb.append(String.format(Locale.US, "⚡ Costo nafta real: $%.3f/km · Rendimiento: %.1f km/gal", costPerKm, kmPerGal))
        } else if (kmDriven > 0.0) {
            val estimatedFuelCost = kmDriven * ((7.0 / 100.0) * (gallonPrice / CostConfiguration.LITERS_PER_GALLON))
            sb.append(String.format(Locale.US, "⚡ Gasto estimado nafta: $%.2f ($%.3f/km al 7.0 L/100km)", estimatedFuelCost, estimatedFuelCost / kmDriven))
        }

        tvDailyLogCalculations.text = sb.toString().trimEnd()
    }

    private fun saveDailyLog() {
        val startKm = etDailyOdometerStart.text.toString().toFloatOrNull() ?: 0f
        val endKm = etDailyOdometerEnd.text.toString().toFloatOrNull() ?: 0f
        val fuelDollars = etDailyFuelDollars.text.toString().toFloatOrNull() ?: 0f

        val todayDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().apply {
            putFloat(KEY_DAILY_ODOMETER_START, startKm)
            putFloat(KEY_DAILY_ODOMETER_END, endKm)
            putFloat(KEY_DAILY_FUEL_DOLLARS, fuelDollars)
            putString(KEY_DAILY_LOG_DATE, todayDate)
            apply()
        }

        val km = if (endKm > startKm) endKm - startKm else 0f
        Toast.makeText(this, "✅ Bitácora guardada: %.1f km hoy".format(Locale.US, km), Toast.LENGTH_SHORT).show()
        AppLogger.i("BITACORA", "💾 Bitácora guardada: start=$startKm, end=$endKm, diff=$km, fuel=$$fuelDollars")
    }

    private fun resetOperatingCostsToGrooveDefaults() {
        etFuelPriceGallon.setText(DEFAULT_FUEL_PRICE_GALLON.toString())
        etLitersPer100Km.setText(DEFAULT_LITERS_PER_100KM.toString())
        etMaintenanceCost.setText(DEFAULT_MAINTENANCE.toString())
        etDepreciationCost.setText(DEFAULT_DEPRECIATION.toString())
        etMinAcceptableRate.setText(DEFAULT_MIN_ACCEPTABLE_RATE.toString())
        etTargetHourly.setText(DEFAULT_TARGET_HOURLY.toString())
        etGreenThreshold.setText(DEFAULT_GREEN.toString())
        etMaxPickupMinutesDay.setText(DEFAULT_MAX_PICKUP_MINUTES_DAY.toString())
        etMaxPickupMinutesNight.setText(DEFAULT_MAX_PICKUP_MINUTES_NIGHT.toString())
        etMaxPickupDistanceKm.setText(DEFAULT_MAX_PICKUP_KM.toString())

        updateFuelCalculationsLive()

        val pricePerLiter = (DEFAULT_FUEL_PRICE_GALLON / CostConfiguration.LITERS_PER_GALLON).toFloat()
        val kmPerL = 100f / DEFAULT_LITERS_PER_100KM

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().apply {
            putFloat(KEY_FUEL_PRICE_GALLON, DEFAULT_FUEL_PRICE_GALLON)
            putFloat(KEY_LITERS_PER_100KM, DEFAULT_LITERS_PER_100KM)
            putFloat(KEY_FUEL_PRICE, pricePerLiter)
            putFloat(KEY_KM_PER_LITER, kmPerL)
            putFloat(KEY_MAINTENANCE, DEFAULT_MAINTENANCE)
            putFloat(KEY_DEPRECIATION, DEFAULT_DEPRECIATION)
            putFloat(KEY_MIN_ACCEPTABLE_RATE, DEFAULT_MIN_ACCEPTABLE_RATE)
            putFloat(KEY_TARGET_HOURLY, DEFAULT_TARGET_HOURLY)
            putFloat(KEY_GREEN, DEFAULT_GREEN)
            putInt(KEY_MAX_PICKUP_MINUTES_DAY, DEFAULT_MAX_PICKUP_MINUTES_DAY)
            putInt(KEY_MAX_PICKUP_MINUTES_NIGHT, DEFAULT_MAX_PICKUP_MINUTES_NIGHT)
            putFloat(KEY_MAX_PICKUP_KM, DEFAULT_MAX_PICKUP_KM)
            putInt(KEY_CONFIG_VERSION, CURRENT_CONFIG_VERSION)
            apply()
        }
        invalidateConfigCache()
    }

    private fun loadSavedConfig() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val version = prefs.getInt(KEY_CONFIG_VERSION, 0)
        if (version == 0) {
            // Primera instalación limpia: inicializar valores predeterminados de la Groove
            resetOperatingCostsToGrooveDefaults()
        } else if (version < CURRENT_CONFIG_VERSION) {
            // Actualización de la app: migración NO destructiva (preserva todas tus modificaciones)
            val editor = prefs.edit()
            if (!prefs.contains(KEY_FUEL_PRICE_GALLON)) {
                val existingPricePerLiter = prefs.getFloat(KEY_FUEL_PRICE, DEFAULT_FUEL_PRICE)
                val migratedGallon = (existingPricePerLiter * CostConfiguration.LITERS_PER_GALLON).toFloat()
                editor.putFloat(KEY_FUEL_PRICE_GALLON, migratedGallon)
            }
            if (!prefs.contains(KEY_LITERS_PER_100KM)) {
                val existingKmLiter = prefs.getFloat(KEY_KM_PER_LITER, DEFAULT_KM_PER_LITER)
                val migratedL100 = if (existingKmLiter > 0) (100f / existingKmLiter) else DEFAULT_LITERS_PER_100KM
                editor.putFloat(KEY_LITERS_PER_100KM, migratedL100)
            }
            if (version < 4) {
                val currentSavedGallon = prefs.getFloat(KEY_FUEL_PRICE_GALLON, 2.40f)
                if (currentSavedGallon == 2.40f) {
                    editor.putFloat(KEY_FUEL_PRICE_GALLON, DEFAULT_FUEL_PRICE_GALLON)
                    editor.putFloat(KEY_FUEL_PRICE, DEFAULT_FUEL_PRICE)
                }
            }
            editor.putInt(KEY_CONFIG_VERSION, CURRENT_CONFIG_VERSION)
            editor.apply()
        }

        // Cargar siempre los valores guardados por el usuario
        val gallon = prefs.getFloat(KEY_FUEL_PRICE_GALLON, DEFAULT_FUEL_PRICE_GALLON)
        val l100 = prefs.getFloat(KEY_LITERS_PER_100KM, DEFAULT_LITERS_PER_100KM)
        etFuelPriceGallon.setText(gallon.toString())
        etLitersPer100Km.setText(l100.toString())
        etMaintenanceCost.setText(prefs.getFloat(KEY_MAINTENANCE, DEFAULT_MAINTENANCE).toString())
        etDepreciationCost.setText(prefs.getFloat(KEY_DEPRECIATION, DEFAULT_DEPRECIATION).toString())
        etMinAcceptableRate.setText(prefs.getFloat(KEY_MIN_ACCEPTABLE_RATE, DEFAULT_MIN_ACCEPTABLE_RATE).toString())
        val savedTargetHourly = prefs.getFloat(KEY_TARGET_HOURLY, DEFAULT_TARGET_HOURLY)
        etTargetHourly.setText(savedTargetHourly.toString())
        etGreenThreshold.setText(prefs.getFloat(KEY_GREEN, DEFAULT_GREEN).toString())
        etMaxPickupMinutesDay.setText(prefs.getInt(KEY_MAX_PICKUP_MINUTES_DAY, DEFAULT_MAX_PICKUP_MINUTES_DAY).toString())
        etMaxPickupMinutesNight.setText(prefs.getInt(KEY_MAX_PICKUP_MINUTES_NIGHT, DEFAULT_MAX_PICKUP_MINUTES_NIGHT).toString())
        etMaxPickupDistanceKm.setText(prefs.getFloat(KEY_MAX_PICKUP_KM, DEFAULT_MAX_PICKUP_KM).toString())
        updateFuelCalculationsLive()

        val savedStartKm = prefs.getFloat(KEY_DAILY_ODOMETER_START, 0f)
        val savedEndKm = prefs.getFloat(KEY_DAILY_ODOMETER_END, 0f)
        val savedFuelDollars = prefs.getFloat(KEY_DAILY_FUEL_DOLLARS, 0f)
        if (savedStartKm > 0f) etDailyOdometerStart.setText(if (savedStartKm % 1 == 0f) savedStartKm.toInt().toString() else savedStartKm.toString())
        if (savedEndKm > 0f) etDailyOdometerEnd.setText(if (savedEndKm % 1 == 0f) savedEndKm.toInt().toString() else savedEndKm.toString())
        if (savedFuelDollars > 0f) etDailyFuelDollars.setText(String.format(Locale.US, "%.2f", savedFuelDollars))
        updateDailyOdometerCalculationsLive()

        etMinPassengerRating.setText(prefs.getFloat(KEY_MIN_RATING, SafetySecurityGuard.DEFAULT_MIN_RATING.toFloat()).toString())
        etMinPassengerTrips.setText(prefs.getInt(KEY_MIN_TRIPS, SafetySecurityGuard.DEFAULT_MIN_TRIPS).toString())
        switchRejectCash.isChecked = prefs.getBoolean(KEY_REJECT_CASH, true)
        switchRejectMultiStops.isChecked = prefs.getBoolean(KEY_REJECT_MULTI_STOPS, true)
        val defaultZones = SafetySecurityGuard.DEFAULT_QUITO_DANGER_ZONES.sorted().joinToString(", ")
        val rawDanger = prefs.getString(KEY_DANGER_ZONES, defaultZones) ?: defaultZones
        val dangerList = rawDanger.split(',').map { it.trim() }
            .filter { !it.equals("la tola", ignoreCase = true) && !it.equals("tola", ignoreCase = true) && !it.equals("carcelen", ignoreCase = true) && !it.equals("carcelen alto", ignoreCase = true) }
            .toMutableList()
        listOf("carcelen bajo", "san jose de moran", "jaime roldos", "la libertad", "cima de la libertad").forEach { zone ->
            if (dangerList.none { it.equals(zone, ignoreCase = true) }) {
                dangerList.add(zone)
            }
        }
        etDangerZones.setText(dangerList.joinToString(", "))

        val defaultGoodZones = SafetySecurityGuard.DEFAULT_QUITO_GOOD_ZONES.sorted().joinToString(", ")
        val rawGood = prefs.getString(KEY_GOOD_ZONES, defaultGoodZones) ?: defaultGoodZones
        val goodList = rawGood.split(',').map { it.trim() }.filter { it.isNotBlank() }.toMutableList()
        goodList.removeAll { 
            it.equals("aeropuerto", ignoreCase = true) || 
            it.equals("tababela", ignoreCase = true) || 
            it.equals("carcelen bajo", ignoreCase = true) ||
            it.equals("ponceano", ignoreCase = true) ||
            it.equals("ponceano alto", ignoreCase = true) ||
            it.equals("ponceano bajo", ignoreCase = true) ||
            it.equals("carcelen", ignoreCase = true) ||
            it.equals("carcelen alto", ignoreCase = true) ||
            it.equals("condado shopping", ignoreCase = true) ||
            it.equals("solca", ignoreCase = true) ||
            it.equals("el bosque", ignoreCase = true) ||
            it.equals("la floresta", ignoreCase = true) ||
            it.equals("floresta", ignoreCase = true) ||
            it.equals("la libertad", ignoreCase = true) ||
            it.equals("libertad", ignoreCase = true)
        }
        listOf("la carolina", "inaquito", "gonzalez suarez", "cumbaya", "el batan", "bellavista", "la mariscal", "plaza foch", "quicentro norte", "granda centeno", "monteserrin", "la tola", "itchimbia").forEach { zone ->
            if (goodList.none { it.equals(zone, ignoreCase = true) }) {
                goodList.add(zone)
            }
        }
        etGoodZones.setText(goodList.joinToString(", "))
        val defaultNoReturnZones = SafetySecurityGuard.DEFAULT_QUITO_NO_RETURN_ZONES.sorted().joinToString(", ")
        val rawNoReturn = prefs.getString(KEY_NO_RETURN_ZONES, defaultNoReturnZones) ?: defaultNoReturnZones
        val noReturnList = rawNoReturn.split(',', '\n', ';').map { it.trim() }.filter { it.isNotBlank() }.toMutableList()
        listOf("valle de los chillos", "los chillos", "conocoto", "sangolqui", "san rafael", "tumbaco", "el tingo", "alangasi").forEach { zone ->
            if (noReturnList.none { it.equals(zone, ignoreCase = true) }) {
                noReturnList.add(zone)
            }
        }
        etNoReturnZones.setText(noReturnList.joinToString(", "))
        switchExclusiveZoneMode.isChecked = prefs.getBoolean(KEY_EXCLUSIVE_ZONE_ENABLED, false)
        val defaultExclusiveZones = SafetySecurityGuard.DEFAULT_QUITO_EXCLUSIVE_ZONES.sorted().joinToString(", ")
        val rawExclusive = prefs.getString(KEY_EXCLUSIVE_ZONES, defaultExclusiveZones) ?: defaultExclusiveZones
        val exclusiveList = rawExclusive.split(',', '\n', ';').map { it.trim() }.filter { it.isNotBlank() }.toMutableList()
        exclusiveList.removeAll { it.equals("carcelen bajo", ignoreCase = true) || it.equals("comite del pueblo", ignoreCase = true) }
        listOf("cochapamba", "el pinar", "el pinar alto", "pinar alto", "san carlos").forEach { zone ->
            if (exclusiveList.none { it.equals(zone, ignoreCase = true) }) {
                exclusiveList.add(zone)
            }
        }
        etExclusiveZones.setText(exclusiveList.joinToString(", "))
        val defaultMountainZones = SafetySecurityGuard.DEFAULT_QUITO_MOUNTAIN_ZONES.sorted().joinToString(", ")
        etMountainZones.setText(prefs.getString(KEY_MOUNTAIN_ZONES, defaultMountainZones))
        etSupabaseUrl?.setText(prefs.getString(KEY_SUPABASE_URL, DEFAULT_SUPABASE_URL))
        etSupabaseKey?.setText(prefs.getString(KEY_SUPABASE_KEY, DEFAULT_SUPABASE_KEY))
    }

    private fun saveConfig() {
        val fuelGallon = etFuelPriceGallon.text.toString().toFloatOrNull() ?: DEFAULT_FUEL_PRICE_GALLON
        val litersPer100 = etLitersPer100Km.text.toString().toFloatOrNull() ?: DEFAULT_LITERS_PER_100KM
        val pricePerLiter = (fuelGallon / CostConfiguration.LITERS_PER_GALLON).toFloat()
        val kmPerLiter = if (litersPer100 > 0) (100f / litersPer100) else DEFAULT_KM_PER_LITER

        val maintenance = etMaintenanceCost.text.toString().toFloatOrNull() ?: DEFAULT_MAINTENANCE
        val depreciation = etDepreciationCost.text.toString().toFloatOrNull() ?: DEFAULT_DEPRECIATION
        val minRate = etMinAcceptableRate.text.toString().toFloatOrNull() ?: DEFAULT_MIN_ACCEPTABLE_RATE
        val targetHourly = etTargetHourly.text.toString().toFloatOrNull() ?: DEFAULT_TARGET_HOURLY
        val greenVal = etGreenThreshold.text.toString().toFloatOrNull() ?: DEFAULT_GREEN
        val maxPickupDay = etMaxPickupMinutesDay.text.toString().toIntOrNull() ?: DEFAULT_MAX_PICKUP_MINUTES_DAY
        val maxPickupNight = etMaxPickupMinutesNight.text.toString().toIntOrNull() ?: DEFAULT_MAX_PICKUP_MINUTES_NIGHT
        val maxPickupKm = etMaxPickupDistanceKm.text.toString().toFloatOrNull() ?: DEFAULT_MAX_PICKUP_KM
        val minRating = etMinPassengerRating.text.toString().toFloatOrNull() ?: SafetySecurityGuard.DEFAULT_MIN_RATING.toFloat()
        val minTrips = etMinPassengerTrips.text.toString().toIntOrNull() ?: SafetySecurityGuard.DEFAULT_MIN_TRIPS
        val rejectCash = switchRejectCash.isChecked
        val rejectMultiStops = switchRejectMultiStops.isChecked
        val dangerZones = etDangerZones.text.toString().trim()
        val goodZones = etGoodZones.text.toString().trim()
        val noReturnZones = etNoReturnZones.text.toString().trim()
        val exclusiveEnabled = switchExclusiveZoneMode.isChecked
        val exclusiveZones = etExclusiveZones.text.toString().trim()
        val mountainZones = etMountainZones.text.toString().trim()

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val supabaseUrl = etSupabaseUrl?.text?.toString()?.trim() ?: prefs.getString(KEY_SUPABASE_URL, DEFAULT_SUPABASE_URL) ?: DEFAULT_SUPABASE_URL
        val supabaseKey = etSupabaseKey?.text?.toString()?.trim() ?: prefs.getString(KEY_SUPABASE_KEY, DEFAULT_SUPABASE_KEY) ?: DEFAULT_SUPABASE_KEY

        prefs.edit().apply {
            putFloat(KEY_FUEL_PRICE_GALLON, fuelGallon)
            putFloat(KEY_LITERS_PER_100KM, litersPer100)
            putFloat(KEY_FUEL_PRICE, pricePerLiter)
            putFloat(KEY_KM_PER_LITER, kmPerLiter)
            putFloat(KEY_MAINTENANCE, maintenance)
            putFloat(KEY_DEPRECIATION, depreciation)
            putFloat(KEY_MIN_ACCEPTABLE_RATE, minRate)
            putFloat(KEY_TARGET_HOURLY, targetHourly)
            putFloat(KEY_GREEN, greenVal)
            putInt(KEY_MAX_PICKUP_MINUTES_DAY, maxPickupDay)
            putInt(KEY_MAX_PICKUP_MINUTES_NIGHT, maxPickupNight)
            putFloat(KEY_MAX_PICKUP_KM, maxPickupKm)
            putFloat(KEY_MIN_RATING, minRating)
            putInt(KEY_MIN_TRIPS, minTrips)
            putBoolean(KEY_REJECT_CASH, rejectCash)
            putBoolean(KEY_REJECT_MULTI_STOPS, rejectMultiStops)
            putString(KEY_DANGER_ZONES, dangerZones)
            putString(KEY_GOOD_ZONES, goodZones)
            putString(KEY_NO_RETURN_ZONES, noReturnZones)
            putBoolean(KEY_EXCLUSIVE_ZONE_ENABLED, exclusiveEnabled)
            putString(KEY_EXCLUSIVE_ZONES, exclusiveZones)
            putString(KEY_MOUNTAIN_ZONES, mountainZones)
            putString(KEY_SUPABASE_URL, supabaseUrl)
            putString(KEY_SUPABASE_KEY, supabaseKey)
            putInt(KEY_CONFIG_VERSION, CURRENT_CONFIG_VERSION)
            apply()
        }
        invalidateConfigCache()

        if (supabaseUrl.isNotBlank() && supabaseKey.isNotBlank()) {
            TripRepository(this).scheduleCloudSync()
        }

        Toast.makeText(this, "Configuración guardada con éxito", Toast.LENGTH_SHORT).show()
    }

    private fun observeTripHistory() {
        val dao = AppDatabase.getInstance(this).tripDao()
        lifecycleScope.launch {
            combine(
                dao.getTotalTripsCountFlow(),
                dao.getSyncedTripsCountFlow()
            ) { total, synced ->
                "Historial: $total viajes registrados ($synced sincronizados en Supabase)"
            }.collect { statusText ->
                tvSyncStatus.text = statusText
            }
        }
    }

    private fun observeLiveLogs() {
        lifecycleScope.launch {
            com.uberprofit.calculator.util.AppLogger.logsFlow.collect { logsText ->
                tvLiveLogs.text = logsText
                scrollLogs.post {
                    scrollLogs.fullScroll(android.view.View.FOCUS_DOWN)
                }
            }
        }
    }

    private fun openXiaomiPermissionsOrDetails() {
        val miuiIntent = Intent("miui.intent.action.APP_PERM_EDITOR").apply {
            setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
            putExtra("extra_pkgname", packageName)
        }
        try {
            startActivity(miuiIntent)
        } catch (e: Exception) {
            val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(fallback)
        }
    }

    private fun checkAndShowPreviousCrash() {
        val prefs = getSharedPreferences("UberDanCrashPrefs", Context.MODE_PRIVATE)
        val lastCrash = prefs.getString("last_crash", null)
        if (!lastCrash.isNullOrBlank()) {
            prefs.edit().remove("last_crash").apply()
            AppLogger.e("CRASH_PREVIO", lastCrash)
            AlertDialog.Builder(this)
                .setTitle("⚠️ Detalle del Cierre Inesperado")
                .setMessage("Se detectó el siguiente error al ejecutar la app:\n\n$lastCrash")
                .setPositiveButton("Copiar Detalle") { _, _ ->
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Crash Error", lastCrash))
                    Toast.makeText(this, "Error copiado al portapapeles 📋", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cerrar", null)
                .show()
        }
    }

    companion object {
        const val PREFS_NAME = "UberProfitPrefs"
        const val KEY_FUEL_PRICE = "fuel_price"
        const val KEY_KM_PER_LITER = "km_per_liter"
        const val KEY_MAINTENANCE = "maintenance_cost"
        const val KEY_DEPRECIATION = "depreciation_cost"
        const val KEY_MIN_ACCEPTABLE_RATE = "min_acceptable_rate"
        const val KEY_TARGET_HOURLY = "target_hourly"
        const val KEY_GREEN = "green_threshold"
        const val KEY_MIN_RATING = "min_passenger_rating"
        const val KEY_MIN_TRIPS = "min_passenger_trips"
        const val KEY_REJECT_CASH = "reject_cash"
        const val KEY_REJECT_MULTI_STOPS = "reject_multi_stops"
        const val KEY_DANGER_ZONES = "danger_zones"
        const val KEY_GOOD_ZONES = "good_zones"
        const val KEY_NO_RETURN_ZONES = "no_return_zones"
        const val KEY_EXCLUSIVE_ZONE_ENABLED = "exclusive_zone_enabled"
        const val KEY_EXCLUSIVE_ZONES = "exclusive_zones"
        const val KEY_MOUNTAIN_ZONES = "mountain_zones"
        const val KEY_SUPABASE_URL = "supabase_url"
        const val KEY_SUPABASE_KEY = "supabase_anon_key"
        const val DEFAULT_SUPABASE_URL = "https://lcvohyzphbatzzcokcsc.supabase.co"
        const val DEFAULT_SUPABASE_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Imxjdm9oeXpwaGJhdHp6Y29rY3NjIiwicm9sZSI6ImFub24iLCJpYXQiOjE3ODk0MTczMTgsImV4cCI6MjEwNDk5MzMxOH0.2mEyIAJyUPK1SjLtDVqyfXP5AADzsL6AkMuMseuuNuo"

        const val KEY_CONFIG_VERSION = "config_version"
        const val CURRENT_CONFIG_VERSION = 4

        const val KEY_FUEL_PRICE_GALLON = "fuel_price_gallon"
        const val KEY_LITERS_PER_100KM = "liters_per_100km"

        const val KEY_DAILY_ODOMETER_START = "daily_odometer_start"
        const val KEY_DAILY_ODOMETER_END = "daily_odometer_end"
        const val KEY_DAILY_FUEL_DOLLARS = "daily_fuel_dollars"
        const val KEY_DAILY_LOG_DATE = "daily_log_date"

        const val DEFAULT_FUEL_PRICE_GALLON = 3.21f  // Gasolina Extra Ecuador ($3.21/galón oficial)
        const val DEFAULT_LITERS_PER_100KM = 7.0f    // Chevrolet Groove 1.5L (7.0 L/100km en tablero)
        const val DEFAULT_FUEL_PRICE = 0.848f        // Equivalente $/L (3.21 / 3.78541)
        const val DEFAULT_KM_PER_LITER = 14.3f       // Equivalente km/L (100 / 7.0)
        const val DEFAULT_MAINTENANCE = 0.035f       // Mantenimiento preventivo ($0.035/km)
        const val DEFAULT_DEPRECIATION = 0.025f      // Amortización / neumáticos ($0.025/km)
        const val DEFAULT_MIN_ACCEPTABLE_RATE = 0.35f // Piso mínimo neto ($0.35/km)
        const val DEFAULT_TARGET_HOURLY = 8.0f       // Meta horaria ($8.00/h)
        const val DEFAULT_ORANGE = 0.45f             // Tarifa buena ($0.45/km)
        const val DEFAULT_GREEN = 0.60f              // Tarifa excelente ($0.60/km)
        const val KEY_MAX_PICKUP_MINUTES_DAY = "max_pickup_minutes_day"
        const val KEY_MAX_PICKUP_MINUTES_NIGHT = "max_pickup_minutes_night"
        const val KEY_MAX_PICKUP_KM = "max_pickup_km"
        const val DEFAULT_MAX_PICKUP_MINUTES_DAY = 10
        const val DEFAULT_MAX_PICKUP_MINUTES_NIGHT = 14
        const val DEFAULT_MAX_PICKUP_KM = 2.5f

        @Volatile
        private var cachedCostConfig: CostConfiguration? = null

        @Volatile
        private var cachedSafetyGuard: SafetySecurityGuard? = null

        fun invalidateConfigCache() {
            cachedCostConfig = null
            cachedSafetyGuard = null
        }

        fun getCostConfig(context: Context): CostConfiguration {
            cachedCostConfig?.let { return it }
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val gallonPrice = prefs.getFloat(KEY_FUEL_PRICE_GALLON, DEFAULT_FUEL_PRICE_GALLON).toDouble()
            val litersPer100 = prefs.getFloat(KEY_LITERS_PER_100KM, DEFAULT_LITERS_PER_100KM).toDouble()
            val pricePerLiter = if (gallonPrice > 0.0) gallonPrice / CostConfiguration.LITERS_PER_GALLON else prefs.getFloat(KEY_FUEL_PRICE, DEFAULT_FUEL_PRICE).toDouble()
            val kmPerL = if (litersPer100 > 0.0) 100.0 / litersPer100 else prefs.getFloat(KEY_KM_PER_LITER, DEFAULT_KM_PER_LITER).toDouble()
            val savedHourly = prefs.getFloat(KEY_TARGET_HOURLY, DEFAULT_TARGET_HOURLY)
            val effectiveHourly = savedHourly.toDouble()
            val maxPickupDay = prefs.getInt(KEY_MAX_PICKUP_MINUTES_DAY, DEFAULT_MAX_PICKUP_MINUTES_DAY)
            val maxPickupNight = prefs.getInt(KEY_MAX_PICKUP_MINUTES_NIGHT, DEFAULT_MAX_PICKUP_MINUTES_NIGHT)
            val maxPickupKm = prefs.getFloat(KEY_MAX_PICKUP_KM, DEFAULT_MAX_PICKUP_KM).toDouble()

            val config = CostConfiguration(
                fuelPricePerLiter = pricePerLiter,
                kmPerLiter = kmPerL,
                fuelPricePerGallon = gallonPrice,
                litersPer100Km = litersPer100,
                maintenanceCostPerKm = prefs.getFloat(KEY_MAINTENANCE, DEFAULT_MAINTENANCE).toDouble(),
                depreciationCostPerKm = prefs.getFloat(KEY_DEPRECIATION, DEFAULT_DEPRECIATION).toDouble(),
                minAcceptableRatePerKm = prefs.getFloat(KEY_MIN_ACCEPTABLE_RATE, DEFAULT_MIN_ACCEPTABLE_RATE).toDouble(),
                targetHourlyRate = effectiveHourly,
                greenRatePerKm = prefs.getFloat(KEY_GREEN, DEFAULT_GREEN).toDouble(),
                maxPickupMinutesDay = maxPickupDay,
                maxPickupMinutesNight = maxPickupNight,
                maxPickupDistanceKm = maxPickupKm
            )
            cachedCostConfig = config
            return config
        }

        fun getSafetyGuard(context: Context): SafetySecurityGuard {
            cachedSafetyGuard?.let { return it }
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val minRating = prefs.getFloat(KEY_MIN_RATING, SafetySecurityGuard.DEFAULT_MIN_RATING.toFloat()).toDouble()
            val minTrips = prefs.getInt(KEY_MIN_TRIPS, SafetySecurityGuard.DEFAULT_MIN_TRIPS)
            val rejectCash = prefs.getBoolean(KEY_REJECT_CASH, true)
            val rejectMultiStops = prefs.getBoolean(KEY_REJECT_MULTI_STOPS, true)
            val zonesString = prefs.getString(KEY_DANGER_ZONES, null)
            val parsedZones = (SafetySecurityGuard.parseZones(zonesString)
                .filter { !it.equals("la tola", ignoreCase = true) && !it.equals("tola", ignoreCase = true) && !it.equals("carcelen", ignoreCase = true) && !it.equals("carcelen alto", ignoreCase = true) }
                .toSet() + setOf("carcelen bajo", "san jose de moran", "jaime roldos", "la libertad", "cima de la libertad", "libertad"))
            val goodZonesString = prefs.getString(KEY_GOOD_ZONES, null)
            val parsedGoodZones = (SafetySecurityGuard.parseGoodZones(goodZonesString) +
                setOf("la tola", "tola", "itchimbia", "ichimbia", "la carolina", "inaquito", "gonzalez suarez", "cumbaya", "el batan", "bellavista", "la mariscal", "plaza foch", "quicentro norte", "granda centeno", "monteserrin", "la floresta", "la pradera", "ponceano alto", "carcelen alto"))
                .filter { 
                    !it.equals("aeropuerto", ignoreCase = true) && 
                    !it.equals("tababela", ignoreCase = true) && 
                    !it.equals("carcelen bajo", ignoreCase = true) &&
                    !it.equals("la libertad", ignoreCase = true) &&
                    !it.equals("libertad", ignoreCase = true)
                }
                .toSet()
            val noReturnZonesString = prefs.getString(KEY_NO_RETURN_ZONES, null)
            val parsedNoReturnZones = (SafetySecurityGuard.parseNoReturnZones(noReturnZonesString) +
                setOf("valle de los chillos", "los chillos", "conocoto", "sangolqui", "san rafael", "tumbaco", "el tingo", "alangasi"))
                .toSet()
            val exclusiveEnabled = prefs.getBoolean(KEY_EXCLUSIVE_ZONE_ENABLED, false)
            val exclusiveZonesString = prefs.getString(KEY_EXCLUSIVE_ZONES, null)
            val parsedExclusiveZones = (SafetySecurityGuard.parseExclusiveZones(exclusiveZonesString) +
                setOf("cochapamba", "el pinar", "el pinar alto", "pinar alto", "san carlos"))
                .filter { !it.equals("carcelen bajo", ignoreCase = true) && !it.equals("comite del pueblo", ignoreCase = true) }
                .toSet()
            val mountainZonesString = prefs.getString(KEY_MOUNTAIN_ZONES, null)
            val parsedMountainZones = SafetySecurityGuard.parseMountainZones(mountainZonesString)
                .filter { !it.equals("la tola", ignoreCase = true) && !it.equals("itchimbia", ignoreCase = true) }
                .toSet()

            val guard = SafetySecurityGuard(
                minPassengerRating = minRating,
                minPassengerTrips = minTrips,
                rejectCash = rejectCash,
                rejectMultipleStops = rejectMultiStops,
                dangerZones = parsedZones,
                goodZones = parsedGoodZones,
                mountainZones = parsedMountainZones,
                noReturnZones = parsedNoReturnZones,
                exclusiveZoneEnabled = exclusiveEnabled,
                exclusiveZones = parsedExclusiveZones
            )
            cachedSafetyGuard = guard
            return guard
        }
    }
}
