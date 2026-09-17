package com.uberprofit.calculator.service

/**
 * Validates MediaProjection authorization tokens.
 * Enforces Android OS RESULT_OK contract (-1) and ensures non-null Intent payloads.
 */
object ScreenCaptureTokenValidator {
    const val RESULT_OK = -1

    fun isValid(resultCode: Int?, hasResultData: Boolean): Boolean {
        return resultCode == RESULT_OK && hasResultData
    }
}
