package com.uberprofit.calculator.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.media.projection.MediaProjectionConfig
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
import androidx.core.content.ContextCompat
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.slider.RangeSlider
import com.uberprofit.calculator.BuildConfig
import com.uberprofit.calculator.R
import com.uberprofit.calculator.UberProfitApplication
import com.uberprofit.calculator.data.export.DriverHistoryDownload
import com.uberprofit.calculator.data.export.DriverHistoryDownloadException
import com.uberprofit.calculator.data.export.PreparedDriverHistoryDownload
import com.uberprofit.calculator.data.remote.AnalyticsHistoryResult
import com.uberprofit.calculator.data.remote.DriverHistoryRuntimeHolder
import com.uberprofit.calculator.data.remote.SupabaseClient
import com.uberprofit.calculator.data.remote.SupabaseConfig
import com.uberprofit.calculator.data.remote.SupabaseFeedbackPayload
import com.uberprofit.calculator.data.remote.SupabaseDriverShiftPayload
import com.uberprofit.calculator.data.TripDayCountStore
import com.uberprofit.calculator.data.remote.TripRatingSync
import com.uberprofit.calculator.domain.CostConfiguration
import com.uberprofit.calculator.domain.OperationMode
import com.uberprofit.calculator.domain.OperationModeConfig
import com.uberprofit.calculator.domain.SafetySecurityGuard
import com.uberprofit.calculator.domain.analytics.CompletedTripSample
import com.uberprofit.calculator.domain.analytics.DecisionAuditResult
import com.uberprofit.calculator.domain.analytics.OfferAddressParser
import com.uberprofit.calculator.domain.analytics.OfferExtrasParser
import com.uberprofit.calculator.domain.analytics.OfferHistoryPolicy
import com.uberprofit.calculator.domain.analytics.ParsedOfferAddress
import com.uberprofit.calculator.domain.analytics.TripDecisionAuditor
import com.uberprofit.calculator.domain.analytics.TripOfferSample
import com.uberprofit.calculator.domain.analytics.ZoneProfitAnalytics
import com.uberprofit.calculator.domain.analytics.ZoneProfitMetric
import com.uberprofit.calculator.service.ScreenOcrService
import com.uberprofit.calculator.service.UberAccessibilityService
import com.uberprofit.calculator.update.AndroidUpdateGateway
import com.uberprofit.calculator.update.UpdateUiController
import com.uberprofit.calculator.update.UpdateUiState
import com.uberprofit.calculator.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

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
    private lateinit var tvOverlayStatus: TextView
    private lateinit var tvAccessibilityStatus: TextView
    private lateinit var tvOcrStatus: TextView
    private lateinit var tvSyncStatus: TextView
    private lateinit var btnOverlayPermission: Button
    private lateinit var btnAccessibilityPermission: Button
    private lateinit var btnOcrPermission: Button
    private lateinit var btnCloseEverything: Button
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
    private lateinit var btnHelp: Button
    private lateinit var btnToggleDiagnostics: View
    private lateinit var layoutDiagnosticsContent: View
    private lateinit var tvToggleDiagnosticsIcon: TextView

    // Master Activation & Mode Views
    private lateinit var tvBotStatusBadge: TextView
    private lateinit var tvBotStatusTitle: TextView
    private lateinit var tvBotStatusSubtitle: TextView
    private lateinit var tvModeHelp: View
    private lateinit var btnModeRendimiento: TextView
    private lateinit var btnModeDestino: TextView
    private lateinit var tvModeDescription: TextView
    private lateinit var cardContextualDestino: View
    private lateinit var cardContextualRendimiento: View
    private lateinit var spSavedDestinations: Spinner
    private lateinit var etMaxDestinationDeviationKm: EditText

    // Rendimiento Views
    private lateinit var tvRendimientoPriceValue: TextView
    private lateinit var sliderRendimientoPrice: RangeSlider
    private lateinit var tvRendimientoHourlyValue: TextView
    private lateinit var sliderRendimientoHourly: RangeSlider
    private lateinit var switchLimitPickupRendimiento: SwitchCompat
    private lateinit var layoutRendimientoPickup: View
    private lateinit var tvRendimientoPickupValue: TextView
    private lateinit var sliderRendimientoPickup: RangeSlider
    private lateinit var tvRendimientoPickupTimeValue: TextView
    private lateinit var sliderRendimientoPickupTime: RangeSlider
    private lateinit var tvRendimientoTripValue: TextView
    private lateinit var sbRendimientoTrip: SeekBar
    private lateinit var tvRendimientoPriceHelp: View
    private lateinit var tvRendimientoHourlyHelp: View
    private lateinit var tvRendimientoPickupHelp: View
    private lateinit var tvRendimientoPickupTimeHelp: View
    private lateinit var tvRendimientoTripHelp: View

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
    private lateinit var tvAuditScoreBadge: TextView
    private lateinit var tvAuditSummaryText: TextView
    private lateinit var layoutAuditedTripsContainer: LinearLayout
    private lateinit var layoutTopZonesContainer: LinearLayout
    private lateinit var tvHistoryCount: TextView
    private lateinit var tvHistoryEmpty: TextView
    private lateinit var layoutHistoryContainer: LinearLayout
    private lateinit var tvTopZonesCount: TextView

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
    private lateinit var notificationPermissionLauncher: ActivityResultLauncher<String>

    private lateinit var mediaProjectionLauncher: ActivityResultLauncher<Intent>
    private lateinit var btnCheckUpdates: Button
    private lateinit var unknownSourcesLauncher: ActivityResultLauncher<Intent>
    private lateinit var updateController: UpdateUiController
    private var updateDialog: AlertDialog? = null
    private var downloadProgressBar: ProgressBar? = null
    private var downloadProgressText: TextView? = null

    // Driver History (Ajustes card): private account plus the XLSX download
    private lateinit var tvDriverHistoryStatus: TextView
    private lateinit var etDriverHistoryEmail: EditText
    private lateinit var etDriverHistoryPassword: EditText
    private lateinit var btnDriverHistorySignIn: Button
    private lateinit var btnDriverHistoryRegister: Button
    private lateinit var btnDriverHistorySignOut: Button
    private lateinit var btnDriverHistoryDownload: Button
    private lateinit var tvDriverHistoryNotice: TextView
    private lateinit var tvDriverHistoryDiagnostic: TextView
    private lateinit var btnDriverHistoryCopyDiagnostic: Button
    private lateinit var createExcelDocumentLauncher: ActivityResultLauncher<String>
    private var driverHistorySettings: DriverHistorySettings? = null
    private var driverHistoryDownload: DriverHistoryDownload? = null

    /** Bounded, scrubbed text of the latest failed attempt, ready for "Copiar diagnóstico". */
    private var driverHistoryDiagnosticText: String? = null

    /** Workbook already generated and waiting for the driver to pick a destination. */
    private var preparedDriverHistoryDownload: PreparedDriverHistoryDownload? = null
    private var isDriverHistoryBusy = false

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
        btnCloseEverything = findViewById(R.id.btnCloseEverything)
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
        btnHelp = findViewById(R.id.btnHelp)
        btnToggleDiagnostics = findViewById(R.id.btnToggleDiagnostics)
        layoutDiagnosticsContent = findViewById(R.id.layoutDiagnosticsContent)
        tvToggleDiagnosticsIcon = findViewById(R.id.tvToggleDiagnosticsIcon)

        // Master Activation & Mode Views Binding
        tvBotStatusBadge = findViewById(R.id.tvBotStatusBadge)
        tvBotStatusTitle = findViewById(R.id.tvBotStatusTitle)
        tvBotStatusSubtitle = findViewById(R.id.tvBotStatusSubtitle)
        tvModeHelp = findViewById(R.id.tvModeHelp)
        btnModeRendimiento = findViewById(R.id.btnModeRendimiento)
        btnModeDestino = findViewById(R.id.btnModeDestino)
        tvModeDescription = findViewById(R.id.tvModeDescription)
        cardContextualDestino = findViewById(R.id.cardContextualDestino)
        cardContextualRendimiento = findViewById(R.id.cardContextualRendimiento)
        spSavedDestinations = findViewById(R.id.spSavedDestinations)
        etMaxDestinationDeviationKm = findViewById(R.id.etMaxDestinationDeviationKm)

        // Rendimiento SeekBars Binding
        tvRendimientoPriceValue = findViewById(R.id.tvRendimientoPriceValue)
        sliderRendimientoPrice = findViewById(R.id.sliderRendimientoPrice)
        tvRendimientoHourlyValue = findViewById(R.id.tvRendimientoHourlyValue)
        sliderRendimientoHourly = findViewById(R.id.sliderRendimientoHourly)
        switchLimitPickupRendimiento = findViewById(R.id.switchLimitPickupRendimiento)
        layoutRendimientoPickup = findViewById(R.id.layoutRendimientoPickup)
        tvRendimientoPickupValue = findViewById(R.id.tvRendimientoPickupValue)
        sliderRendimientoPickup = findViewById(R.id.sliderRendimientoPickup)
        tvRendimientoPickupTimeValue = findViewById(R.id.tvRendimientoPickupTimeValue)
        sliderRendimientoPickupTime = findViewById(R.id.sliderRendimientoPickupTime)
        tvRendimientoTripValue = findViewById(R.id.tvRendimientoTripValue)
        sbRendimientoTrip = findViewById(R.id.sbRendimientoTrip)
        tvRendimientoPriceHelp = findViewById(R.id.tvRendimientoPriceHelp)
        tvRendimientoHourlyHelp = findViewById(R.id.tvRendimientoHourlyHelp)
        tvRendimientoPickupHelp = findViewById(R.id.tvRendimientoPickupHelp)
        tvRendimientoPickupTimeHelp = findViewById(R.id.tvRendimientoPickupTimeHelp)
        tvRendimientoTripHelp = findViewById(R.id.tvRendimientoTripHelp)

        // Analytics Views Binding
        tvAnalyticsOffersCount = findViewById(R.id.tvAnalyticsOffersCount)
        tvAnalyticsAvgRate = findViewById(R.id.tvAnalyticsAvgRate)
        tvAnalyticsEfficiencyScore = findViewById(R.id.tvAnalyticsEfficiencyScore)
        btnRefreshAnalytics = findViewById(R.id.btnRefreshAnalytics)
        tvAuditScoreBadge = findViewById(R.id.tvAuditScoreBadge)
        tvAuditSummaryText = findViewById(R.id.tvAuditSummaryText)
        layoutAuditedTripsContainer = findViewById(R.id.layoutAuditedTripsContainer)
        layoutTopZonesContainer = findViewById(R.id.layoutTopZonesContainer)
        tvTopZonesCount = findViewById(R.id.tvTopZonesCount)
        tvHistoryCount = findViewById(R.id.tvHistoryCount)
        tvHistoryEmpty = findViewById(R.id.tvHistoryEmpty)
        layoutHistoryContainer = findViewById(R.id.layoutHistoryContainer)

        btnRefreshAnalytics.setOnClickListener {
            loadAnalyticsDashboard()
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
                    // The live-log collector skips work while its view is hidden; refresh on show.
                    tvLiveLogs.post {
                        if (scrollLogs.isShown) {
                            tvLiveLogs.text = com.uberprofit.calculator.util.AppLogger.logsFlow.value
                            scrollLogs.fullScroll(android.view.View.FOCUS_DOWN)
                        }
                    }
                    true
                }
                else -> false
            }
        }

        btnModeRendimiento.setOnClickListener {
            applyOperationMode(OperationMode.RENDIMIENTO)
        }
        btnModeDestino.setOnClickListener {
            applyOperationMode(OperationMode.DESTINO)
        }

        tvModeHelp.setOnClickListener {
            showModeHelpDialog()
        }

        setupDestinationSpinner()
        setupRendimientoSeekBars()

        btnHelp.setOnClickListener {
            showHudHelpDialog()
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

        notificationPermissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (!granted) {
                AppLogger.w("PERM", "POST_NOTIFICATIONS denegado: el aviso del servicio OCR no se verá en la barra de estado")
            }
        }
        requestNotificationPermissionIfNeeded()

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
        setupInAppUpdates()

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

        btnCloseEverything.setOnClickListener {
            showCloseEverythingDialog()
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
                    // Uber offers can appear over other apps; a single-app capture misses them.
                    // Android still asks for consent before sharing the entire display.
                    val captureIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        projectionManager.createScreenCaptureIntent(
                            MediaProjectionConfig.createConfigForDefaultDisplay()
                        )
                    } else {
                        projectionManager.createScreenCaptureIntent()
                    }
                    mediaProjectionLauncher.launch(captureIntent)
                }
            }
        }

        btnTestOcrScan.setOnClickListener {
            if (!ScreenOcrService.isServiceRunning) {
                AlertDialog.Builder(this)
                    .setTitle("Lector OCR no está activo")
                    .setMessage("Para probar el reconocimiento OCR en pantalla, primero activá el botón:\n\n'3. Activar Lector OCR'\n\ny aceptá compartir toda la pantalla con Android. Así puede detectar ofertas visibles de Uber mientras usás otras apps. La captura puede incluir contenido privado de esas apps; detené el lector cuando no lo necesites.")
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
                if (!overlayMgr.isBotActive) {
                    Toast.makeText(this, "El botón flotante está oculto. Activá el bot primero.", Toast.LENGTH_SHORT).show()
                } else {
                    overlayMgr.recenterHud()
                    Toast.makeText(this, "Ventana flotante recentrada en pantalla ✅", Toast.LENGTH_SHORT).show()
                }
            }
        }

        btnTestDebugBanner.text = "👁️ Activar Asistente Flotante Permanente"
        btnTestDebugBanner.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Primero autorizá la Ventana Flotante (Paso 1)", Toast.LENGTH_LONG).show()
            } else {
                val overlayMgr = OverlayManager.getInstance(this)
                if (!overlayMgr.isBotActive) {
                    Toast.makeText(this, "El asistente está apagado. Activá el bot para mostrarlo.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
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
                            val fileName = "screenshot_${UUID.randomUUID()}.jpg"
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

        setupDriverHistoryCard()

        if (intent.getBooleanExtra("OPEN_FEEDBACK_DIALOG", false)) {
            bottomNavigation.selectedItemId = R.id.nav_ajustes
            scrollTabAjustes.post {
                scrollTabAjustes.smoothScrollTo(0, cardFeedback.top)
                etFeedbackNotes.requestFocus()
            }
        }
    }

    /**
     * Android 13+ exige POST_NOTIFICATIONS para mostrar el aviso del servicio en primer plano.
     * Sin el permiso, Danub monitorea en silencio y el conductor no puede saber que esta activo.
     */
    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) return
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    /**
     * Wires the private history card (spec S1-S4, task T3): e-mail/password sign-in, registration,
     * sign-out, status and "Descargar Excel".
     *
     * It uses the process runtime seam installed by [UberProfitApplication], so the account, the
     * private transport and the queue are exactly the ones the capture path already uses. The
     * legacy analytics client is never involved.
     */
    private fun setupDriverHistoryCard() {
        tvDriverHistoryStatus = findViewById(R.id.tvDriverHistoryStatus)
        etDriverHistoryEmail = findViewById(R.id.etDriverHistoryEmail)
        etDriverHistoryPassword = findViewById(R.id.etDriverHistoryPassword)
        btnDriverHistorySignIn = findViewById(R.id.btnDriverHistorySignIn)
        btnDriverHistoryRegister = findViewById(R.id.btnDriverHistoryRegister)
        btnDriverHistorySignOut = findViewById(R.id.btnDriverHistorySignOut)
        btnDriverHistoryDownload = findViewById(R.id.btnDriverHistoryDownload)
        tvDriverHistoryNotice = findViewById(R.id.tvDriverHistoryNotice)
        tvDriverHistoryDiagnostic = findViewById(R.id.tvDriverHistoryDiagnostic)
        btnDriverHistoryCopyDiagnostic = findViewById(R.id.btnDriverHistoryCopyDiagnostic)

        // The workbook is generated before the picker, so cancelling the picker never leaves a
        // half-written document. The launcher only copies the finished private file.
        createExcelDocumentLauncher = registerForActivityResult(
            ActivityResultContracts.CreateDocument(DriverHistoryDownload.XLSX_MIME_TYPE)
        ) { uri: Uri? ->
            deliverPreparedDriverHistory(uri)
        }

        val services = (application as? UberProfitApplication)?.driverHistoryServices()
        driverHistorySettings = services?.settings
        driverHistoryDownload = services?.download
        if (services == null) {
            AppLogger.w(DRIVER_HISTORY_UI_TAG, "Historial privado no disponible: tarjeta deshabilitada")
            btnDriverHistorySignIn.isEnabled = false
            btnDriverHistoryRegister.isEnabled = false
            btnDriverHistoryDownload.isEnabled = false
            renderDriverHistoryNotice(getString(R.string.driver_history_unavailable), COLOR_HEX_WARNING)
            return
        }

        btnDriverHistorySignIn.setOnClickListener { signInDriverHistory() }
        btnDriverHistoryRegister.setOnClickListener { registerDriverHistory() }
        btnDriverHistorySignOut.setOnClickListener { signOutDriverHistory() }
        btnDriverHistoryDownload.setOnClickListener { startDriverHistoryDownload() }
        btnDriverHistoryCopyDiagnostic.setOnClickListener { copyDriverHistoryDiagnostic() }
        renderDriverHistoryDiagnostic(null)
        renderDriverHistoryStatus()
        // Show the persisted account instead of a signed-out flash after a restart. This is the
        // same idempotent restore the application already runs once per process.
        refreshDriverHistorySession()
    }

    /** Loads the persisted session for the card; runs off the main thread. */
    private fun refreshDriverHistorySession() {
        val settings = driverHistorySettings ?: return
        lifecycleScope.launch {
            val restored = withContext(Dispatchers.IO) { settings.restore() }
            renderDriverHistoryStatus()
            restored.onFailure {
                renderDriverHistoryNotice(getString(R.string.driver_history_restore_failed), COLOR_HEX_WARNING)
                AppLogger.w(DRIVER_HISTORY_UI_TAG, "La sesión guardada del conductor no se pudo cargar")
            }
        }
    }

    private fun signInDriverHistory() {
        val settings = driverHistorySettings ?: return
        val email = etDriverHistoryEmail.text.toString()
        val password = etDriverHistoryPassword.text.toString()
        setDriverHistoryBusy(true)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { settings.signIn(email, password) }
            etDriverHistoryPassword.setText("")
            setDriverHistoryBusy(false)
            result.onSuccess {
                renderDriverHistoryNotice(getString(R.string.driver_history_signed_in_notice), COLOR_HEX_ACTIVE)
            }.onFailure { error ->
                renderDriverHistoryNotice(driverHistoryAccountMessage(error), COLOR_HEX_INACTIVE)
                AppLogger.w(DRIVER_HISTORY_UI_TAG, "Inicio de sesión del conductor rechazado")
            }
            renderDriverHistoryStatus()
        }
    }

    private fun registerDriverHistory() {
        val settings = driverHistorySettings ?: return
        val email = etDriverHistoryEmail.text.toString()
        val password = etDriverHistoryPassword.text.toString()
        setDriverHistoryBusy(true)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { settings.register(email, password) }
            etDriverHistoryPassword.setText("")
            setDriverHistoryBusy(false)
            result.onSuccess { outcome ->
                val message = when (outcome) {
                    DriverHistorySignUp.SignedIn ->
                        getString(R.string.driver_history_signed_in_notice)
                    DriverHistorySignUp.ConfirmationPending ->
                        getString(R.string.driver_history_confirmation_pending)
                }
                val color = when (outcome) {
                    DriverHistorySignUp.SignedIn -> COLOR_HEX_ACTIVE
                    DriverHistorySignUp.ConfirmationPending -> COLOR_HEX_WARNING
                }
                renderDriverHistoryNotice(message, color)
            }.onFailure { error ->
                renderDriverHistoryNotice(driverHistoryAccountMessage(error), COLOR_HEX_INACTIVE)
                AppLogger.w(DRIVER_HISTORY_UI_TAG, "Registro del conductor rechazado")
            }
            renderDriverHistoryStatus()
        }
    }

    private fun signOutDriverHistory() {
        val settings = driverHistorySettings ?: return
        setDriverHistoryBusy(true)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { settings.signOut() }
            setDriverHistoryBusy(false)
            result.onSuccess {
                // Signing out ends the attempt: no diagnostic may outlive the account it described.
                driverHistoryDownload?.clearDiagnostic()
                renderDriverHistoryDiagnostic(null)
                renderDriverHistoryNotice(getString(R.string.driver_history_signed_out_notice), COLOR_HEX_SECONDARY)
            }.onFailure { error ->
                renderDriverHistoryNotice(driverHistoryAccountMessage(error), COLOR_HEX_INACTIVE)
                AppLogger.w(DRIVER_HISTORY_UI_TAG, "El cierre de sesión del conductor no se completó")
            }
            renderDriverHistoryStatus()
        }
    }

    /**
     * Generates the workbook off the main thread and only then opens the destination picker.
     *
     * Pending private captures are flushed first; if that cannot be confirmed the driver is told
     * explicitly that the file may not contain every queued trip.
     */
    private fun startDriverHistoryDownload() {
        val download = driverHistoryDownload ?: return
        if (isDriverHistoryBusy || preparedDriverHistoryDownload != null) return
        setDriverHistoryBusy(true)
        renderDriverHistoryNotice(getString(R.string.driver_history_preparing), COLOR_HEX_SECONDARY)
        lifecycleScope.launch {
            val prepared = download.prepare()
            setDriverHistoryBusy(false)
            prepared.onSuccess { pending ->
                preparedDriverHistoryDownload = pending
                renderDriverHistoryDiagnostic(null)
                when {
                    pending.pendingUploads == null -> renderDriverHistoryNotice(
                        getString(R.string.driver_history_pending_unconfirmed),
                        COLOR_HEX_WARNING
                    )
                    pending.pendingUploads > 0 -> renderDriverHistoryNotice(
                        getString(R.string.driver_history_pending_some, pending.pendingUploads),
                        COLOR_HEX_WARNING
                    )
                }
                renderDriverHistoryStatus()
                createExcelDocumentLauncher.launch(pending.suggestedFileName)
            }.onFailure { error ->
                renderDriverHistoryNotice(driverHistoryDownloadMessage(error), COLOR_HEX_INACTIVE)
                renderDriverHistoryDiagnostic(driverHistoryDiagnosticsText())
                AppLogger.w(DRIVER_HISTORY_UI_TAG, "El Excel del conductor no se pudo preparar")
            }
            renderDriverHistoryStatus()
        }
    }

    /**
     * Copies the finished private workbook into the document the driver picked.
     *
     * The download seam re-checks the account first, so a sign-out or an account switch while the
     * picker was open discards the file instead of handing it to another driver.
     */
    private fun deliverPreparedDriverHistory(uri: Uri?) {
        val prepared = preparedDriverHistoryDownload
        preparedDriverHistoryDownload = null
        val download = driverHistoryDownload
        if (prepared == null || download == null) {
            if (uri != null) {
                renderDriverHistoryNotice(getString(R.string.driver_history_cancelled), COLOR_HEX_SECONDARY)
            }
            renderDriverHistoryStatus()
            return
        }
        renderDriverHistoryStatus()
        if (uri == null) {
            download.discard(prepared)
            renderDriverHistoryNotice(getString(R.string.driver_history_cancelled), COLOR_HEX_SECONDARY)
            return
        }

        setDriverHistoryBusy(true)
        renderDriverHistoryNotice(getString(R.string.driver_history_preparing), COLOR_HEX_SECONDARY)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                download.deliver(prepared) { file -> copyDriverHistoryWorkbook(uri, file) }
            }
            setDriverHistoryBusy(false)
            result.onSuccess { summary ->
                renderDriverHistoryDiagnostic(null)
                renderDriverHistoryNotice(
                    getString(R.string.driver_history_saved, summary.offerCount, summary.completedTripCount),
                    COLOR_HEX_ACTIVE
                )
            }.onFailure { error ->
                renderDriverHistoryNotice(driverHistoryDownloadMessage(error), COLOR_HEX_INACTIVE)
                renderDriverHistoryDiagnostic(driverHistoryDiagnosticsText())
                AppLogger.w(DRIVER_HISTORY_UI_TAG, "El Excel del conductor no se guardó en el destino elegido")
            }
            renderDriverHistoryStatus()
        }
    }

    /** Copies the private workbook into the picked `content://` document. */
    private fun copyDriverHistoryWorkbook(uri: Uri, file: File): Result<Unit> = try {
        // "wt" truncates a destination the driver chose to overwrite; some providers only accept
        // the plain write mode, which is still a full replacement for a new document.
        val destination = contentResolver.openOutputStream(uri, "wt")
            ?: contentResolver.openOutputStream(uri)
            ?: throw IOException("The picked destination could not be opened")
        destination.use { output ->
            file.inputStream().use { input -> input.copyTo(output) }
        }
        Result.success(Unit)
    } catch (error: Exception) {
        Result.failure(error)
    }

    private fun renderDriverHistoryStatus() {
        val status = driverHistorySettings?.status() ?: return
        when {
            !status.signedIn -> {
                tvDriverHistoryStatus.text = getString(R.string.driver_history_status_signed_out)
                tvDriverHistoryStatus.setTextColor(COLOR_HEX_MUTED)
            }
            status.accessExpired -> {
                tvDriverHistoryStatus.text = status.email?.let {
                    getString(R.string.driver_history_status_expired, it)
                } ?: getString(R.string.driver_history_status_signed_in_unknown)
                tvDriverHistoryStatus.setTextColor(COLOR_HEX_WARNING)
            }
            else -> {
                tvDriverHistoryStatus.text = status.email?.let {
                    getString(R.string.driver_history_status_signed_in, it)
                } ?: getString(R.string.driver_history_status_signed_in_unknown)
                tvDriverHistoryStatus.setTextColor(COLOR_HEX_ACTIVE)
            }
        }
        btnDriverHistorySignOut.visibility = if (status.signedIn) View.VISIBLE else View.GONE
        applyDriverHistoryControls(status)
    }

    private fun applyDriverHistoryControls(status: DriverHistoryAccountStatus? = driverHistorySettings?.status()) {
        val enabled = !isDriverHistoryBusy
        btnDriverHistorySignIn.isEnabled = enabled
        btnDriverHistoryRegister.isEnabled = enabled
        btnDriverHistorySignOut.isEnabled = enabled
        etDriverHistoryEmail.isEnabled = enabled
        etDriverHistoryPassword.isEnabled = enabled
        btnDriverHistoryDownload.isEnabled =
            enabled && status?.signedIn == true && preparedDriverHistoryDownload == null
    }

    private fun setDriverHistoryBusy(busy: Boolean) {
        isDriverHistoryBusy = busy
        applyDriverHistoryControls()
    }

    private fun renderDriverHistoryNotice(message: String, color: Int) {
        tvDriverHistoryNotice.visibility = View.VISIBLE
        tvDriverHistoryNotice.text = message
        tvDriverHistoryNotice.setTextColor(color)
    }

    /**
     * Renders the bounded diagnostic of the latest failed attempt next to "Copiar diagnóstico".
     *
     * Only the app-owned structured facts are shown: the text never contains a raw error message,
     * a token, an e-mail, an id, a URL, a path or workbook content (spec S7).
     */
    private fun renderDriverHistoryDiagnostic(text: String?) {
        driverHistoryDiagnosticText = text?.takeIf { it.isNotBlank() }
        val visible = if (driverHistoryDiagnosticText == null) View.GONE else View.VISIBLE
        tvDriverHistoryDiagnostic.visibility = visible
        btnDriverHistoryCopyDiagnostic.visibility = visible
        tvDriverHistoryDiagnostic.text = driverHistoryDiagnosticText.orEmpty()
    }

    /** The copyable text for the latest attempt, or `null` when there is nothing to copy. */
    private fun driverHistoryDiagnosticsText(): String? =
        driverHistoryDownload?.latestDiagnostic()?.render(
            appVersion = BuildConfig.VERSION_NAME,
            appBuild = BuildConfig.VERSION_CODE.toString()
        )

    /** Puts the latest diagnostic on the clipboard so it can be pasted through Tailscale. */
    private fun copyDriverHistoryDiagnostic() {
        val text = driverHistoryDiagnosticText ?: return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(
            ClipData.newPlainText(getString(R.string.driver_history_diagnostic_clip_label), text)
        )
        Toast.makeText(this, getString(R.string.driver_history_diagnostic_copied), Toast.LENGTH_SHORT).show()
    }

    /** Spanish copy for a refused/failed account action; technical detail stays in the log. */
    private fun driverHistoryAccountMessage(error: Throwable): String =
        when ((error as? DriverHistoryAccountException)?.reason) {
            DriverHistoryAccountException.Reason.MISSING_CREDENTIALS ->
                getString(R.string.driver_history_missing_credentials)
            DriverHistoryAccountException.Reason.BUSY -> getString(R.string.driver_history_busy)
            DriverHistoryAccountException.Reason.SIGN_IN_FAILED ->
                getString(R.string.driver_history_sign_in_failed)
            DriverHistoryAccountException.Reason.SIGN_UP_FAILED ->
                getString(R.string.driver_history_sign_up_failed)
            DriverHistoryAccountException.Reason.SIGN_OUT_FAILED ->
                getString(R.string.driver_history_sign_out_failed)
            DriverHistoryAccountException.Reason.RESTORE_FAILED ->
                getString(R.string.driver_history_restore_failed)
            null -> getString(R.string.driver_history_operation_failed)
        }

    /** Spanish copy for a refused/failed download; the exception itself never reaches the UI. */
    private fun driverHistoryDownloadMessage(error: Throwable): String =
        when ((error as? DriverHistoryDownloadException)?.reason) {
            DriverHistoryDownloadException.Reason.NOT_SIGNED_IN ->
                getString(R.string.driver_history_not_signed_in)
            DriverHistoryDownloadException.Reason.BUSY -> getString(R.string.driver_history_busy)
            DriverHistoryDownloadException.Reason.OWNER_CHANGED ->
                getString(R.string.driver_history_owner_changed)
            DriverHistoryDownloadException.Reason.SESSION_UNAVAILABLE ->
                getString(R.string.driver_history_session_unavailable)
            DriverHistoryDownloadException.Reason.EXPORT_FAILED ->
                getString(R.string.driver_history_export_failed)
            DriverHistoryDownloadException.Reason.DESTINATION_FAILED ->
                getString(R.string.driver_history_destination_failed)
            null -> getString(R.string.driver_history_operation_failed)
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
        lifecycleScope.launch(Dispatchers.IO) {
            TripRatingSync.flush(applicationContext)
            val runtime = DriverHistoryRuntimeHolder.current()
            val count = runtime?.countTodayCompletedTrips()
                ?: getSupabaseClient().fetchCompletedTrips(limit = 200).getOrNull()
                    ?.let { trips -> TripDecisionAuditor().filterForLocalDay(trips).size }
            if (count != null) TripDayCountStore.seed(applicationContext, count)
        }
        if (::updateController.isInitialized && updateController.state.value is UpdateUiState.Idle) {
            updateController.startAutomaticCheck()
        }
        if (Settings.canDrawOverlays(this) && ScreenOcrService.isServiceRunning) {
            OverlayManager.getInstance(this).ensureHudAttached()
        }
    }

    override fun onDestroy() {
        // Un libro que nunca llego a destino no debe sobrevivir a la pantalla.
        preparedDriverHistoryDownload?.let { prepared -> driverHistoryDownload?.discard(prepared) }
        preparedDriverHistoryDownload = null
        dismissUpdateDialog()
        if (::updateController.isInitialized) updateController.onHostDestroyed()
        super.onDestroy()
    }

    private fun setupInAppUpdates() {
        btnCheckUpdates = findViewById(R.id.btnCheckUpdates)
        updateController = UpdateUiController(lifecycleScope, BuildConfig.VERSION_CODE.toLong(), AndroidUpdateGateway(this))
        unknownSourcesLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            updateController.onPermissionSettingsReturned()
        }
        btnCheckUpdates.setOnClickListener { updateController.startCheck() }
        lifecycleScope.launch { updateController.state.collect(::renderUpdateState) }
    }

    private fun renderUpdateState(state: UpdateUiState) {
        btnCheckUpdates.isEnabled = !state.isActiveFlow
        btnCheckUpdates.text = getString(if (state is UpdateUiState.Checking) R.string.btn_checking_updates else R.string.btn_check_updates)
        if (state is UpdateUiState.Checking && state.automatic) {
            dismissUpdateDialog()
            return
        }
        if (state is UpdateUiState.Downloading && downloadProgressBar != null && downloadProgressText != null) {
            downloadProgressBar?.progress = state.progressPercent
            downloadProgressText?.text = getString(R.string.update_downloading_progress, state.manifest.versionName, state.progressPercent)
            return
        }
        dismissUpdateDialog()
        when (state) {
            UpdateUiState.Idle, UpdateUiState.AwaitingPermissionReturn -> Unit
            is UpdateUiState.Checking -> showProgressUpdateDialog(R.string.update_checking_title, getString(R.string.update_checking_msg), false)
            is UpdateUiState.Downloading -> showProgressUpdateDialog(
                R.string.update_downloading_title, getString(R.string.update_downloading_progress, state.manifest.versionName, state.progressPercent), true, state.progressPercent
            )
            is UpdateUiState.Verifying -> showProgressUpdateDialog(R.string.update_downloading_title, getString(R.string.update_verifying_msg), false)
            is UpdateUiState.UpToDate -> showUpdateAlert(R.string.update_up_to_date_title, getString(R.string.update_up_to_date_msg, BuildConfig.VERSION_NAME), R.string.update_btn_close, null, null) { updateController.dismissTerminalState() }
            is UpdateUiState.Unavailable -> showUpdateAlert(R.string.update_unavailable_title, getString(R.string.update_unavailable_msg), R.string.update_btn_close, null, null) { updateController.dismissTerminalState() }
            is UpdateUiState.Invalid -> showUpdateAlert(R.string.update_invalid_title, state.reason, R.string.update_btn_close, null, null) { updateController.dismissTerminalState() }
            is UpdateUiState.NetworkError -> showUpdateAlert(R.string.update_error_title, state.message, R.string.update_btn_close, null, null) { updateController.dismissTerminalState() }
            is UpdateUiState.InstallRejected -> showUpdateAlert(R.string.update_rejected_title, state.reason, R.string.update_btn_close, null, null) { updateController.dismissTerminalState() }
            is UpdateUiState.InstallerLaunched -> {
                Toast.makeText(this, R.string.update_installer_opened, Toast.LENGTH_LONG).show()
                updateController.dismissTerminalState()
            }
            is UpdateUiState.UpdateAvailable -> showUpdateAvailableDialog(state)
            is UpdateUiState.PermissionRequired -> showUpdateAlert(
                if (state.retryAfterDenial) R.string.update_perm_retry_title else R.string.update_perm_title,
                getString(if (state.retryAfterDenial) R.string.update_perm_retry_msg else R.string.update_perm_msg),
                if (state.retryAfterDenial) R.string.update_perm_retry else R.string.update_perm_open,
                { launchIntentSafely(state.settingsIntent) { if (updateController.markLaunchingSettings()) unknownSourcesLauncher.launch(it) } },
                R.string.update_btn_cancel
            ) { updateController.cancel() }
            is UpdateUiState.ReadyToInstall -> showUpdateAlert(
                R.string.update_ready_title, getString(R.string.update_ready_msg, state.manifest.versionName),
                R.string.update_btn_install, { launchIntentSafely(state.installIntent) { startActivity(it); updateController.onInstallerLaunched() } },
                R.string.update_btn_later
            ) { updateController.cancel() }
        }
    }

    private fun showProgressUpdateDialog(titleRes: Int, message: String, determinate: Boolean, progress: Int = 0) {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, 0) }
        val tv = TextView(this).apply { text = message; setTextColor(COLOR_HEX_SECONDARY) }
        val bar = if (determinate) ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; this.progress = progress } else ProgressBar(this)
        box.addView(tv); box.addView(bar)
        downloadProgressBar = if (determinate) bar else null; downloadProgressText = if (determinate) tv else null
        updateDialog = AlertDialog.Builder(this).setTitle(titleRes).setView(box)
            .setNegativeButton(R.string.update_btn_cancel) { _, _ -> updateController.cancel() }
            .setOnCancelListener { updateController.cancel() }.show()
    }

    private fun showUpdateAvailableDialog(state: UpdateUiState.UpdateAvailable) {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, 0) }
        box.addView(TextView(this).apply { text = getString(R.string.update_available_version, state.manifest.versionName, state.manifest.versionCode); setTextColor(COLOR_HEX_ACTIVE) })
        val notes = TextView(this).apply { autoLinkMask = 0; linksClickable = false; movementMethod = null; setPadding(0, pad / 2, 0, 0); setText(state.manifest.releaseNotes) }
        box.addView(ScrollView(this).apply { addView(notes) })
        updateDialog = AlertDialog.Builder(this).setTitle(getString(R.string.update_available_title, state.manifest.versionName)).setView(box)
            .setPositiveButton(R.string.update_btn_update) { _, _ -> updateController.startDownload() }
            .setNegativeButton(R.string.update_btn_later) { _, _ -> updateController.cancel() }
            .setOnCancelListener { updateController.cancel() }.show()
    }

    private fun showUpdateAlert(titleRes: Int, msg: String, posRes: Int, onPos: (() -> Unit)?, negRes: Int?, onDismissOrNeg: () -> Unit) {
        val b = AlertDialog.Builder(this).setTitle(titleRes).setMessage(msg)
            .setPositiveButton(posRes) { _, _ -> if (onPos != null) onPos() else onDismissOrNeg() }
            .setOnCancelListener { onDismissOrNeg() }
        if (negRes != null) b.setNegativeButton(negRes) { _, _ -> onDismissOrNeg() }
        updateDialog = b.show()
    }

    private inline fun launchIntentSafely(intent: Intent?, launch: (Intent) -> Unit) {
        if (intent == null) { updateController.onLaunchFailed(getString(R.string.update_launch_error)); return }
        try { launch(intent) }
        catch (e: ActivityNotFoundException) { updateController.onLaunchFailed(e.message ?: getString(R.string.update_launch_error)) }
        catch (e: SecurityException) { updateController.onLaunchFailed(e.message ?: getString(R.string.update_launch_error)) }
    }

    private fun dismissUpdateDialog() {
        downloadProgressBar = null; downloadProgressText = null
        updateDialog?.let { if (it.isShowing) it.dismiss() }; updateDialog = null
    }

    private fun showCloseEverythingDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.close_everything_title)
            .setMessage(R.string.close_everything_message)
            .setPositiveButton(R.string.close_everything_confirm) { _, _ -> closeEverythingCompletely() }
            .setNegativeButton(R.string.close_everything_cancel, null)
            .show()
    }

    private fun closeEverythingCompletely() {
        // 1. Stop the OCR reader so its teardown cannot reactivate the HUD.
        if (ScreenOcrService.isServiceRunning) {
            try {
                startService(Intent(this, ScreenOcrService::class.java).apply {
                    action = ScreenOcrService.ACTION_STOP
                })
            } catch (e: Exception) {
                AppLogger.w("OCR", "No se pudo detener el lector OCR: ${e.javaClass.simpleName} - ${e.message}")
            }
        }
        // 2. Remove the floating HUD and any offer overlay immediately.
        val overlayManager = OverlayManager.getInstance(this)
        overlayManager.setBotActive(false)
        overlayManager.clearOfferEvaluation()
        overlayManager.detachHud()
        // 3. Disable the system accessibility service so nothing keeps monitoring.
        UberAccessibilityService.shutdown()
        Toast.makeText(this, R.string.close_everything_done, Toast.LENGTH_SHORT).show()
        finishAndRemoveTask()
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

        btnCloseEverything.visibility =
            if (ScreenOcrService.isServiceRunning || hasAccessibility) View.VISIBLE else View.GONE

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
            tvBotStatusBadge.text = getString(R.string.bot_status_active)
            tvBotStatusBadge.setTextColor(COLOR_HEX_ACTIVE)
            tvBotStatusTitle.text = getString(R.string.bot_title_activated)
            tvBotStatusSubtitle.text = "Asistente escaneando ofertas en pantalla automáticamente."
            btnOcrPermission.text = getString(R.string.btn_stop_bot)
            btnOcrPermission.backgroundTintList = STATE_LIST_STOP
        } else if (hasOverlay && hasAccessibility) {
            cardPermissionWarning.visibility = View.GONE
            tvBotStatusBadge.text = getString(R.string.bot_status_touch_to_activate)
            tvBotStatusBadge.setTextColor(COLOR_HEX_WARNING)
            tvBotStatusTitle.text = getString(R.string.bot_title_deactivated)
            tvBotStatusSubtitle.text = "Toca para activar el asistente de análisis automático de viajes."
            btnOcrPermission.text = getString(R.string.btn_activate_bot)
            btnOcrPermission.backgroundTintList = STATE_LIST_START
        } else {
            cardPermissionWarning.visibility = View.VISIBLE
            tvBotStatusBadge.text = getString(R.string.bot_status_permissions_needed)
            tvBotStatusBadge.setTextColor(COLOR_HEX_DANGER)
            tvBotStatusTitle.text = getString(R.string.bot_title_permissions_pending)
            tvBotStatusSubtitle.text = "Concedé ventana flotante y accesibilidad para continuar."
            btnOcrPermission.text = if (ScreenOcrService.isServiceRunning) {
                getString(R.string.btn_stop_bot)
            } else {
                getString(R.string.btn_activate_bot)
            }
            btnOcrPermission.backgroundTintList =
                if (ScreenOcrService.isServiceRunning) STATE_LIST_STOP else STATE_LIST_START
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
                "• 🟢 Rendimiento:\nPrioriza el margen neto de cada carrera ($/km y $/h). Configura tus límites de recogida por distancia y por tiempo.\n\n" +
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

        // 4b. Tiempo de Recogida (2 min - 25 min) con 2 pulgares
        val pickupGreenTime = prefs.getFloat(KEY_RENDIMIENTO_PICKUP_GREEN_TIME, DEFAULT_RENDIMIENTO_PICKUP_GREEN_TIME)
        val pickupMaxTime = prefs.getFloat(KEY_RENDIMIENTO_MAX_PICKUP_TIME, DEFAULT_RENDIMIENTO_MAX_PICKUP_TIME)
        sliderRendimientoPickupTime.setValues(pickupGreenTime.coerceIn(2.0f, pickupMaxTime), pickupMaxTime.coerceIn(pickupGreenTime, 25.0f))

        fun updatePickupTimeLabel(green: Float, max: Float) {
            tvRendimientoPickupTimeValue.text = "🟢 < %.0fm · 🟠 %.0fm-%.0fm · 🔴 > %.0fm".format(Locale.US, green, green, max, max)
        }
        updatePickupTimeLabel(pickupGreenTime, pickupMaxTime)

        sliderRendimientoPickupTime.addOnChangeListener { slider, _, fromUser ->
            val vals = slider.values
            if (vals.size >= 2) {
                val green = vals[0]
                val max = vals[1]
                updatePickupTimeLabel(green, max)
                if (fromUser) {
                    prefs.edit()
                        .putFloat(KEY_RENDIMIENTO_PICKUP_GREEN_TIME, green)
                        .putFloat(KEY_RENDIMIENTO_MAX_PICKUP_TIME, max)
                        .apply()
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

        tvRendimientoPickupTimeHelp.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("⏱️ Tiempo máximo de recogida")
                .setMessage("Límite de tiempo en minutos hacia el punto de inicio del pasajero. Si por tráfico o embotellamiento la recogida supera tu límite configurado, se pintará de rojo para protegerte de pérdidas de tiempo.")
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
        val layoutCiclopaseoWarning = dialogView.findViewById<View>(R.id.layoutCiclopaseoWarning)
        val tvCiclopaseoTitle = dialogView.findViewById<TextView>(R.id.tvCiclopaseoTitle)

        val cal = java.util.Calendar.getInstance()
        val isSunday = com.uberprofit.calculator.domain.QuitoCiclopaseoGuard.isSunday(cal)
        val isCiclopaseoActiveNow = com.uberprofit.calculator.domain.QuitoCiclopaseoGuard.isCiclopaseoActive(cal)
        if (isSunday) {
            layoutCiclopaseoWarning?.visibility = View.VISIBLE
            if (isCiclopaseoActiveNow) {
                tvCiclopaseoTitle?.text = "🚲 Ciclopaseo Activo Ahora (08:00 - 16:00)"
                layoutCiclopaseoWarning?.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#33EF4444"))
            } else {
                tvCiclopaseoTitle?.text = "🚲 Alerta: Ciclopaseo Hoy (08:00 - 16:00)"
                layoutCiclopaseoWarning?.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#33EAB308"))
            }
        } else {
            layoutCiclopaseoWarning?.visibility = View.GONE
        }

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
            if (version < 5) {
                val savedDangerZones = prefs.getString(KEY_DANGER_ZONES, null)
                if (!savedDangerZones.isNullOrBlank()) {
                    val zones = savedDangerZones.split(',', '\n', ';')
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                    if (zones.none { it.equals("chimbacalle", ignoreCase = true) }) {
                        editor.putString(KEY_DANGER_ZONES, (zones + "chimbacalle").joinToString(", "))
                    }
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

        val modeId = prefs.getString(KEY_OPERATION_MODE, OperationMode.DEFAULT.id)
        applyOperationMode(OperationMode.fromId(modeId), saveToPrefs = false)
        etMaxDestinationDeviationKm.setText(prefs.getFloat(KEY_MAX_DESTINATION_DEVIATION, 2.0f).toString())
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
        val supabaseUrl = prefs.getString(KEY_SUPABASE_URL, DEFAULT_SUPABASE_URL) ?: DEFAULT_SUPABASE_URL
        val supabaseKey = prefs.getString(KEY_SUPABASE_KEY, DEFAULT_SUPABASE_KEY) ?: DEFAULT_SUPABASE_KEY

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
            putInt(KEY_MAX_SPEED_PICKUP_MINUTES, prefs.getInt(KEY_MAX_SPEED_PICKUP_MINUTES, 5))
            putFloat(KEY_MAX_SPEED_PICKUP_KM, prefs.getFloat(KEY_MAX_SPEED_PICKUP_KM, 1.8f))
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
                if (!scrollLogs.isShown || tvLiveLogs.text.toString() == logsText) return@collect
                tvLiveLogs.text = logsText
                scrollLogs.post {
                    if (scrollLogs.isShown) {
                        scrollLogs.fullScroll(android.view.View.FOCUS_DOWN)
                    }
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
        val prefs = getSharedPreferences("DanubCrashPrefs", Context.MODE_PRIVATE)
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
                val runtime = DriverHistoryRuntimeHolder.current()
                val privateResult = if (runtime != null) {
                    withContext(Dispatchers.IO) { runtime.loadAnalyticsHistory() }
                } else {
                    null
                }
                val offers: List<TripOfferSample>
                val completed: List<CompletedTripSample>
                when (privateResult) {
                    is AnalyticsHistoryResult.Loaded -> {
                        offers = privateResult.offers
                        completed = privateResult.completedTrips
                    }
                    is AnalyticsHistoryResult.Failure -> {
                        AppLogger.w("ANALYTICS", "Error cargando historial privado: ${privateResult.reason}")
                        Toast.makeText(
                            this@MainActivity,
                            "No se pudo cargar el análisis: ${privateResult.reason}",
                            Toast.LENGTH_LONG
                        ).show()
                        return@launch
                    }
                    AnalyticsHistoryResult.SignedOut, null -> {
                        val supabase = getSupabaseClient()
                        val offersRes = withContext(Dispatchers.IO) { supabase.fetchTrips(limit = 1000) }
                        val completedRes = withContext(Dispatchers.IO) { supabase.fetchCompletedTrips(limit = 1000) }
                        val offersData = offersRes.getOrElse { failure ->
                            AppLogger.w("ANALYTICS", "Error cargando ofertas legacy: ${failure.message}")
                            Toast.makeText(this@MainActivity, "No se pudo cargar el análisis de ofertas", Toast.LENGTH_LONG).show()
                            return@launch
                        }
                        val completedData = completedRes.getOrElse { failure ->
                            AppLogger.w("ANALYTICS", "Error cargando viajes completados legacy: ${failure.message}")
                            Toast.makeText(this@MainActivity, "No se pudo cargar el análisis de viajes completados", Toast.LENGTH_LONG).show()
                            return@launch
                        }
                        offers = offersData
                        completed = completedData
                    }
                }

                val usableOffers = offers.filter(OfferHistoryPolicy::isPlausibleOffer)
                if (usableOffers.isNotEmpty()) {
                    val analyticsEngine = ZoneProfitAnalytics(dangerZones = getSafetyGuard(this@MainActivity).dangerZones)
                    val zoneMetrics = analyticsEngine.analyzeOffers(usableOffers)

                    val auditorEngine = TripDecisionAuditor()
                    val costConfig = getCostConfig(this@MainActivity)
                    val todayCompleted = auditorEngine.filterForLocalDay(completed)
                    val auditResult = auditorEngine.auditTrips(todayCompleted, costConfig)

                    renderAnalyticsUi(usableOffers, zoneMetrics, auditResult)
                } else {
                    Toast.makeText(this@MainActivity, "Sin viajes disponibles para analizar", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                AppLogger.e("ANALYTICS", "Error cargando métricas: ${e.message}")
                Toast.makeText(this@MainActivity, "Error cargando el análisis", Toast.LENGTH_LONG).show()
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
        auditResult: DecisionAuditResult
    ) {
        // 1. Header KPIs
        tvAnalyticsOffersCount.text = "${offers.size}"
        tvAnalyticsAvgRate.text = "$%.2f/k".format(Locale.US, OfferHistoryPolicy.medianGrossRatePerKm(offers))
        tvAnalyticsEfficiencyScore.text = if (auditResult.totalCompleted > 0) {
            "${auditResult.efficiencyScorePercent}%"
        } else {
            "--"
        }

        // 2. Auditoría diaria Card
        layoutAuditedTripsContainer.removeAllViews()
        if (auditResult.totalCompleted == 0) {
            tvAuditScoreBadge.background.mutate().setTint(android.graphics.Color.parseColor("#64748B"))
            tvAuditScoreBadge.text = "Efectividad: --"
            tvAuditSummaryText.text = "Todavía no hay viajes completados hoy para auditar."
        } else { // auditResult has data
            val badgeColor = if (auditResult.efficiencyScorePercent >= 70) "#10B981" else "#EF4444"
            tvAuditScoreBadge.background.mutate().setTint(android.graphics.Color.parseColor(badgeColor))
            tvAuditScoreBadge.text = "Efectividad: ${auditResult.efficiencyScorePercent}%"
            tvAuditSummaryText.text = "${auditResult.totalCompleted} viajes hoy · ${auditResult.goodDecisionsCount} aciertos · ${auditResult.badDecisionsCount} carreras trampa. Fuga estimada: -$${String.format(Locale.US, "%.2f", auditResult.estimatedMoneyLostToTraps)}."

            for (trip in auditResult.auditedTrips) {
                val tripView = TextView(this).apply {
                    val icon = if (trip.isGoodDecision) "✅" else "⚠️"
                    text = String.format(
                        Locale.US,
                        "%s $%.2f · %.1f km (%dm) -> %s",
                        icon,
                        trip.pay,
                        trip.distanceKm,
                        trip.durationMin,
                        trip.reason
                    )
                    setTextColor(if (trip.isGoodDecision) android.graphics.Color.parseColor("#E2E8F0") else android.graphics.Color.parseColor("#FCA5A5"))
                    textSize = 12f
                    setPadding(0, 8, 0, 8)
                }
                layoutAuditedTripsContainer.addView(tripView)
            }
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

        renderOfferHistory(offers)
    }

    private fun renderOfferHistory(offers: List<TripOfferSample>) {
        tvHistoryCount.text = "${offers.size} viajes"
        tvHistoryEmpty.visibility = if (offers.isEmpty()) View.VISIBLE else View.GONE
        layoutHistoryContainer.removeAllViews()
        if (offers.isEmpty()) return

        val density = resources.displayMetrics.density
        fun px(dp: Int): Int = (dp * density).toInt()
        val columns = listOf(
            "Hora" to 52,
            "Pago" to 62,
            "Extras" to 175,
            "Km" to 50,
            "Min" to 44,
            "Par." to 42,
            "$/km" to 58,
            "$/h" to 58,
            "Recog." to 86,
            "Viaje" to 86,
            "Origen" to 185,
            "Destino" to 185,
            "Zona" to 125,
            "Cat." to 96
        )
        val totalWidthPx = columns.sumOf { px(it.second) }

        fun tableCell(
            value: String,
            widthPx: Int,
            color: Int = android.graphics.Color.parseColor("#E2E8F0"),
            bold: Boolean = false,
            sizeSp: Float = 11.5f,
            maxLines: Int = 2
        ): TextView = TextView(this).apply {
            text = value
            setTextColor(color)
            textSize = sizeSp
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            this.maxLines = maxLines
            ellipsize = TextUtils.TruncateAt.END
            setPadding(px(7), px(5), px(7), px(5))
            layoutParams = LinearLayout.LayoutParams(widthPx, LinearLayout.LayoutParams.WRAP_CONTENT)
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(android.graphics.Color.parseColor("#1E293B"))
        }
        for ((title, widthDp) in columns) {
            headerRow.addView(
                tableCell(
                    value = title,
                    widthPx = px(widthDp),
                    color = android.graphics.Color.parseColor("#94A3B8"),
                    bold = true,
                    sizeSp = 11f
                )
            )
        }
        layoutHistoryContainer.addView(headerRow, LinearLayout.LayoutParams(totalWidthPx, LinearLayout.LayoutParams.WRAP_CONTENT))

        var rowIndex = 0
        for (group in OfferHistoryPolicy.groupByDayBestFirst(offers)) {
            val dayHeader = TextView(this).apply {
                text = "📅 ${OfferHistoryPolicy.formatDayHeader(group.dayStartMillis)} · ${group.offers.size} viajes"
                setTextColor(android.graphics.Color.parseColor("#38BDF8"))
                textSize = 12.5f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setBackgroundColor(android.graphics.Color.parseColor("#172554"))
                setPadding(px(10), px(8), px(10), px(8))
            }
            layoutHistoryContainer.addView(dayHeader, LinearLayout.LayoutParams(totalWidthPx, LinearLayout.LayoutParams.WRAP_CONTENT))

            for (offer in group.offers) {
                val addresses = OfferAddressParser.parse(offer.rawText)
                val originText = formatTableAddress(addresses.origin)
                val destinationText = formatTableAddress(addresses.destination)
                val zoneText = addresses.destination?.let { dest ->
                    when {
                        !dest.zone.isNullOrBlank() && dest.zone != "Otras Zonas" -> dest.zone
                        !dest.sector.isNullOrBlank() -> dest.sector
                        else -> "—"
                    }
                } ?: "—"
                val categoryColor = when (offer.category?.uppercase(Locale.US)) {
                    "GREAT" -> android.graphics.Color.parseColor("#A7F3D0")
                    "GOOD" -> android.graphics.Color.parseColor("#BAE6FD")
                    "ACCEPTABLE" -> android.graphics.Color.parseColor("#FDE68A")
                    "POOR" -> android.graphics.Color.parseColor("#FCA5A5")
                    else -> android.graphics.Color.parseColor("#94A3B8")
                }
                val extras = OfferExtrasParser.parse(offer.rawText)
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setBackgroundColor(
                        android.graphics.Color.parseColor(if (rowIndex % 2 == 0) "#111C2E" else "#0F172A")
                    )
                }
                val values = listOf(
                    OfferHistoryPolicy.formatTime(offer.timestampMillis),
                    String.format(Locale.US, "$%.2f", offer.fare),
                    OfferExtrasParser.formatCell(extras),
                    String.format(Locale.US, "%.1f", offer.totalDistanceKm),
                    "${offer.totalDurationMin}",
                    OfferExtrasParser.formatStops(extras),
                    String.format(Locale.US, "$%.2f", OfferHistoryPolicy.grossRatePerKm(offer)),
                    String.format(Locale.US, "$%.2f", OfferHistoryPolicy.grossHourlyRate(offer)),
                    formatLegMetric(offer.pickupDistanceKm, offer.pickupDurationMin),
                    formatLegMetric(offer.tripDistanceKm, offer.tripDurationMin),
                    originText,
                    destinationText,
                    zoneText,
                    "${OfferHistoryPolicy.categoryIcon(offer.category)} ${OfferHistoryPolicy.categoryLabel(offer.category)}"
                )
                for (index in columns.indices) {
                    val color = if (index == columns.lastIndex) categoryColor else android.graphics.Color.parseColor("#E2E8F0")
                    val isExtras = columns[index].first == "Extras"
                    row.addView(
                        tableCell(
                            value = values[index],
                            widthPx = px(columns[index].second),
                            color = color,
                            sizeSp = if (isExtras) 10.5f else 11.5f,
                            maxLines = if (isExtras) 4 else 2
                        )
                    )
                }
                layoutHistoryContainer.addView(row, LinearLayout.LayoutParams(totalWidthPx, LinearLayout.LayoutParams.WRAP_CONTENT))
                rowIndex++
            }
        }
    }

    private fun formatLegMetric(distanceKm: Double, durationMin: Int): String {
        if (distanceKm <= 0.0 && durationMin <= 0) return "—"
        return String.format(Locale.US, "%.1fk/%dm", distanceKm, durationMin)
    }

    private fun formatTableAddress(address: ParsedOfferAddress?): String {
        if (address == null) return "—"
        val parts = ArrayList<String>(4)
        address.primaryStreet?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
        address.secondaryStreet?.takeIf { it.isNotBlank() }?.let { parts.add("esq. $it") }
        address.houseNumber?.takeIf { it.isNotBlank() }?.let { parts.add("#$it") }
        address.sector?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
        return if (parts.isEmpty()) address.rawBlock else parts.joinToString(" · ")
    }

    companion object {
        /** Log tag of the Ajustes history card; never includes credentials. */
        const val DRIVER_HISTORY_UI_TAG = "DRIVER_HISTORY_UI"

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
        const val KEY_RENDIMIENTO_PICKUP_GREEN_TIME = "rendimiento_pickup_green_time"
        const val KEY_RENDIMIENTO_MAX_PICKUP_TIME = "rendimiento_max_pickup_time"
        const val KEY_RENDIMIENTO_MAX_TRIP = "rendimiento_max_trip"
        const val KEY_RENDIMIENTO_MIN_SPEED = "rendimiento_min_speed"
        const val DEFAULT_RENDIMIENTO_PRICE_MIN = 0.38f
        const val DEFAULT_RENDIMIENTO_PRICE = 0.50f
        const val DEFAULT_RENDIMIENTO_HOURLY_MIN = 5.50f
        const val DEFAULT_RENDIMIENTO_MIN_HOURLY = 8.0f
        const val DEFAULT_RENDIMIENTO_LIMIT_PICKUP = true
        const val DEFAULT_RENDIMIENTO_PICKUP_GREEN = 2.0f
        const val DEFAULT_RENDIMIENTO_MAX_PICKUP = 3.5f
        const val DEFAULT_RENDIMIENTO_PICKUP_GREEN_TIME = 5.0f
        const val DEFAULT_RENDIMIENTO_MAX_PICKUP_TIME = 10.0f
        const val DEFAULT_RENDIMIENTO_MAX_TRIP = 0f
        const val DEFAULT_RENDIMIENTO_MIN_SPEED = 16.0f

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
        const val CURRENT_CONFIG_VERSION = 5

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
                else -> effectiveHourly
            }

            val maxPickup = when (currentMode) {
                OperationMode.RENDIMIENTO -> {
                    val limitPickup = prefs.getBoolean(KEY_RENDIMIENTO_LIMIT_PICKUP, DEFAULT_RENDIMIENTO_LIMIT_PICKUP)
                    if (limitPickup) prefs.getFloat(KEY_RENDIMIENTO_MAX_PICKUP, DEFAULT_RENDIMIENTO_MAX_PICKUP).toDouble() else 999.0
                }
                else -> maxPickupKm
            }

            val greenRate = maxOf(minRate + 0.15, DEFAULT_GREEN.toDouble())
            val orangeRate = maxOf(minRate, DEFAULT_ORANGE.toDouble())

            val maxTotalMinutes = 0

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
                maxTripDurationMinutes = maxTotalMinutes,
                rendimientoMinSpeedKmH = prefs.getFloat(
                    KEY_RENDIMIENTO_MIN_SPEED,
                    DEFAULT_RENDIMIENTO_MIN_SPEED
                ).toDouble()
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

        fun getRendimientoPickupGreenTime(context: Context): Int {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getFloat(KEY_RENDIMIENTO_PICKUP_GREEN_TIME, DEFAULT_RENDIMIENTO_PICKUP_GREEN_TIME).toInt()
        }

        fun getRendimientoPickupMaxTime(context: Context): Int {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getFloat(KEY_RENDIMIENTO_MAX_PICKUP_TIME, DEFAULT_RENDIMIENTO_MAX_PICKUP_TIME).toInt()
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
