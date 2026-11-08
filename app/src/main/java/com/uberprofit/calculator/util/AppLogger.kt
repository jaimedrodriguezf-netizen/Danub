package com.uberprofit.calculator.util

import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedDeque

object AppLogger {
    private const val MAX_LOG_ENTRIES = 150
    private val timeFormat = ThreadLocal.withInitial {
        SimpleDateFormat("HH:mm:ss", Locale.US)
    }
    private val logEntries = ConcurrentLinkedDeque<String>()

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
        logEntries.addLast(formatted)
        while (logEntries.size > MAX_LOG_ENTRIES) {
            logEntries.pollFirst()
        }
        _logsFlow.value = logEntries.joinToString("\n")
    }

    fun getFullReport(appVersion: String = "1.0.x"): String {
        val sb = StringBuilder()
        sb.append("=== REPORTE DE DIAGNÓSTICO UBER PROFIT ANALYZER ===\n")
        sb.append("Fecha: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}\n")
        sb.append("Versión App: $appVersion\n")
        sb.append("Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})\n")
        sb.append("===================================================\n\n")
        sb.append(if (logEntries.isEmpty()) "No hay logs registrados todavía." else logEntries.joinToString("\n"))
        return sb.toString()
    }

    fun clear() {
        logEntries.clear()
        _logsFlow.value = "[SISTEMA] Logs limpiados.\n"
    }
}
