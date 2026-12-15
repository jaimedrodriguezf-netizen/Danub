package com.uberprofit.calculator

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.Bundle
import android.util.Log
import com.google.mlkit.common.sdkinternal.MlKitContext
import com.uberprofit.calculator.data.export.DriverHistoryDownload
import com.uberprofit.calculator.data.remote.AndroidDriverHistorySessionStore
import com.uberprofit.calculator.data.remote.DriverHistoryCaptureQueue
import com.uberprofit.calculator.data.remote.DriverHistoryClient
import com.uberprofit.calculator.data.remote.DriverHistoryRuntime
import com.uberprofit.calculator.data.remote.DriverHistoryRuntimeHolder
import com.uberprofit.calculator.data.remote.DriverHistorySessionController
import com.uberprofit.calculator.data.remote.DriverHistorySync
import com.uberprofit.calculator.data.remote.SupabaseConfig
import com.uberprofit.calculator.ui.DriverHistoryServices
import com.uberprofit.calculator.ui.DriverHistorySettings
import com.uberprofit.calculator.ui.MainActivity
import com.uberprofit.calculator.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File

class UberProfitApplication : Application() {

    /**
     * App-process scope for the private driver history runtime. One scope, one
     * runtime: captures and drains survive screen rotation and activity restarts.
     */
    private var driverHistoryScope: CoroutineScope? = null

    /**
     * In-app Ajustes seam (account actions plus the private XLSX download) built on the same
     * runtime, session and private transport as the capture path. `null` when the private
     * history could not be initialised, which only disables that card.
     */
    @Volatile
    private var driverHistoryCardServices: DriverHistoryServices? = null

    /** The Ajustes card seam, or `null` when private history is unavailable in this process. */
    fun driverHistoryServices(): DriverHistoryServices? = driverHistoryCardServices

    override fun onCreate() {
        super.onCreate()

        // Global Uncaught Exception Handler to capture any unexpected crash into AppLogger and persistent storage
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val errorMsg = "CRASH en hilo [${thread.name}]: ${throwable.javaClass.simpleName} - ${throwable.message}\n" +
                    Log.getStackTraceString(throwable)
            Log.e("CRASH_HANDLER", errorMsg)
            AppLogger.e("CRASH", errorMsg)
            try {
                val prefs = getSharedPreferences("DanubCrashPrefs", android.content.Context.MODE_PRIVATE)
                prefs.edit().putString("last_crash", errorMsg).commit()
            } catch (_: Exception) {}
            defaultHandler?.uncaughtException(thread, throwable)
        }

        // Pre-initialize ML Kit context with Application Context
        try {
            MlKitContext.initializeIfNeeded(this)
            AppLogger.i("APP", "UberProfitApplication iniciada y MlKitContext preparado ✅")
        } catch (e: Throwable) {
            Log.e("APP", "Error pre-inicializando MlKitContext: ${e.message}")
            AppLogger.e("APP", "Error pre-inicializando MlKitContext: ${e.message}")
        }

        installDriverHistoryRuntime()
    }

    /**
     * Installs the single private-history runtime for this process.
     *
     * It reuses the existing Supabase configuration the rest of the app already
     * reads, so the driver account and the private history always belong to the
     * same project. Nothing here logs, persists or echoes the anon key or a token.
     * A failure only disables private history capture; the HUD and the pre-existing
     * public analytics keep working untouched.
     */
    private fun installDriverHistoryRuntime() {
        try {
            val prefs = getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
            val supabaseUrl = prefs.getString(MainActivity.KEY_SUPABASE_URL, null)
                .takeUnless { it.isNullOrBlank() } ?: MainActivity.DEFAULT_SUPABASE_URL
            val supabaseKey = prefs.getString(MainActivity.KEY_SUPABASE_KEY, null)
                .takeUnless { it.isNullOrBlank() } ?: MainActivity.DEFAULT_SUPABASE_KEY
            if (supabaseUrl.isBlank() || supabaseKey.isBlank()) {
                AppLogger.w(TAG, "Historial privado deshabilitado: falta la configuración de Supabase")
                return
            }

            val config = SupabaseConfig(supabaseUrl = supabaseUrl, supabaseAnonKey = supabaseKey)
            // Same normalisation the private transport applies to a project URL, so a
            // restored session always matches the endpoint that issued it.
            val endpoint = supabaseUrl.trim().toHttpUrlOrNull()?.toString()?.trimEnd('/')
                ?: supabaseUrl.trim().trimEnd('/')

            val client = DriverHistoryClient(config)
            val sessions = DriverHistorySessionController(
                client = client,
                store = AndroidDriverHistorySessionStore(this, endpoint)
            )
            val queue = DriverHistoryCaptureQueue(File(noBackupFilesDir, CAPTURE_DIRECTORY))
            val sync = DriverHistorySync(sessions, queue, client)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val runtime = DriverHistoryRuntime(
                sessions = sessions,
                queue = queue,
                scope = scope,
                drain = sync::drain,
                ioContext = Dispatchers.IO,
                appVersion = "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                deviceInfo = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})",
                client = client,
                reportFailure = { reason -> AppLogger.w(TAG, reason) }
            )
            if (!DriverHistoryRuntimeHolder.install(runtime)) return
            driverHistoryScope = scope

            val download = DriverHistoryDownload(
                sessions = sessions,
                client = client,
                drain = runtime::drainNow,
                cacheDir = File(cacheDir, EXPORT_DIRECTORY),
                ioContext = Dispatchers.IO,
                reportFailure = { reason -> AppLogger.w(TAG, reason) }
            )
            driverHistoryCardServices = DriverHistoryServices(
                settings = DriverHistorySettings(sessions, onSignedIn = runtime::requestDrain),
                download = download
            )

            // Restore exactly once, off the main thread. The persisted session keeps
            // captures attributable while offline or with an expired token.
            scope.launch(Dispatchers.IO) {
                runtime.initialize().onFailure {
                    AppLogger.w(TAG, "La sesión del conductor no se pudo restaurar todavía")
                }
                // A workbook left by a previous process is stale and may belong to an account
                // that is no longer signed in, so the private cache starts empty.
                download.cleanCache()
            }

            registerDrainOnResume(runtime)
            registerDrainOnNetworkAvailable(runtime)
            AppLogger.i(TAG, "Historial privado del conductor inicializado")
        } catch (error: Throwable) {
            AppLogger.e(TAG, "No se pudo inicializar el historial privado: ${error.javaClass.simpleName}")
        }
    }

    /** Retries whatever is still queued whenever the app comes back to the foreground. */
    private fun registerDrainOnResume(runtime: DriverHistoryRuntime) {
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                runtime.requestDrain()
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    /**
     * Drains again as soon as a network becomes available, so a trip captured while
     * offline is uploaded without waiting for the next app start.
     *
     * `ACCESS_NETWORK_STATE` is a normal permission declared in the manifest; the
     * runtime check keeps this harmless if a build strips it.
     */
    private fun registerDrainOnNetworkAvailable(runtime: DriverHistoryRuntime) {
        if (checkSelfPermission(android.Manifest.permission.ACCESS_NETWORK_STATE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            AppLogger.w(TAG, "Reintento por red no disponible: falta ACCESS_NETWORK_STATE")
            return
        }
        val manager = getSystemService(ConnectivityManager::class.java) ?: return
        manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                runtime.requestDrain()
            }
        })
    }

    override fun onTerminate() {
        driverHistoryScope?.cancel()
        driverHistoryScope = null
        super.onTerminate()
    }

    private companion object {
        const val TAG = "DRIVER_HISTORY"

        /** App-private, auto-backup excluded root of the owner-partitioned queue. */
        const val CAPTURE_DIRECTORY = "driver_history_capture"

        /** Cache root of the workbook that waits for the driver to pick a destination. */
        const val EXPORT_DIRECTORY = "driver_history_export"
    }
}
