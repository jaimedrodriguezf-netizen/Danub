package com.uberprofit.calculator.domain.analytics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoneProfitAnalyticsTest {

    private val analytics = ZoneProfitAnalytics(dangerZones = setOf("comite del pueblo", "san roque", "puengasi"))

    @Test
    fun `extractZone correctly identifies Quito neighborhoods from OCR text`() {
        assertEquals("La Carolina", analytics.extractZone("Viaje a Av. República y La Carolina"))
        assertEquals("Iñaquito", analytics.extractZone("Alfonso Pereira, Iñaquito"))
        assertEquals("La Mariscal", analytics.extractZone("Plaza Foch, Mariscal Sucre"))
        assertEquals("Solanda", analytics.extractZone("Av. Ajaví, Solanda"))
        assertEquals("Cumbayá", analytics.extractZone("Valle, Cumbayá"))
        assertEquals("Otras Zonas", analytics.extractZone("Dirección desconocida 123"))
    }

    @Test
    fun `analyzeOffers aggregates zones and assigns proper tiers`() {
        val samples = listOf(
            TripOfferSample(fare = 5.0, totalDistanceKm = 8.0, totalDurationMin = 20, rawText = "Destino La Carolina"),
            TripOfferSample(fare = 6.0, totalDistanceKm = 10.0, totalDurationMin = 22, rawText = "La Carolina Quicentro"),
            TripOfferSample(fare = 2.0, totalDistanceKm = 10.0, totalDurationMin = 35, rawText = "San Roque Centro"), // Danger
            TripOfferSample(fare = 2.5, totalDistanceKm = 10.0, totalDurationMin = 45, rawText = "La Magdalena") // Trap (low rate & slow)
        )

        val result = analytics.analyzeOffers(samples)
        assertTrue(result.isNotEmpty())

        val carolina = result.firstOrNull { it.zoneName == "La Carolina" }
        assertNotNull(carolina)
        assertEquals(2, carolina!!.offersCount)
        assertEquals(ZoneProfitTier.GOLD, carolina.tier)

        val sanRoque = result.firstOrNull { it.zoneName == "San Roque" }
        assertNotNull(sanRoque)
        assertEquals(ZoneProfitTier.DANGER, sanRoque!!.tier)
    }
}
