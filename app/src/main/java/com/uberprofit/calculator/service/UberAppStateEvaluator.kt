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

    fun isOverlayOrSystemPackage(pkg: String?, currentAppPackage: String = "com.uberprofit.calculator"): Boolean {
        if (pkg.isNullOrBlank()) return false
        return pkg == currentAppPackage ||
               pkg.contains("uberprofit") ||
               pkg.contains("systemui") ||
               pkg.contains("inputmethod") ||
               pkg.contains("accessibility")
    }

    fun evaluateState(
        eventPackage: String?,
        activeWindowPackage: String?,
        hasOfferCard: Boolean,
        currentAppPackage: String = "com.uberprofit.calculator",
        wasUberForeground: Boolean = true
    ): UberAppState {
        if (hasOfferCard) {
            return UberAppState.FOREGROUND_OFFER
        }

        val isUberDirectlyActive = isUberPackage(eventPackage, currentAppPackage) ||
                                   isUberPackage(activeWindowPackage, currentAppPackage)
        if (isUberDirectlyActive) {
            return UberAppState.FOREGROUND_IDLE
        }

        // If the event comes from our own overlay HUD or a transient system UI element
        // (like status bar, keyboard, volume bar), preserve previous foreground state
        val isTransientSystemOrOverlay = isOverlayOrSystemPackage(eventPackage, currentAppPackage) ||
                                        (eventPackage.isNullOrBlank() && (activeWindowPackage == null || isOverlayOrSystemPackage(activeWindowPackage, currentAppPackage)))
        if (isTransientSystemOrOverlay) {
            return if (wasUberForeground) UberAppState.FOREGROUND_IDLE else UberAppState.BACKGROUND
        }

        return UberAppState.BACKGROUND
    }
}
