package com.uberprofit.calculator.data.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PromoOcrExtractorTest {

    private val multiAmountText = """
        UberX Ñandú
        ${'$'}12.50
        +${'$'}0.34 por inicio de viaje
        Recargo dinámico: +${'$'}1.10
        Desafío: ${'$'}31 por 60 viajes
        Bono ${'$'}2.25 + propina extra ${'$'}0.75
        Promoción especial sin monto
        Viaje: 35 min (8.2 km)
        ${'$'}1.52/km (estimado)
    """.trimIndent()

    @Test
    fun `null blank and unrelated text produce no promo mentions`() {
        assertTrue(PromoOcrExtractor.extract(null).isEmpty())
        assertTrue(PromoOcrExtractor.extract("").isEmpty())
        assertTrue(PromoOcrExtractor.extract("   \n  ").isEmpty())
        assertTrue(PromoOcrExtractor.extract("UberX\n${'$'}12.50\nViaje: 35 min (8.2 km)\n${'$'}1.52/km").isEmpty())
        assertTrue(PromoOcrExtractor.extract("Viaje extra (45+ min)").isEmpty())
    }

    @Test
    fun `extracts every promo mention and every amount without summing`() {
        val mentions = PromoOcrExtractor.extract(multiAmountText)

        assertEquals(5, mentions.size)
        assertEquals(
            listOf("+${'$'}0.34 por inicio de viaje", "Recargo dinámico: +${'$'}1.10", "Desafío: ${'$'}31 por 60 viajes", "Bono ${'$'}2.25 + propina extra ${'$'}0.75", "Promoción especial sin monto"),
            mentions.map { it.rawLine }
        )
        assertEquals(
            listOf("inicio de viaje", "recargo", "desafío", "bono", "promoción"),
            mentions.map { it.keyword }
        )
        assertEquals(listOf(1, 1, 1, 2, 0), mentions.map { it.amounts.size })
        assertEquals(listOf(0.34, 1.10, 31.0, 2.25, 0.75), mentions.flatMap { mention -> mention.amounts.map { it.estimatedValue } })
        assertEquals(listOf("+${'$'}0.34", "+${'$'}1.10", "${'$'}31", "${'$'}2.25", "${'$'}0.75"), mentions.flatMap { mention -> mention.amounts.map { it.rawText } })
        assertTrue(mentions.flatMap { it.amounts }.all { it.isEstimate })
    }

    @Test
    fun `parses common currency notations without treating counts as amounts`() {
        val mentions = PromoOcrExtractor.extract(
            "Bono USD 2.50\nPromoción S/. 1,25\nRecargo +${'$'} 0,75\nDesafío ${'$'}31 por 60 viajes"
        )

        assertEquals(4, mentions.size)
        assertEquals(listOf(2.50, 1.25, 0.75, 31.0), mentions.flatMap { mention -> mention.amounts.map { it.estimatedValue } })
        assertEquals(listOf("USD 2.50", "S/. 1,25", "+${'$'} 0,75", "${'$'}31"), mentions.flatMap { mention -> mention.amounts.map { it.rawText } })
    }
}
