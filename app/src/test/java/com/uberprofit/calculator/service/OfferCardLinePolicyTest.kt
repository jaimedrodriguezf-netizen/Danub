package com.uberprofit.calculator.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfferCardLinePolicyTest {

    @Test
    fun trimsLeadingMapLabelsAndTrailingMapPoisAroundTheCard() {
        val lines = listOf(
            "Hospital Gineco",
            "Radar de solicitud de viaje",
            "2 UberX",
            "X",
            "\$2.57",
            "\$0.27/km est.",
            "A 6 min (2.8 km) de distancia",
            "La Concordia, Quitumbe",
            "Viaje: 22 min (6.8 km)",
            "S51, Caupicho, Turubamba",
            "Me interesa",
            "b",
            "ma",
            "Cementerio Jardines"
        )

        val range = OfferCardLinePolicy.cardLineRange(lines)

        assertEquals(2, range?.first)
        assertEquals(10, range?.last)
    }

    @Test
    fun recognizesPriceAndVehicleHeaders() {
        assertTrue(OfferCardLinePolicy.isHeaderLine("2 Uber Priority"))
        assertTrue(OfferCardLinePolicy.isHeaderLine("UberX Exclusivo"))
        assertTrue(OfferCardLinePolicy.isHeaderLine("\$3.49"))
        assertTrue(OfferCardLinePolicy.isHeaderLine("US\$12,50"))
        assertFalse(OfferCardLinePolicy.isHeaderLine("A 6 min (2.8 km) de distancia"))
        assertFalse(OfferCardLinePolicy.isHeaderLine("Casa Girón Sur Funeraria"))
    }

    @Test
    fun recognizesActionButtonLines() {
        assertTrue(OfferCardLinePolicy.isActionLine("Me interesa"))
        assertTrue(OfferCardLinePolicy.isActionLine("Aceptar"))
        assertTrue(OfferCardLinePolicy.isActionLine("Rechazar"))
        assertFalse(OfferCardLinePolicy.isActionLine("Viaje: 22 min (6.8 km)"))
    }

    @Test
    fun returnsNullForEmptyLines() {
        assertNull(OfferCardLinePolicy.cardLineRange(emptyList()))
    }
}
