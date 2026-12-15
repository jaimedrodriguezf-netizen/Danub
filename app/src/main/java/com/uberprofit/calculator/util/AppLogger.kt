package com.uberprofit.calculator.util

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

object AppLogger {
    private const val MAX_LOG_ENTRIES = 150
    private const val EMIT_DEBOUNCE_MS = 200L
    private val timeFormat = ThreadLocal.withInitial {
        SimpleDateFormat("HH:mm:ss", Locale.US)
    }
    private val lock = Any()
    private val logEntries = ArrayDeque<String>()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val emitScheduled = AtomicBoolean(false)
    private val emitRunnable = Runnable {
        emitScheduled.set(false)
        emitSnapshot()
    }

    private val _logsFlow = MutableStateFlow("[SISTEMA] Registro de actividad iniciado.\n")
    val logsFlow: StateFlow<String> = _logsFlow.asStateFlow()

    fun i(tag: String, message: String) {
        Log.i(tag, message)
        appendEntry("ℹ️ [$tag] $message")
    }

    fun d(tag: String, message: String) {
        Log.d(tag, message)
        appendEntry("🔍 [$tag] $message")
    }

    fun w(tag: String, message: String) {
        Log.w(tag, message)
        appendEntry("⚠️ [$tag] $message")
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        Log.e(tag, message, throwable)
        val err = if (throwable != null) " - ${throwable.message}" else ""
        appendEntry("❌ [$tag] $message$err")
    }

    private fun appendEntry(entry: String) {
        val timestamp = timeFormat.get()?.format(Date()) ?: "00:00:00"
        val formatted = "$timestamp $entry"
        synchronized(lock) {
            logEntries.addLast(formatted)
            while (logEntries.size > MAX_LOG_ENTRIES) {
                logEntries.removeFirst()
            }
        }
        if (emitScheduled.compareAndSet(false, true)) {
            try {
                mainHandler.postDelayed(emitRunnable, EMIT_DEBOUNCE_MS)
            } catch (_: Throwable) {
                emitScheduled.set(false)
            }
        }
    }

    private fun emitSnapshot() {
        val snapshot = synchronized(lock) { logEntries.joinToString("\n") }
        if (snapshot.isNotEmpty()) {
            _logsFlow.value = snapshot
        }
    }

    fun getFullReport(appVersion: String = "1.0.x"): String {
        val sb = StringBuilder()
        sb.append("=== REPORTE DE DIAGNÓSTICO UBER PROFIT ANALYZER ===\n")
        sb.append("Fecha: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}\n")
        sb.append("Versión App: $appVersion\n")
        sb.append("Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})\n")
        sb.append("===================================================\n\n")
        val snapshot = synchronized(lock) {
            if (logEntries.isEmpty()) "No hay logs registrados todavía." else logEntries.joinToString("\n")
        }
        sb.append(snapshot)
        return sb.toString()
    }

    fun clear() {
        synchronized(lock) { logEntries.clear() }
        emitScheduled.set(false)
        try { mainHandler.removeCallbacks(emitRunnable) } catch (_: Throwable) {}
        _logsFlow.value = "[SISTEMA] Logs limpiados.\n"
    }
}
