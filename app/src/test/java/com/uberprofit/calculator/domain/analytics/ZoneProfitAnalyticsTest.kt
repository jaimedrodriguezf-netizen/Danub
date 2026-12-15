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
    fun `extractZone uses only the destination segment and stops at the action button`() {
        val raw = """
            La Carolina Quicentro
            A 6 min (2.8 km) de distancia
            Av. República, La Carolina
            Viaje: 22 min (6.8 km)
            S51, Solanda
            Me interesa
            Cementerio Jardines, La Carolina
        """.trimIndent()
        assertEquals("Solanda", analytics.extractZone(raw))
    }

    @Test
    fun `danger zones match despite accents or the canonical zone being shorter`() {
        val local = ZoneProfitAnalytics(dangerZones = setOf("comite del pueblo", "carcelen bajo", "la marin"))

        assertEquals("Comité del Pueblo", local.extractZone("Viaje: 20 min (5 km)\nComité del Pueblo\nMe interesa"))
        assertEquals("Carcelén", local.extractZone("Viaje: 20 min (5 km)\nCarcelén\nMe interesa"))
        assertEquals("Centro / La Marín", local.extractZone("Viaje: 20 min (5 km)\nCentro Histórico\nMe interesa"))

        val samples = listOf(
            TripOfferSample(fare = 8.0, totalDistanceKm = 8.0, totalDurationMin = 20, rawText = "Viaje: 20 min (5 km)\nComité del Pueblo\nMe interesa"),
            TripOfferSample(fare = 8.0, totalDistanceKm = 8.0, totalDurationMin = 20, rawText = "Viaje: 20 min (5 km)\nCarcelén\nMe interesa"),
            TripOfferSample(fare = 8.0, totalDistanceKm = 8.0, totalDurationMin = 20, rawText = "Viaje: 20 min (5 km)\nCentro Histórico\nMe interesa")
        )
        val byZone = local.analyzeOffers(samples).associateBy { it.zoneName }
        assertEquals(ZoneProfitTier.DANGER, byZone["Comité del Pueblo"]?.tier)
        assertEquals(ZoneProfitTier.DANGER, byZone["Carcelén"]?.tier)
        assertEquals(ZoneProfitTier.DANGER, byZone["Centro / La Marín"]?.tier)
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
