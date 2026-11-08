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
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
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
import com.google.android.material.slider.RangeSlider
import com.uberprofit.calculator.BuildConfig
import com.uberprofit.calculator.R
import com.uberprofit.calculator.data.remote.SupabaseClient
import com.uberprofit.calculator.data.remote.SupabaseConfig
import com.uberprofit.calculator.data.remote.SupabaseFeedbackPayload
import com.uberprofit.calculator.data.remote.SupabaseDriverShiftPayload
import com.uberprofit.calculator.domain.CostConfiguration
import com.uberprofit.calculator.domain.OperationMode
import com.uberprofit.calculator.domain.OperationModeConfig
import com.uberprofit.calculator.domain.SafetySecurityGuard
import com.uberprofit.calculator.domain.analytics.CalibratedRecommendation
import com.uberprofit.calculator.domain.analytics.DecisionAuditResult
import com.uberprofit.calculator.domain.analytics.RealisticParametersCalibrator
import com.uberprofit.calculator.domain.analytics.TripDecisionAuditor
import com.uberprofit.calculator.domain.analytics.TripOfferSample
import com.uberprofit.calculator.domain.analytics.ZoneProfitAnalytics
import com.uberprofit.calculator.domain.analytics.ZoneProfitMetric
import com.uberprofit.calculator.service.ScreenOcrService
import com.uberprofit.calculator.service.UberAccessibilityService
import com.uberprofit.calculator.util.AppLogger
import kotlinx.coroutines.Dispatchers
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
    private lateinit var scrollTabFiltros: ScrollView
    private lateinit var scrollTabZonas: ScrollView
    private lateinit var scrollTabAjustes: ScrollView
    private lateinit var scrollTabAnalytics: ScrollView
    private lateinit var cardPermissionWarning: View
    private lateinit var tvAssistantStatusChip: TextView
    private lateinit var btnHelp: Button
    private lateinit var btnHeaderAjustes: Button
    private lateinit var btnToggleDiagnostics: View
    private lateinit var layoutDiagnosticsContent: View
    private lateinit var tvToggleDiagnosticsIcon: TextView

    // Master Activation & Mode Views
    private lateinit var tvBotStatusBadge: TextView
    private lateinit var tvBotStatusTitle: TextView
    private lateinit var tvBotStatusSubtitle: TextView
    private lateinit var tvModeHelp: View
    private lateinit var btnModeRendimiento: TextView
    private lateinit var btnModeVelocidad: TextView
    private lateinit var btnModeDestino: TextView
    private lateinit var tvModeDescription: TextView
    private lateinit var cardContextualDestino: View
    private lateinit var cardContextualVelocidad: View
    private lateinit var cardContextualRendimiento: View
    private lateinit var spSavedDestinations: Spinner
    private lateinit var etMaxDestinationDeviationKm: EditText
    private lateinit var etMaxSpeedPickupMinutes: EditText
    private lateinit var etMaxSpeedPickupDistanceKm: EditText
    private lateinit var etQuickMinRate: EditText

    // Rendimiento Views
    private lateinit var tvRendimientoPriceValue: TextView
    private lateinit var sliderRendimientoPrice: RangeSlider
    private lateinit var tvRendimientoHourlyValue: TextView
    private lateinit var sliderRendimientoHourly: RangeSlider
    private lateinit var switchLimitPickupRendimiento: SwitchCompat
    private lateinit var layoutRendimientoPickup: View
    private lateinit var tvRendimientoPickupValue: TextView
    private lateinit var sliderRendimientoPickup: RangeSlider
    private lateinit var tvRendimientoTripValue: TextView
    private lateinit var sbRendimientoTrip: SeekBar
    private lateinit var tvRendimientoSpeedValue: TextView
    private lateinit var sbRendimientoSpeed: SeekBar
    private lateinit var tvRendimientoPriceHelp: View
    private lateinit var tvRendimientoHourlyHelp: View
    private lateinit var tvRendimientoPickupHelp: View
    private lateinit var tvRendimientoTripHelp: View
    private lateinit var tvRendimientoSpeedHelp: View

    // Velocidad Views
    private lateinit var tvVelocidadHourlyValue: TextView
    private lateinit var sbVelocidadHourly: SeekBar
    private lateinit var switchLimitPickupVelocidad: SwitchCompat
    private lateinit var layoutVelocidadPickup: View
    private lateinit var tvVelocidadPickupValue: TextView
    private lateinit var sbVelocidadPickup: SeekBar
    private lateinit var tvVelocidadTotalTimeValue: TextView
    private lateinit var sbVelocidadTotalTime: SeekBar
    private lateinit var tvVelocidadHourlyHelp: View
    private lateinit var tvVelocidadPickupHelp: View
    private lateinit var tvVelocidadTotalTimeHelp: View

    // Live OCR Console Views
    private lateinit var scrollMainLogs: ScrollView
    private lateinit var tvMainLiveLogs: TextView
    private lateinit var btnClearMainLogs: Button
    private lateinit var btnCopyMainLogs: Button

    // Analytics Views
    private lateinit var tvAnalyticsOffersCount: TextView
    private lateinit var tvAnalyticsAvgRate: TextView
    private lateinit var tvAnalyticsEfficiencyScore: TextView
    private lateinit var btnRefreshAnalytics: Button
    private lateinit var tvCalibratorRationale: TextView
    private lateinit var tvCalibratorPrice: TextView
    private lateinit var tvCalibratorPickup: TextView
    private lateinit var tvCalibratorSpeed: TextView
    private lateinit var btnApplyCalibratedSettings: Button
    private lateinit var tvAuditScoreBadge: TextView
    private lateinit var tvAuditSummaryText: TextView
    private lateinit var layoutAuditedTripsContainer: LinearLayout
    private lateinit var layoutTopZonesContainer: LinearLayout
    private lateinit var tvTopZonesCount: TextView
    private var latestCalibratedRecommendation: CalibratedRecommendation? = null

    private var currentOperationMode: OperationMode = OperationMode.DEFAULT

    // Feedback Views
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
        scrollTabFiltros = findViewById(R.id.scrollTabFiltros)
        scrollTabZonas = findViewById(R.id.scrollTabZonas)
        scrollTabAjustes = findViewById(R.id.scrollTabAjustes)
        scrollTabAnalytics = findViewById(R.id.scrollTabAnalytics)
        cardPermissionWarning = findViewById(R.id.cardPermissionWarning)
        tvAssistantStatusChip = findViewById(R.id.tvAssistantStatusChip)
        btnHelp = findViewById(R.id.btnHelp)
        btnHeaderAjustes = findViewById(R.id.btnHeaderAjustes)
        btnToggleDiagnostics = findViewById(R.id.btnToggleDiagnostics)
        layoutDiagnosticsContent = findViewById(R.id.layoutDiagnosticsContent)
        tvToggleDiagnosticsIcon = findViewById(R.id.tvToggleDiagnosticsIcon)

        // Master Activation & Mode Views Binding
        tvBotStatusBadge = findViewById(R.id.tvBotStatusBadge)
        tvBotStatusTitle = findViewById(R.id.tvBotStatusTitle)
        tvBotStatusSubtitle = findViewById(R.id.tvBotStatusSubtitle)
        tvModeHelp = findViewById(R.id.tvModeHelp)
        btnModeRendimiento = findViewById(R.id.btnModeRendimiento)
        btnModeVelocidad = findViewById(R.id.btnModeVelocidad)
        btnModeDestino = findViewById(R.id.btnModeDestino)
        tvModeDescription = findViewById(R.id.tvModeDescription)
        cardContextualDestino = findViewById(R.id.cardContextualDestino)
        cardContextualVelocidad = findViewById(R.id.cardContextualVelocidad)
        cardContextualRendimiento = findViewById(R.id.cardContextualRendimiento)
        spSavedDestinations = findViewById(R.id.spSavedDestinations)
        etMaxDestinationDeviationKm = findViewById(R.id.etMaxDestinationDeviationKm)
        etMaxSpeedPickupMinutes = findViewById(R.id.etMaxSpeedPickupMinutes)
        etMaxSpeedPickupDistanceKm = findViewById(R.id.etMaxSpeedPickupDistanceKm)
        etQuickMinRate = findViewById(R.id.etQuickMinRate)

        // Rendimiento SeekBars Binding
        tvRendimientoPriceValue = findViewById(R.id.tvRendimientoPriceValue)
        sliderRendimientoPrice = findViewById(R.id.sliderRendimientoPrice)
        tvRendimientoHourlyValue = findViewById(R.id.tvRendimientoHourlyValue)
        sliderRendimientoHourly = findViewById(R.id.sliderRendimientoHourly)
        switchLimitPickupRendimiento = findViewById(R.id.switchLimitPickupRendimiento)
        layoutRendimientoPickup = findViewById(R.id.layoutRendimientoPickup)
        tvRendimientoPickupValue = findViewById(R.id.tvRendimientoPickupValue)
        sliderRendimientoPickup = findViewById(R.id.sliderRendimientoPickup)
        tvRendimientoTripValue = findViewById(R.id.tvRendimientoTripValue)
        sbRendimientoTrip = findViewById(R.id.sbRendimientoTrip)
        tvRendimientoSpeedValue = findViewById(R.id.tvRendimientoSpeedValue)
        sbRendimientoSpeed = findViewById(R.id.sbRendimientoSpeed)
        tvRendimientoPriceHelp = findViewById(R.id.tvRendimientoPriceHelp)
        tvRendimientoHourlyHelp = findViewById(R.id.tvRendimientoHourlyHelp)
        tvRendimientoPickupHelp = findViewById(R.id.tvRendimientoPickupHelp)
        tvRendimientoTripHelp = findViewById(R.id.tvRendimientoTripHelp)
        tvRendimientoSpeedHelp = findViewById(R.id.tvRendimientoSpeedHelp)

        // Velocidad SeekBars Binding
        tvVelocidadHourlyValue = findViewById(R.id.tvVelocidadHourlyValue)
        sbVelocidadHourly = findViewById(R.id.sbVelocidadHourly)
        switchLimitPickupVelocidad = findViewById(R.id.switchLimitPickupVelocidad)
        layoutVelocidadPickup = findViewById(R.id.layoutVelocidadPickup)
        tvVelocidadPickupValue = findViewById(R.id.tvVelocidadPickupValue)
        sbVelocidadPickup = findViewById(R.id.sbVelocidadPickup)
        tvVelocidadTotalTimeValue = findViewById(R.id.tvVelocidadTotalTimeValue)
        sbVelocidadTotalTime = findViewById(R.id.sbVelocidadTotalTime)
        tvVelocidadHourlyHelp = findViewById(R.id.tvVelocidadHourlyHelp)
        tvVelocidadPickupHelp = findViewById(R.id.tvVelocidadPickupHelp)
        tvVelocidadTotalTimeHelp = findViewById(R.id.tvVelocidadTotalTimeHelp)

        // Live OCR Console Binding
        scrollMainLogs = findViewById(R.id.scrollMainLogs)
        tvMainLiveLogs = findViewById(R.id.tvMainLiveLogs)
        btnClearMainLogs = findViewById(R.id.btnClearMainLogs)
        btnCopyMainLogs = findViewById(R.id.btnCopyMainLogs)

        btnClearMainLogs.setOnClickListener {
            com.uberprofit.calculator.util.AppLogger.clear()
            Toast.makeText(this, "Consola limpiada 🧼", Toast.LENGTH_SHORT).show()
        }

        btnCopyMainLogs.setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Danub Logs", tvMainLiveLogs.text))
            Toast.makeText(this, "Logs copiados al portapapeles 📋", Toast.LENGTH_SHORT).show()
        }

        // Analytics Views Binding
        tvAnalyticsOffersCount = findViewById(R.id.tvAnalyticsOffersCount)
        tvAnalyticsAvgRate = findViewById(R.id.tvAnalyticsAvgRate)
        tvAnalyticsEfficiencyScore = findViewById(R.id.tvAnalyticsEfficiencyScore)
        btnRefreshAnalytics = findViewById(R.id.btnRefreshAnalytics)
        tvCalibratorRationale = findViewById(R.id.tvCalibratorRationale)
        tvCalibratorPrice = findViewById(R.id.tvCalibratorPrice)
        tvCalibratorPickup = findViewById(R.id.tvCalibratorPickup)
        tvCalibratorSpeed = findViewById(R.id.tvCalibratorSpeed)
        btnApplyCalibratedSettings = findViewById(R.id.btnApplyCalibratedSettings)
        tvAuditScoreBadge = findViewById(R.id.tvAuditScoreBadge)
        tvAuditSummaryText = findViewById(R.id.tvAuditSummaryText)
        layoutAuditedTripsContainer = findViewById(R.id.layoutAuditedTripsContainer)
        layoutTopZonesContainer = findViewById(R.id.layoutTopZonesContainer)
        tvTopZonesCount = findViewById(R.id.tvTopZonesCount)

        btnRefreshAnalytics.setOnClickListener {
            loadAnalyticsDashboard()
        }

        btnApplyCalibratedSettings.setOnClickListener {
            applyCalibratedRecommendation()
        }

        bottomNavigation.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_turno -> {
                    scrollTabTurno.visibility = View.VISIBLE
                    scrollTabFiltros.visibility = View.GONE
                    scrollTabZonas.visibility = View.GONE
                    scrollTabAnalytics.visibility = View.GONE
                    scrollTabAjustes.visibility = View.GONE
                    true
                }
                R.id.nav_filtros -> {
                    scrollTabTurno.visibility = View.GONE
                    scrollTabFiltros.visibility = View.VISIBLE
                    scrollTabZonas.visibility = View.GONE
                    scrollTabAnalytics.visibility = View.GONE
                    scrollTabAjustes.visibility = View.GONE
                    true
                }
                R.id.nav_zonas -> {
                    scrollTabTurno.visibility = View.GONE
                    scrollTabFiltros.visibility = View.GONE
                    scrollTabZonas.visibility = View.VISIBLE
                    scrollTabAnalytics.visibility = View.GONE
                    scrollTabAjustes.visibility = View.GONE
                    true
                }
                R.id.nav_analytics -> {
                    scrollTabTurno.visibility = View.GONE
                    scrollTabFiltros.visibility = View.GONE
                    scrollTabZonas.visibility = View.GONE
                    scrollTabAnalytics.visibility = View.VISIBLE
                    scrollTabAjustes.visibility = View.GONE
                    loadAnalyticsDashboard()
                    true
                }
                R.id.nav_ajustes -> {
                    scrollTabTurno.visibility = View.GONE
                    scrollTabFiltros.visibility = View.GONE
                    scrollTabZonas.visibility = View.GONE
                    scrollTabAnalytics.visibility = View.GONE
                    scrollTabAjustes.visibility = View.VISIBLE
                    true
                }
                else -> false
            }
        }

        btnHeaderAjustes.setOnClickListener {
            bottomNavigation.selectedItemId = R.id.nav_ajustes
        }

        btnModeRendimiento.setOnClickListener {
            applyOperationMode(OperationMode.RENDIMIENTO)
        }
        btnModeVelocidad.setOnClickListener {
            applyOperationMode(OperationMode.VELOCIDAD)
        }
        btnModeDestino.setOnClickListener {
            applyOperationMode(OperationMode.DESTINO)
        }

        tvModeHelp.setOnClickListener {
            showModeHelpDialog()
        }

        setupDestinationSpinner()
        setupQuickRateSync()
        setupRendimientoSeekBars()
        setupVelocidadSeekBars()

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
                showShiftFeasibilityDialog {
                    val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    mediaProjectionLauncher.launch(projectionManager.createScreenCaptureIntent())
                }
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
                        pillColor = COLOR_HEX_MUTED,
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
                tvScreenshotStatus.setTextColor(COLOR_HEX_ACTIVE)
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
                            tvScreenshotStatus.setTextColor(COLOR_HEX_MUTED)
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

    override fun onResume() {
        super.onResume()
        updatePermissionStatus()
        updateShiftInfoDisplay()
        checkAndRetryPendingShiftSync()
        ScreenOcrService.flushOfflineTrips(this)
        if (Settings.canDrawOverlays(this)) {
            OverlayManager.getInstance(this).ensureHudAttached()
        }
    }

    private fun updatePermissionStatus() {
        val hasOverlay = Settings.canDrawOverlays(this)
        if (hasOverlay) {
            tvOverlayStatus.text = "Ventana Flotante: Concedido ✅"
            tvOverlayStatus.setTextColor(COLOR_HEX_ACTIVE)
        } else {
            tvOverlayStatus.text = "Ventana Flotante: Pendiente ❌"
            tvOverlayStatus.setTextColor(COLOR_HEX_INACTIVE)
        }

        val hasAccessibility = isAccessibilityServiceEnabled()
        if (hasAccessibility) {
            tvAccessibilityStatus.text = "Servicio Accesibilidad: Activo ✅"
            tvAccessibilityStatus.setTextColor(COLOR_HEX_ACTIVE)
        } else {
            tvAccessibilityStatus.text = "Servicio Accesibilidad: Desactivado ❌"
            tvAccessibilityStatus.setTextColor(COLOR_HEX_INACTIVE)
        }

        if (ScreenOcrService.isServiceRunning) {
            tvOcrStatus.text = "Lector OCR: Activo y Escaneando ✅"
            tvOcrStatus.setTextColor(COLOR_HEX_ACTIVE)
            btnOcrPermission.text = "🛑 DETENER"
            btnOcrPermission.backgroundTintList = STATE_LIST_STOP
        } else {
            tvOcrStatus.text = "Lector OCR: Inactivo ⭕"
            tvOcrStatus.setTextColor(COLOR_HEX_WARNING)
            btnOcrPermission.text = "▶ INICIAR"
            btnOcrPermission.backgroundTintList = STATE_LIST_ACTIVE
        }

        val allOk = hasOverlay && hasAccessibility && ScreenOcrService.isServiceRunning
        if (allOk) {
            cardPermissionWarning.visibility = View.GONE
            tvAssistantStatusChip.text = "🟢 ACTIVO"
            tvAssistantStatusChip.backgroundTintList = STATE_LIST_ACTIVE
            tvBotStatusBadge.text = getString(R.string.bot_status_active)
            tvBotStatusBadge.setTextColor(COLOR_HEX_ACTIVE)
            tvBotStatusTitle.text = getString(R.string.bot_title_activated)
            tvBotStatusSubtitle.text = "Asistente escaneando ofertas en pantalla automáticamente."
            btnOcrPermission.text = getString(R.string.btn_stop_bot)
            btnOcrPermission.backgroundTintList = STATE_LIST_STOP
        } else if (hasOverlay && hasAccessibility) {
            cardPermissionWarning.visibility = View.GONE
            tvAssistantStatusChip.text = "⭕ INICIAR"
            tvAssistantStatusChip.backgroundTintList = STATE_LIST_WARNING
            tvBotStatusBadge.text = getString(R.string.bot_status_touch_to_activate)
            tvBotStatusBadge.setTextColor(COLOR_HEX_WARNING)
            tvBotStatusTitle.text = getString(R.string.bot_title_deactivated)
            tvBotStatusSubtitle.text = "Toca para activar el asistente de análisis automático de viajes."
            btnOcrPermission.text = getString(R.string.btn_activate_bot)
            btnOcrPermission.backgroundTintList = STATE_LIST_START
        } else {
            cardPermissionWarning.visibility = View.VISIBLE
            tvAssistantStatusChip.text = "⚠️ PERMISOS"
            tvAssistantStatusChip.backgroundTintList = STATE_LIST_DANGER
            tvBotStatusBadge.text = getString(R.string.bot_status_permissions_needed)
            tvBotStatusBadge.setTextColor(COLOR_HEX_DANGER)
            tvBotStatusTitle.text = getString(R.string.bot_title_permissions_pending)
            tvBotStatusSubtitle.text = "Concedé ventana flotante y accesibilidad para continuar."
            btnOcrPermission.text = getString(R.string.btn_activate_bot)
            btnOcrPermission.backgroundTintList = STATE_LIST_START
        }
    }

    private fun applyOperationMode(mode: OperationMode, saveToPrefs: Boolean = true) {
        currentOperationMode = mode

        // Update mode pill backgrounds
        btnModeRendimiento.setBackgroundResource(
            if (mode == OperationMode.RENDIMIENTO) R.drawable.bg_mode_pill_rendimiento_selected
            else R.drawable.bg_mode_pill_unselected
        )
        btnModeRendimiento.setTextColor(
            if (mode == OperationMode.RENDIMIENTO) Color.WHITE
            else COLOR_HEX_SECONDARY
        )

        btnModeVelocidad.setBackgroundResource(
            if (mode == OperationMode.VELOCIDAD) R.drawable.bg_mode_pill_velocidad_selected
            else R.drawable.bg_mode_pill_unselected
        )
        btnModeVelocidad.setTextColor(
            if (mode == OperationMode.VELOCIDAD) Color.WHITE
            else COLOR_HEX_SECONDARY
        )

        btnModeDestino.setBackgroundResource(
            if (mode == OperationMode.DESTINO) R.drawable.bg_mode_pill_destino_selected
            else R.drawable.bg_mode_pill_unselected
        )
        btnModeDestino.setTextColor(
            if (mode == OperationMode.DESTINO) Color.WHITE
            else COLOR_HEX_SECONDARY
        )

        // Update description caption
        tvModeDescription.text = mode.description

        // Update contextual cards visibility
        cardContextualRendimiento.visibility = if (mode == OperationMode.RENDIMIENTO) View.VISIBLE else View.GONE
        cardContextualVelocidad.visibility = if (mode == OperationMode.VELOCIDAD) View.VISIBLE else View.GONE
        cardContextualDestino.visibility = if (mode == OperationMode.DESTINO) View.VISIBLE else View.GONE

        if (saveToPrefs) {
            val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putString(KEY_OPERATION_MODE, mode.id).apply()
            invalidateConfigCache()
            OverlayManager.getInstance(this).updateModeBorder()
            Toast.makeText(this, "Modo ${mode.title} activado 🎯", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showModeHelpDialog() {
        AlertDialog.Builder(this)
            .setTitle("🎯 Modos de Operación")
            .setMessage(
                "• 🟢 Rendimiento:\nPrioriza el margen neto de cada carrera ($/km y $/h). Ideal para trabajar con calma y maximizar el rendimiento de la nafta.\n\n" +
                "• 🔵 Velocidad:\nPrioriza viajes con recogida inmediata (<5 min) y distancias cortas. Ideal para horas de alta demanda o rotación rápida.\n\n" +
                "• 🟠 Destino:\nSolo admite carreras que terminen cerca de tu destino guardado (ej. Casa). Ideal al final del turno para no regresar vacío."
            )
            .setPositiveButton("Entendido", null)
            .show()
    }

    private fun setupDestinationSpinner() {
        val destAdapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            OperationModeConfig.DEFAULT_SAVED_DESTINATIONS
        )
        spSavedDestinations.adapter = destAdapter

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedDest = prefs.getString(KEY_SELECTED_DESTINATION, "Casa") ?: "Casa"
        val destIdx = OperationModeConfig.DEFAULT_SAVED_DESTINATIONS.indexOf(savedDest)
        if (destIdx >= 0) {
            spSavedDestinations.setSelection(destIdx)
        }

        spSavedDestinations.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val selected = OperationModeConfig.DEFAULT_SAVED_DESTINATIONS.getOrNull(position) ?: "Casa"
                prefs.edit().putString(KEY_SELECTED_DESTINATION, selected).apply()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        etMaxDestinationDeviationKm.doAfterTextChanged { text ->
            val num = text?.toString()?.toFloatOrNull() ?: 2.0f
            prefs.edit().putFloat(KEY_MAX_DESTINATION_DEVIATION, num).apply()
        }

        etMaxSpeedPickupMinutes.doAfterTextChanged { text ->
            val num = text?.toString()?.toIntOrNull() ?: 5
            prefs.edit().putInt(KEY_MAX_SPEED_PICKUP_MINUTES, num).apply()
        }

        etMaxSpeedPickupDistanceKm.doAfterTextChanged { text ->
            val num = text?.toString()?.toFloatOrNull() ?: 1.8f
            prefs.edit().putFloat(KEY_MAX_SPEED_PICKUP_KM, num).apply()
        }
    }

    private fun setupQuickRateSync() {
        etQuickMinRate.doAfterTextChanged { text ->
            val textStr = text?.toString()?.trim() ?: ""
            if (etMinAcceptableRate.text.toString().trim() != textStr) {
                etMinAcceptableRate.setText(textStr)
                val num = textStr.toFloatOrNull() ?: DEFAULT_MIN_ACCEPTABLE_RATE
                val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putFloat(KEY_MIN_ACCEPTABLE_RATE, num).apply()
            }
        }

        etMinAcceptableRate.doAfterTextChanged { text ->
            val textStr = text?.toString()?.trim() ?: ""
            if (etQuickMinRate.text.toString().trim() != textStr) {
                etQuickMinRate.setText(textStr)
            }
        }
    }

    private fun setupRendimientoSeekBars() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val limitPickup = prefs.getBoolean(KEY_RENDIMIENTO_LIMIT_PICKUP, DEFAULT_RENDIMIENTO_LIMIT_PICKUP)
        val savedTrip = prefs.getFloat(KEY_RENDIMIENTO_MAX_TRIP, DEFAULT_RENDIMIENTO_MAX_TRIP)

        // 1. Tarifa por KM ($0.25 - $1.00) con 2 pulgares
        val priceMin = prefs.getFloat(KEY_RENDIMIENTO_PRICE_MIN, DEFAULT_RENDIMIENTO_PRICE_MIN)
        val priceTarget = prefs.getFloat(KEY_RENDIMIENTO_PRICE_OBJECTIVE, DEFAULT_RENDIMIENTO_PRICE)
        sliderRendimientoPrice.setValues(priceMin.coerceIn(0.25f, priceTarget), priceTarget.coerceIn(priceMin, 1.00f))

        fun updatePriceLabel(min: Float, target: Float) {
            tvRendimientoPriceValue.text = "🔴 < $%.2f · 🟠 $%.2f-$%.2f · 🟢 > $%.2f".format(Locale.US, min, min, target, target)
        }
        updatePriceLabel(priceMin, priceTarget)

        sliderRendimientoPrice.addOnChangeListener { slider, _, fromUser ->
            val vals = slider.values
            if (vals.size >= 2) {
                val min = vals[0]
                val target = vals[1]
                updatePriceLabel(min, target)
                if (fromUser) {
                    prefs.edit()
                        .putFloat(KEY_RENDIMIENTO_PRICE_MIN, min)
                        .putFloat(KEY_RENDIMIENTO_PRICE_OBJECTIVE, target)
                        .putFloat(KEY_MIN_ACCEPTABLE_RATE, min)
                        .apply()
                    etMinAcceptableRate.setText(String.format(Locale.US, "%.2f", min))
                    invalidateConfigCache()
                }
            }
        }

        // 2. Ingreso por Hora ($3.00 - $15.00) con 2 pulgares
        val hourlyMin = prefs.getFloat(KEY_RENDIMIENTO_HOURLY_MIN, DEFAULT_RENDIMIENTO_HOURLY_MIN)
        val hourlyTarget = prefs.getFloat(KEY_RENDIMIENTO_MIN_HOURLY, DEFAULT_RENDIMIENTO_MIN_HOURLY)
        sliderRendimientoHourly.setValues(hourlyMin.coerceIn(3.0f, hourlyTarget), hourlyTarget.coerceIn(hourlyMin, 15.0f))

        fun updateHourlyLabel(min: Float, target: Float) {
            tvRendimientoHourlyValue.text = "🔴 < $%.2f · 🟠 $%.2f-$%.2f · 🟢 > $%.2f".format(Locale.US, min, min, target, target)
        }
        updateHourlyLabel(hourlyMin, hourlyTarget)

        sliderRendimientoHourly.addOnChangeListener { slider, _, fromUser ->
            val vals = slider.values
            if (vals.size >= 2) {
                val min = vals[0]
                val target = vals[1]
                updateHourlyLabel(min, target)
                if (fromUser) {
                    prefs.edit()
                        .putFloat(KEY_RENDIMIENTO_HOURLY_MIN, min)
                        .putFloat(KEY_RENDIMIENTO_MIN_HOURLY, target)
                        .putFloat(KEY_TARGET_HOURLY, target)
                        .apply()
                    etTargetHourly.setText(String.format(Locale.US, "%.1f", target))
                    invalidateConfigCache()
                }
            }
        }

        // 3. Toggle Limitar recogida por distancia
        switchLimitPickupRendimiento.isChecked = limitPickup
        layoutRendimientoPickup.visibility = if (limitPickup) View.VISIBLE else View.GONE
        switchLimitPickupRendimiento.setOnCheckedChangeListener { _, isChecked ->
            layoutRendimientoPickup.visibility = if (isChecked) View.VISIBLE else View.GONE
            prefs.edit().putBoolean(KEY_RENDIMIENTO_LIMIT_PICKUP, isChecked).apply()
            invalidateConfigCache()
        }

        // 4. Distancia de Recogida (0.5 km - 5.0 km) con 2 pulgares
        val pickupGreen = prefs.getFloat(KEY_RENDIMIENTO_PICKUP_GREEN, DEFAULT_RENDIMIENTO_PICKUP_GREEN)
        val pickupMax = prefs.getFloat(KEY_RENDIMIENTO_MAX_PICKUP, DEFAULT_RENDIMIENTO_MAX_PICKUP)
        sliderRendimientoPickup.setValues(pickupGreen.coerceIn(0.5f, pickupMax), pickupMax.coerceIn(pickupGreen, 5.0f))

        fun updatePickupLabel(green: Float, max: Float) {
            tvRendimientoPickupValue.text = "🟢 < %.1fk · 🟠 %.1fk-%.1fk · 🔴 > %.1fk".format(Locale.US, green, green, max, max)
        }
        updatePickupLabel(pickupGreen, pickupMax)

        sliderRendimientoPickup.addOnChangeListener { slider, _, fromUser ->
            val vals = slider.values
            if (vals.size >= 2) {
                val green = vals[0]
                val max = vals[1]
                updatePickupLabel(green, max)
                if (fromUser) {
                    prefs.edit()
                        .putFloat(KEY_RENDIMIENTO_PICKUP_GREEN, green)
                        .putFloat(KEY_RENDIMIENTO_MAX_PICKUP, max)
                        .putFloat(KEY_MAX_PICKUP_KM, max)
                        .apply()
                    etMaxPickupDistanceKm.setText(String.format(Locale.US, "%.1f", max))
                    invalidateConfigCache()
                }
            }
        }

        // 5. Distancia máxima del viaje (0 = Sin límite; >0 = km específicos)
        val tripProgress = if (savedTrip <= 0f) 0 else (savedTrip - 4f).toInt().coerceIn(1, 35)
        sbRendimientoTrip.progress = tripProgress
        tvRendimientoTripValue.text = if (savedTrip <= 0f) "Sin límite (recomendado)" else "%.0f km".format(Locale.US, savedTrip)

        sbRendimientoTrip.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (progress == 0) {
                    tvRendimientoTripValue.text = "Sin límite (recomendado)"
                    if (fromUser) prefs.edit().putFloat(KEY_RENDIMIENTO_MAX_TRIP, 0f).apply()
                } else {
                    val tripKm = (4 + progress).toFloat()
                    tvRendimientoTripValue.text = "%.0f km".format(Locale.US, tripKm)
                    if (fromUser) prefs.edit().putFloat(KEY_RENDIMIENTO_MAX_TRIP, tripKm).apply()
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // 6. Velocidad mínima de tráfico (10 - 25 km/h, paso 1, default 16 km/h)
        val savedSpeed = prefs.getFloat(KEY_RENDIMIENTO_MIN_SPEED, DEFAULT_RENDIMIENTO_MIN_SPEED)
        val speedProgress = (savedSpeed.toInt() - 10).coerceIn(0, 15)
        sbRendimientoSpeed.progress = speedProgress
        tvRendimientoSpeedValue.text = if (Math.abs(savedSpeed - 16.0f) < 0.5f) "16 km/h (recomendado)" else "%.0f km/h".format(Locale.US, savedSpeed)

        sbRendimientoSpeed.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val speed = (10 + progress).toFloat()
                tvRendimientoSpeedValue.text = if (Math.abs(speed - 16.0f) < 0.5f) "16 km/h (recomendado)" else "%.0f km/h".format(Locale.US, speed)
                if (fromUser) {
                    prefs.edit().putFloat(KEY_RENDIMIENTO_MIN_SPEED, speed).apply()
                    invalidateConfigCache()
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        tvRendimientoSpeedHelp.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("🚦 Velocidad mínima (Filtro de Trancón)")
                .setMessage("Establece la velocidad promedio mínima estimada para el viaje. Si el viaje avanza más lento que este valor (por embotellamientos o tráfico pesado), la cápsula de tráfico se pintará de rojo para alertarte que vas a perder tiempo.")
                .setPositiveButton("Entendido", null)
                .show()
        }

        tvRendimientoPriceHelp.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("💰 Precio objetivo")
                .setMessage("Es la tarifa neta mínima por kilómetro que estás dispuesto a aceptar. El valor recomendado en Quito es $0.50/km para garantizar rentabilidad tras nafta y desgaste.")
                .setPositiveButton("Entendido", null)
                .show()
        }

        tvRendimientoHourlyHelp.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("⏱️ Ingreso mínimo por hora")
                .setMessage("Filtra que la carrera mantenga una velocidad y pago neto proporcional para ganar al menos este monto por hora trabajada.")
                .setPositiveButton("Entendido", null)
                .show()
        }

        tvRendimientoPickupHelp.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("📍 Distancia máxima de recogida")
                .setMessage("Límite de recorrido hacia el punto de inicio del pasajero. Se recomienda 1.5 km para evitar desgastar el vehículo en traslados no remunerados.")
                .setPositiveButton("Entendido", null)
                .show()
        }

        tvRendimientoTripHelp.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("🚗 Distancia máxima del viaje")
                .setMessage("Límite de longitud total de la carrera. Se recomienda 'Sin límite' si la tarifa por km es favorable.")
                .setPositiveButton("Entendido", null)
                .show()
        }
    }

    private fun setupVelocidadSeekBars() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedHourly = prefs.getFloat(KEY_VELOCIDAD_MIN_HOURLY, DEFAULT_VELOCIDAD_MIN_HOURLY)
        val limitPickup = prefs.getBoolean(KEY_VELOCIDAD_LIMIT_PICKUP, DEFAULT_VELOCIDAD_LIMIT_PICKUP)
        val savedPickup = prefs.getFloat(KEY_VELOCIDAD_MAX_PICKUP, DEFAULT_VELOCIDAD_MAX_PICKUP)
        val savedTotalTime = prefs.getInt(KEY_VELOCIDAD_MAX_TOTAL_TIME, DEFAULT_VELOCIDAD_MAX_TOTAL_TIME)

        // 1. Ingreso mínimo por hora ($5.00 - $20.00, recomendado $10.00/hora)
        val hourlyProgress = ((savedHourly - 5.0f) / 0.5f).toInt().coerceIn(0, 30)
        sbVelocidadHourly.progress = hourlyProgress
        tvVelocidadHourlyValue.text = if (Math.abs(savedHourly - 10.0f) < 0.05f) "$10.00/hora\n(recomendado)" else "$%.2f/hora".format(Locale.US, savedHourly)

        sbVelocidadHourly.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val hourly = 5.0f + (progress * 0.5f)
                tvVelocidadHourlyValue.text = if (Math.abs(hourly - 10.0f) < 0.05f) "$10.00/hora\n(recomendado)" else "$%.2f/hora".format(Locale.US, hourly)
                if (fromUser) {
                    prefs.edit().putFloat(KEY_VELOCIDAD_MIN_HOURLY, hourly).apply()
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // 2. Toggle Limitar recogida por distancia
        switchLimitPickupVelocidad.isChecked = limitPickup
        layoutVelocidadPickup.visibility = if (limitPickup) View.VISIBLE else View.GONE
        switchLimitPickupVelocidad.setOnCheckedChangeListener { _, isChecked ->
            layoutVelocidadPickup.visibility = if (isChecked) View.VISIBLE else View.GONE
            prefs.edit().putBoolean(KEY_VELOCIDAD_LIMIT_PICKUP, isChecked).apply()
            invalidateConfigCache()
        }

        // 3. Distancia máxima de recogida (0.5 km - 5.0 km, paso 0.1)
        val pickupProgress = ((savedPickup - 0.5f) / 0.1f).toInt().coerceIn(0, 45)
        sbVelocidadPickup.progress = pickupProgress
        tvVelocidadPickupValue.text = if (Math.abs(savedPickup - 1.5f) < 0.05f) "1.5 km\n(recomendado)" else "%.1f km".format(Locale.US, savedPickup)

        sbVelocidadPickup.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val dist = 0.5f + (progress * 0.1f)
                tvVelocidadPickupValue.text = if (Math.abs(dist - 1.5f) < 0.05f) "1.5 km\n(recomendado)" else "%.1f km".format(Locale.US, dist)
                if (fromUser) {
                    prefs.edit().putFloat(KEY_VELOCIDAD_MAX_PICKUP, dist).apply()
                    invalidateConfigCache()
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // 4. Tiempo máximo total (0 = Sin límite; >0 = minutos)
        val timeProgress = if (savedTotalTime <= 0) 0 else ((savedTotalTime - 10) / 2).coerceIn(1, 50)
        sbVelocidadTotalTime.progress = timeProgress
        tvVelocidadTotalTimeValue.text = if (savedTotalTime <= 0) "Sin límite\n(recomendado)" else "$savedTotalTime min"

        sbVelocidadTotalTime.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (progress == 0) {
                    tvVelocidadTotalTimeValue.text = "Sin límite\n(recomendado)"
                    if (fromUser) prefs.edit().putInt(KEY_VELOCIDAD_MAX_TOTAL_TIME, 0).apply()
                } else {
                    val mins = 10 + (progress * 2)
                    tvVelocidadTotalTimeValue.text = "$mins min"
                    if (fromUser) prefs.edit().putInt(KEY_VELOCIDAD_MAX_TOTAL_TIME, mins).apply()
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        tvVelocidadHourlyHelp.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("⚡ Ingreso mínimo por hora")
                .setMessage("Optimiza tu tiempo filtrando solo viajes rápidos que alcancen o superen tu meta por hora (recomendado $10.00/hora).")
                .setPositiveButton("Entendido", null)
                .show()
        }

        tvVelocidadPickupHelp.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("📍 Distancia máxima de recogida")
                .setMessage("Límite de distancia hacia el pasajero para no perder tiempo en traslados largos.")
                .setPositiveButton("Entendido", null)
                .show()
        }

        tvVelocidadTotalTimeHelp.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("⏱️ Tiempo máximo total")
                .setMessage("Límite de tiempo total estimado (recogida + viaje). Se recomienda 'Sin límite' para aprovechar cualquier viaje rápido.")
                .setPositiveButton("Entendido", null)
                .show()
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

    private fun showShiftFeasibilityDialog(onContinue: () -> Unit) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_shift_feasibility, null)
        val etShiftOdometer = dialogView.findViewById<EditText>(R.id.etShiftOdometer)
        val etShiftFuel = dialogView.findViewById<EditText>(R.id.etShiftFuel)
        val btnSkipShift = dialogView.findViewById<Button>(R.id.btnSkipShift)
        val btnStartShift = dialogView.findViewById<Button>(R.id.btnStartShift)

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())
        val savedDate = prefs.getString(KEY_SHIFT_DATE, null)
        val isAlreadyRegisteredToday = (savedDate == todayStr)

        val savedOdo = if (isAlreadyRegisteredToday) prefs.getFloat(KEY_SHIFT_ODOMETER, 0f) else 0f
        val savedFuel = if (isAlreadyRegisteredToday) prefs.getFloat(KEY_SHIFT_FUEL_CASH, 0f) else 0f

        if (isAlreadyRegisteredToday) {
            if (savedOdo > 0f) etShiftOdometer.setText(String.format(Locale.US, "%.0f", savedOdo))
            if (savedFuel > 0f) etShiftFuel.setText(String.format(Locale.US, "%.2f", savedFuel))
            btnStartShift.text = "Continuar"
        } else {
            // Día nuevo: campos limpios para no arrastrar valores viejos
            etShiftOdometer.setText("")
            etShiftFuel.setText("")
            btnStartShift.text = "▶ Iniciar Turno"
        }

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .setCancelable(true)
            .create()

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        btnSkipShift.setOnClickListener {
            dialog.dismiss()
            onContinue()
        }

        btnStartShift.setOnClickListener {
            val odoText = etShiftOdometer.text.toString().trim()
            val fuelText = etShiftFuel.text.toString().trim()

            val odoVal = odoText.toDoubleOrNull()
            val fuelVal = fuelText.toDoubleOrNull()

            // Detección de cambios: evitar llamadas y registros duplicados si nada cambió
            val odoChanged = if (odoVal != null) Math.abs(odoVal - savedOdo) > 0.01 else (savedOdo > 0f)
            val fuelChanged = if (fuelVal != null) Math.abs(fuelVal - savedFuel) > 0.01 else (savedFuel > 0f)

            if (!isAlreadyRegisteredToday || odoChanged || fuelChanged) {
                if (odoVal != null || fuelVal != null) {
                    prefs.edit().apply {
                        putString(KEY_SHIFT_DATE, todayStr)
                        if (odoVal != null) putFloat(KEY_SHIFT_ODOMETER, odoVal.toFloat()) else remove(KEY_SHIFT_ODOMETER)
                        if (fuelVal != null) putFloat(KEY_SHIFT_FUEL_CASH, fuelVal.toFloat()) else remove(KEY_SHIFT_FUEL_CASH)
                    }.apply()

                    updateShiftInfoDisplay()

                    // Sincronización idempotente (UPSERT) a Supabase con reintento offline automático
                    syncDriverShiftToSupabase(todayStr, odoVal, fuelVal)
                    Toast.makeText(this, "Datos de turno guardados 🚗", Toast.LENGTH_SHORT).show()
                }
            } else {
                com.uberprofit.calculator.util.AppLogger.d("TURNO", "Sin cambios en el turno de hoy: omitiendo llamada duplicada a Supabase")
            }

            dialog.dismiss()
            onContinue()
        }

        dialog.show()
    }

    private fun syncDriverShiftToSupabase(todayStr: String, odoVal: Double?, fuelVal: Double?) {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_SHIFT_SYNC_PENDING, true).apply()

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val client = getSupabaseClient()
                val payload = SupabaseDriverShiftPayload(
                    date = todayStr,
                    initialOdometerKm = odoVal,
                    fuelExpenseCash = fuelVal,
                    notes = "Turno iniciado desde Danub",
                    appVersion = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    deviceInfo = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})"
                )
                val res = client.recordDriverShift(payload)
                if (res.isSuccess) {
                    prefs.edit().putBoolean(KEY_SHIFT_SYNC_PENDING, false).apply()
                    com.uberprofit.calculator.util.AppLogger.i("TURNO", "✅ Turno guardado en Supabase sin duplicar (Odómetro: $odoVal km, Gasolina: $$fuelVal)")
                } else {
                    com.uberprofit.calculator.util.AppLogger.w("TURNO", "⚠️ Conexión no disponible, pendiente de reintento: ${res.exceptionOrNull()?.message}")
                }
            } catch (e: Exception) {
                com.uberprofit.calculator.util.AppLogger.w("TURNO", "⚠️ Error de red en sincronización de turno (pendiente): ${e.message}")
            }
        }
    }

    private fun checkAndRetryPendingShiftSync() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_SHIFT_SYNC_PENDING, false)) return

        val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())
        val savedDate = prefs.getString(KEY_SHIFT_DATE, null)
        if (savedDate == todayStr) {
            val odo = prefs.getFloat(KEY_SHIFT_ODOMETER, -1f).takeIf { it >= 0f }?.toDouble()
            val fuel = prefs.getFloat(KEY_SHIFT_FUEL_CASH, -1f).takeIf { it >= 0f }?.toDouble()
            if (odo != null || fuel != null) {
                com.uberprofit.calculator.util.AppLogger.i("TURNO", "🔄 Reintentando sincronización de turno pendiente...")
                syncDriverShiftToSupabase(todayStr, odo, fuel)
            }
        }
    }

    private fun updateShiftInfoDisplay() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())
        val savedDate = prefs.getString(KEY_SHIFT_DATE, null)
        val tvShiftInfoBadge = findViewById<TextView?>(R.id.tvShiftInfoBadge) ?: return

        if (savedDate == todayStr) {
            val odo = prefs.getFloat(KEY_SHIFT_ODOMETER, 0f)
            val fuel = prefs.getFloat(KEY_SHIFT_FUEL_CASH, 0f)
            if (odo > 0f || fuel > 0f) {
                val parts = mutableListOf<String>()
                if (odo > 0f) parts.add("Odómetro: %,.0f km".format(Locale.US, odo))
                if (fuel > 0f) parts.add("Gasolina: $%.2f".format(Locale.US, fuel))
                tvShiftInfoBadge.text = "🚗 Turno: ${parts.joinToString(" · ")}"
                tvShiftInfoBadge.visibility = View.VISIBLE
                tvShiftInfoBadge.setOnClickListener {
                    showShiftFeasibilityDialog { }
                }
                return
            }
        }
        tvShiftInfoBadge.visibility = View.GONE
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

        etMinPassengerRating.setText(prefs.getFloat(KEY_MIN_RATING, SafetySecurityGuard.DEFAULT_MIN_RATING.toFloat()).toString())
        etMinPassengerTrips.setText(prefs.getInt(KEY_MIN_TRIPS, SafetySecurityGuard.DEFAULT_MIN_TRIPS).toString())
        switchRejectCash.isChecked = prefs.getBoolean(KEY_REJECT_CASH, true)
        switchRejectMultiStops.isChecked = prefs.getBoolean(KEY_REJECT_MULTI_STOPS, true)
        val defaultZones = SafetySecurityGuard.DEFAULT_QUITO_DANGER_ZONES.sorted().joinToString(", ")
        etDangerZones.setText(prefs.getString(KEY_DANGER_ZONES, defaultZones))

        val defaultGoodZones = SafetySecurityGuard.DEFAULT_QUITO_GOOD_ZONES.sorted().joinToString(", ")
        etGoodZones.setText(prefs.getString(KEY_GOOD_ZONES, defaultGoodZones))

        val defaultNoReturnZones = SafetySecurityGuard.DEFAULT_QUITO_NO_RETURN_ZONES.sorted().joinToString(", ")
        etNoReturnZones.setText(prefs.getString(KEY_NO_RETURN_ZONES, defaultNoReturnZones))

        switchExclusiveZoneMode.isChecked = prefs.getBoolean(KEY_EXCLUSIVE_ZONE_ENABLED, false)
        val defaultExclusiveZones = SafetySecurityGuard.DEFAULT_QUITO_EXCLUSIVE_ZONES.sorted().joinToString(", ")
        etExclusiveZones.setText(prefs.getString(KEY_EXCLUSIVE_ZONES, defaultExclusiveZones))

        val defaultMountainZones = SafetySecurityGuard.DEFAULT_QUITO_MOUNTAIN_ZONES.sorted().joinToString(", ")
        etMountainZones.setText(prefs.getString(KEY_MOUNTAIN_ZONES, defaultMountainZones))
        etSupabaseUrl?.setText(prefs.getString(KEY_SUPABASE_URL, DEFAULT_SUPABASE_URL))
        etSupabaseKey?.setText(prefs.getString(KEY_SUPABASE_KEY, DEFAULT_SUPABASE_KEY))

        val modeId = prefs.getString(KEY_OPERATION_MODE, OperationMode.DEFAULT.id)
        applyOperationMode(OperationMode.fromId(modeId), saveToPrefs = false)
        etQuickMinRate.setText(prefs.getFloat(KEY_MIN_ACCEPTABLE_RATE, DEFAULT_MIN_ACCEPTABLE_RATE).toString())
        etMaxDestinationDeviationKm.setText(prefs.getFloat(KEY_MAX_DESTINATION_DEVIATION, 2.0f).toString())
        etMaxSpeedPickupMinutes.setText(prefs.getInt(KEY_MAX_SPEED_PICKUP_MINUTES, 5).toString())
        etMaxSpeedPickupDistanceKm.setText(prefs.getFloat(KEY_MAX_SPEED_PICKUP_KM, 1.8f).toString())
        updateShiftInfoDisplay()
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
            putString(KEY_OPERATION_MODE, currentOperationMode.id)
            putFloat(KEY_MAX_DESTINATION_DEVIATION, etMaxDestinationDeviationKm.text.toString().toFloatOrNull() ?: 2.0f)
            putInt(KEY_MAX_SPEED_PICKUP_MINUTES, etMaxSpeedPickupMinutes.text.toString().toIntOrNull() ?: 5)
            putFloat(KEY_MAX_SPEED_PICKUP_KM, etMaxSpeedPickupDistanceKm.text.toString().toFloatOrNull() ?: 1.8f)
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

        Toast.makeText(this, "Configuración guardada con éxito", Toast.LENGTH_SHORT).show()
    }

    private fun observeTripHistory() {
        tvSyncStatus.text = "Operación en tiempo real activa ✅"
    }

    private fun observeLiveLogs() {
        lifecycleScope.launch {
            com.uberprofit.calculator.util.AppLogger.logsFlow.collect { logsText ->
                tvLiveLogs.text = logsText
                scrollLogs.post {
                    scrollLogs.fullScroll(android.view.View.FOCUS_DOWN)
                }
                tvMainLiveLogs.text = logsText
                scrollMainLogs.post {
                    scrollMainLogs.fullScroll(android.view.View.FOCUS_DOWN)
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

    private fun getSupabaseClient(): SupabaseClient {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val supabaseUrl = prefs.getString(KEY_SUPABASE_URL, null).takeUnless { it.isNullOrBlank() } ?: DEFAULT_SUPABASE_URL
        val supabaseKey = prefs.getString(KEY_SUPABASE_KEY, null).takeUnless { it.isNullOrBlank() } ?: DEFAULT_SUPABASE_KEY
        return SupabaseClient(SupabaseConfig(supabaseUrl, supabaseKey))
    }

    private var isAnalyticsLoading = false

    private fun loadAnalyticsDashboard() {
        if (isAnalyticsLoading) return
        isAnalyticsLoading = true
        btnRefreshAnalytics.isEnabled = false
        btnRefreshAnalytics.text = "⏳ ..."

        lifecycleScope.launch {
            try {
                val supabase = getSupabaseClient()
                val offers = withContext(Dispatchers.IO) { supabase.fetchTrips(limit = 250).getOrDefault(emptyList()) }
                val completed = withContext(Dispatchers.IO) { supabase.fetchCompletedTrips(limit = 100).getOrDefault(emptyList()) }

                if (offers.isNotEmpty()) {
                    val analyticsEngine = ZoneProfitAnalytics(dangerZones = SafetySecurityGuard.DEFAULT_QUITO_DANGER_ZONES)
                    val zoneMetrics = analyticsEngine.analyzeOffers(offers)
                    val calibratorEngine = RealisticParametersCalibrator()
                    val recommendation = calibratorEngine.calibrate(offers)
                    latestCalibratedRecommendation = recommendation

                    val auditorEngine = TripDecisionAuditor()
                    val costConfig = getCostConfig(this@MainActivity)
                    val auditResult = auditorEngine.auditTrips(completed, costConfig)

                    renderAnalyticsUi(offers, zoneMetrics, auditResult, recommendation)
                } else {
                    Toast.makeText(this@MainActivity, "Sin viajes disponibles para analizar", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                AppLogger.e("ANALYTICS", "Error cargando métricas: ${e.message}")
            } finally {
                isAnalyticsLoading = false
                btnRefreshAnalytics.isEnabled = true
                btnRefreshAnalytics.text = "🔄 Analizar"
            }
        }
    }

    private fun renderAnalyticsUi(
        offers: List<TripOfferSample>,
        zoneMetrics: List<ZoneProfitMetric>,
        auditResult: DecisionAuditResult,
        recommendation: CalibratedRecommendation
    ) {
        // 1. Header KPIs
        tvAnalyticsOffersCount.text = "${offers.size}"
        tvAnalyticsAvgRate.text = "$%.2f/k".format(Locale.US, recommendation.recommendedTargetPricePerKm)
        tvAnalyticsEfficiencyScore.text = "${auditResult.efficiencyScorePercent}%"

        // 2. Calibrador Card
        tvCalibratorRationale.text = recommendation.rationale
        tvCalibratorPrice.text = "$%.2f/k".format(Locale.US, recommendation.recommendedTargetPricePerKm)
        tvCalibratorPickup.text = "%.1f km".format(Locale.US, recommendation.recommendedMaxPickupKm)
        tvCalibratorSpeed.text = "%.0f km/h".format(Locale.US, recommendation.recommendedMinSpeedKmH)

        // 3. Auditoría Card
        val badgeColor = if (auditResult.efficiencyScorePercent >= 70) "#10B981" else "#EF4444"
        tvAuditScoreBadge.background.mutate().setTint(android.graphics.Color.parseColor(badgeColor))
        tvAuditScoreBadge.text = "Efectividad: ${auditResult.efficiencyScorePercent}%"
        tvAuditSummaryText.text = "${auditResult.goodDecisionsCount} aciertos · ${auditResult.badDecisionsCount} carreras trampa. Fuga estimada: -$${String.format(Locale.US, "%.2f", auditResult.estimatedMoneyLostToTraps)}."

        layoutAuditedTripsContainer.removeAllViews()
        val tripsToShow = auditResult.auditedTrips.take(6)
        for (trip in tripsToShow) {
            val tripView = TextView(this).apply {
                val icon = if (trip.isGoodDecision) "✅" else "⚠️"
                text = "$icon $${String.format(Locale.US, "%.2f", trip.pay)} · %.1f km (%dm) -> ${trip.reason}".format(Locale.US, trip.distanceKm, trip.durationMin)
                setTextColor(if (trip.isGoodDecision) android.graphics.Color.parseColor("#E2E8F0") else android.graphics.Color.parseColor("#FCA5A5"))
                textSize = 12f
                setPadding(0, 8, 0, 8)
            }
            layoutAuditedTripsContainer.addView(tripView)
        }

        // 4. Top Zonas Card
        tvTopZonesCount.text = "${zoneMetrics.size} Zonas Analizadas"
        layoutTopZonesContainer.removeAllViews()
        val zonesToShow = zoneMetrics.take(12)
        for ((idx, zone) in zonesToShow.withIndex()) {
            val rowView = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(0, 10, 0, 10)

                val badgeView = TextView(this@MainActivity).apply {
                    text = "${idx + 1}. ${zone.tier.badge} ${zone.zoneName}"
                    setTextColor(android.graphics.Color.WHITE)
                    textSize = 13f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f)
                }
                val rateView = TextView(this@MainActivity).apply {
                    text = "$%.2f/k".format(Locale.US, zone.avgRatePerKm)
                    setTextColor(android.graphics.Color.parseColor("#38BDF8"))
                    textSize = 12.5f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.7f)
                }
                val speedView = TextView(this@MainActivity).apply {
                    text = "%.0f km/h".format(Locale.US, zone.avgSpeedKmH)
                    setTextColor(android.graphics.Color.parseColor("#94A3B8"))
                    textSize = 12f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.7f)
                }
                addView(badgeView)
                addView(rateView)
                addView(speedView)
            }
            layoutTopZonesContainer.addView(rowView)
        }
    }

    private fun applyCalibratedRecommendation() {
        val rec = latestCalibratedRecommendation
        if (rec == null) {
            Toast.makeText(this, "Primero carga el análisis presionando 'Analizar'", Toast.LENGTH_SHORT).show()
            return
        }
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val price = rec.recommendedTargetPricePerKm.toFloat()
        val pickup = rec.recommendedMaxPickupKm.toFloat()
        val speed = rec.recommendedMinSpeedKmH.toFloat()

        prefs.edit()
            .putFloat(KEY_RENDIMIENTO_PRICE_OBJECTIVE, price)
            .putFloat(KEY_RENDIMIENTO_MAX_PICKUP, pickup)
            .putFloat(KEY_RENDIMIENTO_MIN_SPEED, speed)
            .putBoolean(KEY_RENDIMIENTO_LIMIT_PICKUP, true)
            .apply()

        invalidateConfigCache()
        setupRendimientoSeekBars()
        Toast.makeText(this, "🚀 Parámetros calibrados aplicados a Modo Rendimiento: $%.2f/km · %.1f km rec · %.0f km/h".format(Locale.US, price, pickup, speed), Toast.LENGTH_LONG).show()
    }

    companion object {
        const val COLOR_HEX_ACTIVE: Int = 0xFF10B981.toInt()
        const val COLOR_HEX_INACTIVE: Int = 0xFFF87171.toInt()
        const val COLOR_HEX_WARNING: Int = 0xFFF59E0B.toInt()
        const val COLOR_HEX_DANGER: Int = 0xFFDC2626.toInt()
        const val COLOR_HEX_MUTED: Int = 0xFF64748B.toInt()
        const val COLOR_HEX_SECONDARY: Int = 0xFF94A3B8.toInt()
        const val COLOR_HEX_START: Int = 0xFFEA580C.toInt()
        const val COLOR_HEX_STOP: Int = 0xFFEF4444.toInt()
        const val COLOR_HEX_EMERALD: Int = 0xFF059669.toInt()

        val STATE_LIST_ACTIVE: ColorStateList by lazy { ColorStateList.valueOf(COLOR_HEX_EMERALD) }
        val STATE_LIST_STOP: ColorStateList by lazy { ColorStateList.valueOf(COLOR_HEX_STOP) }
        val STATE_LIST_START: ColorStateList by lazy { ColorStateList.valueOf(COLOR_HEX_START) }
        val STATE_LIST_WARNING: ColorStateList by lazy { ColorStateList.valueOf(COLOR_HEX_WARNING) }
        val STATE_LIST_DANGER: ColorStateList by lazy { ColorStateList.valueOf(COLOR_HEX_DANGER) }

        const val KEY_OPERATION_MODE = "key_operation_mode"
        const val KEY_SELECTED_DESTINATION = "key_selected_destination"
        const val KEY_MAX_DESTINATION_DEVIATION = "key_max_destination_deviation"
        const val KEY_MAX_SPEED_PICKUP_MINUTES = "key_max_speed_pickup_minutes"
        const val KEY_MAX_SPEED_PICKUP_KM = "key_max_speed_pickup_km"
        const val KEY_RENDIMIENTO_PRICE_MIN = "rendimiento_price_min"
        const val KEY_RENDIMIENTO_PRICE_OBJECTIVE = "rendimiento_price_objective"
        const val KEY_RENDIMIENTO_HOURLY_MIN = "rendimiento_hourly_min"
        const val KEY_RENDIMIENTO_MIN_HOURLY = "rendimiento_min_hourly"
        const val KEY_RENDIMIENTO_LIMIT_PICKUP = "rendimiento_limit_pickup"
        const val KEY_RENDIMIENTO_PICKUP_GREEN = "rendimiento_pickup_green"
        const val KEY_RENDIMIENTO_MAX_PICKUP = "rendimiento_max_pickup"
        const val KEY_RENDIMIENTO_MAX_TRIP = "rendimiento_max_trip"
        const val KEY_RENDIMIENTO_MIN_SPEED = "rendimiento_min_speed"
        const val DEFAULT_RENDIMIENTO_PRICE_MIN = 0.38f
        const val DEFAULT_RENDIMIENTO_PRICE = 0.50f
        const val DEFAULT_RENDIMIENTO_HOURLY_MIN = 5.50f
        const val DEFAULT_RENDIMIENTO_MIN_HOURLY = 8.0f
        const val DEFAULT_RENDIMIENTO_LIMIT_PICKUP = true
        const val DEFAULT_RENDIMIENTO_PICKUP_GREEN = 2.0f
        const val DEFAULT_RENDIMIENTO_MAX_PICKUP = 3.5f
        const val DEFAULT_RENDIMIENTO_MAX_TRIP = 0f
        const val DEFAULT_RENDIMIENTO_MIN_SPEED = 16.0f

        const val KEY_VELOCIDAD_MIN_HOURLY = "velocidad_min_hourly"
        const val KEY_VELOCIDAD_LIMIT_PICKUP = "velocidad_limit_pickup"
        const val KEY_VELOCIDAD_MAX_PICKUP = "velocidad_max_pickup"
        const val KEY_VELOCIDAD_MAX_TOTAL_TIME = "velocidad_max_total_time"
        const val DEFAULT_VELOCIDAD_MIN_HOURLY = 10.0f
        const val DEFAULT_VELOCIDAD_LIMIT_PICKUP = false
        const val DEFAULT_VELOCIDAD_MAX_PICKUP = 1.5f
        const val DEFAULT_VELOCIDAD_MAX_TOTAL_TIME = 0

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
        const val KEY_SHIFT_DATE = "shift_date"
        const val KEY_SHIFT_SYNC_PENDING = "shift_sync_pending"
        const val KEY_SHIFT_ODOMETER = "shift_odometer"
        const val KEY_SHIFT_FUEL_CASH = "shift_fuel_cash"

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

            val modeId = prefs.getString(KEY_OPERATION_MODE, OperationMode.DEFAULT.id)
            val currentMode = OperationMode.fromId(modeId)

            val minRate = when (currentMode) {
                OperationMode.RENDIMIENTO -> prefs.getFloat(KEY_RENDIMIENTO_PRICE_OBJECTIVE, DEFAULT_RENDIMIENTO_PRICE).toDouble()
                else -> prefs.getFloat(KEY_MIN_ACCEPTABLE_RATE, DEFAULT_MIN_ACCEPTABLE_RATE).toDouble()
            }

            val targetHourly = when (currentMode) {
                OperationMode.RENDIMIENTO -> prefs.getFloat(KEY_RENDIMIENTO_MIN_HOURLY, DEFAULT_RENDIMIENTO_MIN_HOURLY).toDouble()
                OperationMode.VELOCIDAD -> prefs.getFloat(KEY_VELOCIDAD_MIN_HOURLY, DEFAULT_VELOCIDAD_MIN_HOURLY).toDouble()
                else -> effectiveHourly
            }

            val maxPickup = when (currentMode) {
                OperationMode.RENDIMIENTO -> {
                    val limitPickup = prefs.getBoolean(KEY_RENDIMIENTO_LIMIT_PICKUP, DEFAULT_RENDIMIENTO_LIMIT_PICKUP)
                    if (limitPickup) prefs.getFloat(KEY_RENDIMIENTO_MAX_PICKUP, DEFAULT_RENDIMIENTO_MAX_PICKUP).toDouble() else 999.0
                }
                OperationMode.VELOCIDAD -> {
                    val limitPickup = prefs.getBoolean(KEY_VELOCIDAD_LIMIT_PICKUP, DEFAULT_VELOCIDAD_LIMIT_PICKUP)
                    if (limitPickup) prefs.getFloat(KEY_VELOCIDAD_MAX_PICKUP, DEFAULT_VELOCIDAD_MAX_PICKUP).toDouble() else 999.0
                }
                else -> maxPickupKm
            }

            val greenRate = maxOf(minRate + 0.15, DEFAULT_GREEN.toDouble())
            val orangeRate = maxOf(minRate, DEFAULT_ORANGE.toDouble())

            val maxTotalMinutes = if (currentMode == OperationMode.VELOCIDAD) {
                prefs.getInt(KEY_VELOCIDAD_MAX_TOTAL_TIME, DEFAULT_VELOCIDAD_MAX_TOTAL_TIME)
            } else {
                0
            }

            val config = CostConfiguration(
                fuelPricePerLiter = pricePerLiter,
                kmPerLiter = kmPerL,
                fuelPricePerGallon = gallonPrice,
                litersPer100Km = litersPer100,
                maintenanceCostPerKm = prefs.getFloat(KEY_MAINTENANCE, DEFAULT_MAINTENANCE).toDouble(),
                depreciationCostPerKm = prefs.getFloat(KEY_DEPRECIATION, DEFAULT_DEPRECIATION).toDouble(),
                minAcceptableRatePerKm = minRate,
                targetHourlyRate = targetHourly,
                greenRatePerKm = greenRate,
                orangeRatePerKm = orangeRate,
                maxPickupMinutesDay = maxPickupDay,
                maxPickupMinutesNight = maxPickupNight,
                maxPickupDistanceKm = maxPickup,
                activeOperationMode = currentMode,
                maxTripDurationMinutes = maxTotalMinutes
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
            val parsedZones = SafetySecurityGuard.parseZones(prefs.getString(KEY_DANGER_ZONES, null))
            val parsedGoodZones = SafetySecurityGuard.parseGoodZones(prefs.getString(KEY_GOOD_ZONES, null))
            val parsedNoReturnZones = SafetySecurityGuard.parseNoReturnZones(prefs.getString(KEY_NO_RETURN_ZONES, null))
            val exclusiveEnabled = prefs.getBoolean(KEY_EXCLUSIVE_ZONE_ENABLED, false)
            val parsedExclusiveZones = SafetySecurityGuard.parseExclusiveZones(prefs.getString(KEY_EXCLUSIVE_ZONES, null))
            val parsedMountainZones = SafetySecurityGuard.parseMountainZones(prefs.getString(KEY_MOUNTAIN_ZONES, null))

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

        fun getRendimientoMinSpeed(context: Context): Float {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getFloat(KEY_RENDIMIENTO_MIN_SPEED, DEFAULT_RENDIMIENTO_MIN_SPEED)
        }

        fun getRendimientoPriceMin(context: Context): Float {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getFloat(KEY_RENDIMIENTO_PRICE_MIN, DEFAULT_RENDIMIENTO_PRICE_MIN)
        }

        fun getRendimientoHourlyMin(context: Context): Float {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getFloat(KEY_RENDIMIENTO_HOURLY_MIN, DEFAULT_RENDIMIENTO_HOURLY_MIN)
        }

        fun getRendimientoPickupGreen(context: Context): Float {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getFloat(KEY_RENDIMIENTO_PICKUP_GREEN, DEFAULT_RENDIMIENTO_PICKUP_GREEN)
        }

        fun getRendimientoTargetPrice(context: Context): Float {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getFloat(KEY_RENDIMIENTO_PRICE_OBJECTIVE, DEFAULT_RENDIMIENTO_PRICE)
        }
    }
}
