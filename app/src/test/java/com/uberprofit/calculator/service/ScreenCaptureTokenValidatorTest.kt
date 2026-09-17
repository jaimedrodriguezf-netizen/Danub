package com.uberprofit.calculator.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenCaptureTokenValidatorTest {

    @Test
    fun shouldAcceptResultOkWithData() {
        // Activity.RESULT_OK is -1 in Android
        assertTrue("Debe aceptar resultCode = -1 (RESULT_OK) con Intent no nulo", ScreenCaptureTokenValidator.isValid(-1, true))
    }

    @Test
    fun shouldRejectResultCanceled() {
        // Activity.RESULT_CANCELED is 0
        assertFalse("Debe rechazar permiso cancelado (código 0)", ScreenCaptureTokenValidator.isValid(0, true))
    }

    @Test
    fun shouldRejectMissingData() {
        assertFalse("Debe rechazar si falta el Intent resultData", ScreenCaptureTokenValidator.isValid(-1, false))
    }

    @Test
    fun shouldRejectNullResultCode() {
        assertFalse("Debe rechazar si el código es nulo", ScreenCaptureTokenValidator.isValid(null, true))
    }
}
