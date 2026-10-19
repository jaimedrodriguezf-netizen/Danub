package com.uberprofit.calculator.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class OperationModeTest {

    @Test
    fun `fromId returns correct mode or fallback to default`() {
        assertEquals(OperationMode.RENDIMIENTO, OperationMode.fromId("RENDIMIENTO"))
        assertEquals(OperationMode.VELOCIDAD, OperationMode.fromId("VELOCIDAD"))
        assertEquals(OperationMode.DESTINO, OperationMode.fromId("DESTINO"))
        assertEquals(OperationMode.RENDIMIENTO, OperationMode.fromId("rendimiento"))
        assertEquals(OperationMode.RENDIMIENTO, OperationMode.fromId(null))
        assertEquals(OperationMode.RENDIMIENTO, OperationMode.fromId("UNKNOWN"))
    }

    @Test
    fun `all modes have valid title and user facing description`() {
        for (mode in OperationMode.entries) {
            assertNotNull(mode.id)
            assert(mode.title.isNotBlank())
            assert(mode.description.isNotBlank())
        }
        assertEquals("Optimiza tus kilómetros", OperationMode.RENDIMIENTO.description)
        assertEquals("Solo carreras que te acerquen a tu destino y cumplan tus límites.", OperationMode.DESTINO.description)
    }

    @Test
    fun `OperationModeConfig default values match expected thresholds`() {
        val config = OperationModeConfig()
        assertEquals(OperationMode.RENDIMIENTO, config.mode)
        assertEquals("Casa", config.selectedDestinationName)
        assertEquals(2.0, config.maxDestinationDeviationKm, 0.001)
        assertEquals(5, config.maxSpeedPickupMinutes)
        assertEquals(1.8, config.maxSpeedPickupDistanceKm, 0.001)
        assertEquals(0.70, config.targetPricePerKm, 0.001)
        assertEquals(1.5, config.maxPickupDistanceKm, 0.001)
        assertEquals(0.0, config.maxTripDistanceKm, 0.001)
        assert(OperationModeConfig.DEFAULT_SAVED_DESTINATIONS.contains("Casa"))
    }
}
