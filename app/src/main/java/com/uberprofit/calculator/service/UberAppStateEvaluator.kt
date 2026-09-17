package com.uberprofit.calculator.service

enum class UberAppState {
    FOREGROUND_IDLE,
    FOREGROUND_OFFER,
    BACKGROUND
}

class UberAppStateEvaluator {

    companion object {
        const val UBER_DRIVER_PACKAGE = "com.ubercab.driver"
    }

    fun isUberPackage(pkg: String?, currentAppPackage: String = "com.uberprofit.calculator"): Boolean {
        if (pkg.isNullOrBlank() || pkg == currentAppPackage) return false
        return pkg == UBER_DRIVER_PACKAGE ||
               pkg.contains("ubercab") ||
               (pkg.contains("driver") && !pkg.contains("uberprofit"))
    }

    fun evaluateState(
        eventPackage: String?,
        activeWindowPackage: String?,
        hasOfferCard: Boolean,
        currentAppPackage: String = "com.uberprofit.calculator"
    ): UberAppState {
        val isUberForeground = isUberPackage(eventPackage, currentAppPackage) ||
                               isUberPackage(activeWindowPackage, currentAppPackage)

        return when {
            hasOfferCard -> UberAppState.FOREGROUND_OFFER
            !isUberForeground -> UberAppState.BACKGROUND
            else -> UberAppState.FOREGROUND_IDLE
        }
    }
}
