package com.uberprofit.calculator.data.remote

import android.content.Context
import android.os.Build
import com.uberprofit.calculator.BuildConfig
import com.uberprofit.calculator.ui.MainActivity
import com.uberprofit.calculator.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Bounded, best-effort diagnostics for the trip lifecycle detector.
 *
 * Only short, deduplicated screen snapshots around trip state changes are uploaded. The goal is
 * to learn the real Uber completion/rating/earnings screens without requiring manual reports.
 */
object TripLifecycleDiagnostics {

    private const val MAX_SCREEN_TEXT = 600
    private const val DEDUP_WINDOW_MS = 15_000L
    private const val MAX_FINGERPRINTS = 300

    private val lock = Any()
    private val lastSentAt = HashMap<String, Long>()

    fun record(
        context: Context,
        scope: CoroutineScope,
        source: String,
        eventType: String,
        screenText: String? = null,
        oldState: String? = null,
        newState: String? = null,
        isUberForeground: Boolean? = null,
        extra: String? = null
    ) {
        val appContext = context.applicationContext
        val compact = screenText
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.take(MAX_SCREEN_TEXT)
            .orEmpty()
        val extraCompact = extra?.trim()?.take(200)
        val now = System.currentTimeMillis()
        val fingerprint = "$eventType|$source|${oldState.orEmpty()}|${newState.orEmpty()}|$compact"

        synchronized(lock) {
            val previous = lastSentAt[fingerprint]
            if (previous != null && now - previous < DEDUP_WINDOW_MS) return
            if (lastSentAt.size >= MAX_FINGERPRINTS) lastSentAt.clear()
            lastSentAt[fingerprint] = now
        }

        AppLogger.i(
            "TRIP_DIAG",
            "$eventType [$source] ${oldState ?: "-"}->${newState ?: "-"} " +
                compact.take(140) + if (!extraCompact.isNullOrBlank()) " {$extraCompact}" else ""
        )

        scope.launch(Dispatchers.IO) {
            try {
                val prefs = appContext.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
                val url = prefs.getString(MainActivity.KEY_SUPABASE_URL, null)
                    .takeUnless { it.isNullOrBlank() } ?: MainActivity.DEFAULT_SUPABASE_URL
                val key = prefs.getString(MainActivity.KEY_SUPABASE_KEY, null)
                    .takeUnless { it.isNullOrBlank() } ?: MainActivity.DEFAULT_SUPABASE_KEY
                val payload = SupabaseTripDiagnosticPayload(
                    appVersion = "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                    deviceInfo = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})",
                    source = source.take(64),
                    eventType = eventType.take(64),
                    oldState = oldState,
                    newState = newState,
                    isUberForeground = isUberForeground,
                    screenText = compact.takeIf { it.isNotEmpty() },
                    extra = extraCompact
                )
                val result = SupabaseClient(SupabaseConfig(url, key)).sendTripDiagnostic(payload)
                if (result.isFailure) {
                    AppLogger.w("TRIP_DIAG", "No se pudo subir diagnóstico: ${result.exceptionOrNull()?.message}")
                }
            } catch (_: Exception) {
                // Best-effort diagnostics must never affect the trip detector.
            }
        }
    }
}
