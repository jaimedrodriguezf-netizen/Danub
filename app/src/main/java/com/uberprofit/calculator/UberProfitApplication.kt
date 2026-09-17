package com.uberprofit.calculator

import android.app.Application
import android.util.Log
import com.google.mlkit.common.sdkinternal.MlKitContext
import com.uberprofit.calculator.util.AppLogger

class UberProfitApplication : Application() {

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
                val prefs = getSharedPreferences("UberDanCrashPrefs", android.content.Context.MODE_PRIVATE)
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
    }
}
