package com.uberprofit.calculator.domain.analytics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfferExtrasParserTest {

    @Test
    fun testParsesTurboTripStartAndGenericIncludedFromRealCard() {
        val raw = """
            2 Uber Priority
            ${'$'}3.49
            ${'$'}0.41/km est.
            * 5.00 (46) Verificado
            +${'$'}0.30 incluido
            ${'$'}0.70 Turbo+ incluido
            +${'$'}0.34 incluido para inicio de
            A 8 min (2.9 km) de distancia
            Viaje: 15 min (5.7 km)
            Me interesa
        """.trimIndent()

        val extras = OfferExtrasParser.parse(raw)
        assertEquals(0.70, extras.turboPlus, 0.001)
        assertEquals(0.0, extras.boostPlus, 0.001)
        assertEquals(0.34, extras.tripStart, 0.001)
        assertEquals(0.30, extras.otherIncluded, 0.001)
        assertEquals(1.34, extras.totalBonus, 0.001)
        assertNull(extras.stops)
        assertEquals("+${'$'}1.34\nTurbo+ ${'$'}0.70 · Inicio ${'$'}0.34 · Extra ${'$'}0.30", OfferExtrasParser.formatCell(extras))
    }

    @Test
    fun testParsesBoostPlusAndLegacyTripStartWording() {
        val raw = """
            Comfort Exclusivo
            ${'$'}6.79
            * 4.86
            Boost+ de ${'$'}1.12
            A 7 min (2.5 km)
            Viaje: 30 min (19.5 km)
            Aceptar
        """.trimIndent()
        val boostExtras = OfferExtrasParser.parse(raw)
        assertEquals(1.12, boostExtras.boostPlus, 0.001)
        assertEquals(1.12, boostExtras.totalBonus, 0.001)

        val legacy = """
            2 Uber Priority
            ${'$'}3.53
            +${'$'}0.50 incluido
            +${'$'}0.41 por inicio de viaje
            A 10 min (2.1 km) de distancia
            Viaje: 23 min (6.4 km)
            Me interesa
        """.trimIndent()
        val legacyExtras = OfferExtrasParser.parse(legacy)
        assertEquals(0.50, legacyExtras.otherIncluded, 0.001)
        assertEquals(0.41, legacyExtras.tripStart, 0.001)
        assertEquals(0.91, legacyExtras.totalBonus, 0.001)
    }

    @Test
    fun testParsesOcrCommaAndLostDigitsInBonusAmounts() {
        val raw = """
            UberX
            ${'$'}4.00
            ${'$'}0,77 Turbo+ incluido
            +${'$'}0,34 incluido para inicio de
            A 4 min (1.0 km) de distancia
            Viaje: 12 min (5.0 km)
            Aceptar
        """.trimIndent()
        val extras = OfferExtrasParser.parse(raw)
        assertEquals(0.77, extras.turboPlus, 0.001)
        assertEquals(0.34, extras.tripStart, 0.001)
        assertEquals(1.11, extras.totalBonus, 0.001)
    }

    @Test
    fun testParsesStopsFromExplicitCountAndLabeledStops() {
        val explicit = """
            UberX
            ${'$'}5.00
            2 paradas
            A 5 min (1.5 km) de distancia
            Viaje: 12 min (6.0 km)
            Aceptar
        """.trimIndent()
        assertEquals(2, OfferExtrasParser.parse(explicit).stops)
        assertEquals("2", OfferExtrasParser.formatStops(OfferExtrasParser.parse(explicit)))

        val multipleDestinations = """
            2 UberX
            ${'$'}8.83
            2 destinos
            A 9 min (3.5 km) de distancia
            Viaje: 51 min (15.7 km)
            Me interesa
        """.trimIndent()
        assertEquals(2, OfferExtrasParser.parse(multipleDestinations).stops)
        assertEquals("2", OfferExtrasParser.formatStops(OfferExtrasParser.parse(multipleDestinations)))

        val labeled = """
            UberX
            ${'$'}6.00
            Parada 1: Av. Amazonas
            Parada 2: La Carolina
            Parada 3: Cumbayá
            A 3 min (0.8 km) de distancia
            Viaje: 20 min (10.0 km)
            Aceptar
        """.trimIndent()
        val labeledExtras = OfferExtrasParser.parse(labeled)
        assertEquals(3, labeledExtras.stops)
        assertFalse(labeledExtras.hasUncountedStops)
        assertEquals("3", OfferExtrasParser.formatStops(labeledExtras))
    }

    @Test
    fun testUncountedMultipleStopsAndNoExtras() {
        val multiple = "UberX\n${'$'}4.50\nMúltiples paradas\nAceptar"
        val multipleExtras = OfferExtrasParser.parse(multiple)
        assertNull(multipleExtras.stops)
        assertTrue(multipleExtras.hasUncountedStops)
        assertEquals("Sí", OfferExtrasParser.formatStops(multipleExtras))

        val none = OfferExtrasParser.parse("UberX\n${'$'}4.50\nA 4 min (1.0 km) de distancia\nViaje: 9 min (3.0 km)\nAceptar")
        assertFalse(none.hasBonus)
        assertEquals("—", OfferExtrasParser.formatCell(none))
        assertNull(none.stops)
        assertFalse(none.hasUncountedStops)
        assertEquals("—", OfferExtrasParser.formatStops(none))
    }
}
