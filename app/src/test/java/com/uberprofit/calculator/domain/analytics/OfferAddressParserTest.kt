package com.uberprofit.calculator.domain.analytics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfferAddressParserTest {

    @Test
    fun `parses origin and destination sectors from a real offer card`() {
        val raw = """
            SOLANDA
            Google
            2 UberX Exclusivo
            X
            ${'$'}1.76
            ${'$'}0.29/km est.
            * 5.00 (4)
            Verificado
            A 2 min (0.5 km) de distancia
            Ruiz, La Magdalena
            Viaje: 19 min (5.5 km)
            Quitumbe Sur, Quitumbe
            Aceptar
        """.trimIndent()

        val parsed = OfferAddressParser.parse(raw)

        assertEquals("La Magdalena", parsed.origin?.sector)
        assertEquals("La Magdalena", parsed.origin?.zone)
        assertEquals("Ruiz", parsed.origin?.primaryStreet)
        assertNull(parsed.origin?.secondaryStreet)

        assertEquals("Quitumbe", parsed.destination?.sector)
        assertEquals("Quitumbe", parsed.destination?.zone)
        assertEquals("Quitumbe Sur", parsed.destination?.primaryStreet)
        assertNull(parsed.destination?.secondaryStreet)
    }

    @Test
    fun `extracts house number primary and secondary streets for origin and destination`() {
        val raw = """
            A 5 min (1.8 km) de distancia
            Av. República E7-20 y Av. Eloy Alfaro, La Carolina
            Viaje: 20 min (8 km)
            Gral. Alberto Enriquez S8-78 y Av. Amazonas, La Magdalena
            Me interesa
        """.trimIndent()

        val parsed = OfferAddressParser.parse(raw)

        assertEquals("Av. República", parsed.origin?.primaryStreet)
        assertEquals("Av. Eloy Alfaro", parsed.origin?.secondaryStreet)
        assertEquals("E7-20", parsed.origin?.houseNumber)
        assertEquals("La Carolina", parsed.origin?.zone)

        assertEquals("Gral. Alberto Enriquez", parsed.destination?.primaryStreet)
        assertEquals("Av. Amazonas", parsed.destination?.secondaryStreet)
        assertEquals("S8-78", parsed.destination?.houseNumber)
        assertEquals("La Magdalena", parsed.destination?.zone)
    }

    @Test
    fun `drops viaje largo and map labels after the action button and keeps missing secondary null`() {
        val raw = """
            A 8 min (1.6 km) de distancia
            Chilibulo, Chilibulo
            Viaje: 50 min (16.3 km)
            De Los Colimes esq, Iñaquito
            Viaje largo (45+ min)
            Aceptar
            La Carolina
        """.trimIndent()

        val parsed = OfferAddressParser.parse(raw)

        assertEquals("Chilibulo", parsed.origin?.sector)
        assertEquals("Chilibulo", parsed.origin?.zone)
        assertEquals("De Los Colimes", parsed.destination?.primaryStreet)
        assertNull(parsed.destination?.secondaryStreet)
        assertEquals("Iñaquito", parsed.destination?.sector)
        assertEquals("Iñaquito", parsed.destination?.zone)
    }

    @Test
    fun `returns null blocks when there are no leg metrics or addresses`() {
        val parsed = OfferAddressParser.parse("Texto sin dirección ni métricas")
        assertNull(parsed.origin)
        assertEquals("Otras Zonas", parsed.destination?.zone ?: "Otras Zonas")
    }
}
