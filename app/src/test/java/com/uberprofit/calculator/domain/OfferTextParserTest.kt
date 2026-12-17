package com.uberprofit.calculator.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfferTextParserTest {

    private val parser = OfferTextParser()

    @Test
    fun testParseReportAd9c42f5_radarOffer() {
        val text = """
sp
Av
Basílica del
Voto Nacional
GoogleR0
HISTÓRICo
Av. la Gasca
2 UberX
Mercad
$1.98
anal
La Ma )cal
$0.32/km (estimado)
* 4.85 (1990)
Viaje: 15 min (4.1 km)
Av. 10 de Agc
A8 min (2.0 km)
Versalles, Belisario Quevedo
Centro Historico
ldentidad digital verificadao Tarje...
LA PRADERA
Parque Itchimbía
Me interesa
LA FLOREST
X
uniñahi
        """.trimIndent()
        val offer = parser.parse(text)
        val anchorValidator = OfferCardAnchorValidator()
        assertTrue(anchorValidator.isOfferCardPresent(text))
        println("PARSED OFFER: pay=${offer.pay}, pickupDist=${offer.pickupDistanceKm}, pickupDur=${offer.pickupDurationMinutes}, tripDist=${offer.tripDistanceKm}, tripDur=${offer.tripDurationMinutes}, totalDist=${offer.totalDistanceKm}, totalDur=${offer.totalDurationMinutes}")
        assertEquals(1.98, offer.pay, 0.001)
        assertEquals(2.0, offer.pickupDistanceKm, 0.001)
        assertEquals(8, offer.pickupDurationMinutes)
        assertEquals(4.1, offer.tripDistanceKm, 0.001)
        assertEquals(15, offer.tripDurationMinutes)
        assertEquals(6.1, offer.totalDistanceKm, 0.001)
        assertEquals(23, offer.totalDurationMinutes)
    }

    @Test
    fun testParseValidStandardOffer() {
        val input = "$18.50 - 25 min (8.2 km)"
        val result = parser.parse(input)
        assertEquals(18.50, result.pay, 0.001)
        assertEquals(25, result.totalDurationMinutes)
        assertEquals(8.2, result.totalDistanceKm, 0.001)
    }

    @Test
    fun testParseAlternativeFormattingWithMiles() {
        val input = "25.00$ | 40 mins | 10.0 miles"
        val result = parser.parse(input)
        assertEquals(25.00, result.pay, 0.001)
        assertEquals(40, result.totalDurationMinutes)
        assertEquals(16.09, result.totalDistanceKm, 0.05)
    }

    @Test
    fun testParseCommaDecimalNotation() {
        val input = "14,50 $ - 8,2 km - 15 min"
        val result = parser.parse(input)
        assertEquals(14.50, result.pay, 0.001)
        assertEquals(15, result.totalDurationMinutes)
        assertEquals(8.2, result.totalDistanceKm, 0.001)
    }

    @Test
    fun testParseSplitPickupAndDropoff() {
        val input = "Recogida: 2.5 km (6 min) · Destino: 7.5 km (18 min) · $16.00"
        val result = parser.parse(input)
        assertEquals(16.00, result.pay, 0.001)
        assertEquals(2.5, result.pickupDistanceKm, 0.001)
        assertEquals(6, result.pickupDurationMinutes)
        assertEquals(7.5, result.tripDistanceKm, 0.001)
        assertEquals(18, result.tripDurationMinutes)
        assertEquals(10.0, result.totalDistanceKm, 0.001)
        assertEquals(24, result.totalDurationMinutes)
    }

    @Test(expected = IllegalArgumentException::class)
    fun testParseInvalidTextThrowsException() {
        parser.parse("Uber Driver Online Searching...")
    }

    @Test
    fun testParseRealWorldScreenshotFromUser() {
        val input = """
            3:15 VPN 26
            Parroquia Nono
            28B
            UberX Exclusivo
            ${'$'}6.99
            ${'$'}0.22/km (estimado)
            Evaluación de seguridad o Tarjeta
            ★ 5.00 (6)
            A 6 min (1.8 km)
            La Concordia, Quitumbe
            Viaje: 1 h 4 min (29.5 km)
            La Planada, El Condado
            Viaje largo (45+ min)
            Aceptar
        """.trimIndent()
        val result = parser.parse(input)
        assertEquals(6.99, result.pay, 0.001)
        assertEquals(31.3, result.totalDistanceKm, 0.01)
        assertEquals(70, result.totalDurationMinutes)
    }

    @Test
    fun testParseShouldIgnoreOwnFloatingHudOverlayText() {
        val input = """
            3:15 VPN 26
            OFERTA DETECTADA OCR
            ACEPTAR (BUENO)
            Ganancia: +${'$'}20.94 (81%)
            Neto: ${'$'}0.67/km · Ritmo: ${'$'}17.95/hr
            Tarifa: ${'$'}26.00 · Recorrido: 31.3 km (70 min)
            UberX Exclusivo
            ${'$'}6.99
            ${'$'}0.22/km (estimado)
            Evaluación de seguridad o Tarjeta
            ★ 5.00 (6)
            A 6 min (1.8 km)
            La Concordia, Quitumbe
            Viaje: 1 h 4 min (29.5 km)
            La Planada, El Condado
            Viaje largo (45+ min)
            Aceptar
        """.trimIndent()
        val result = parser.parse(input)
        assertEquals("Debe ignorar el texto de la tarjeta flotante previa y tomar la oferta real de Uber", 6.99, result.pay, 0.001)
    }

    @Test
    fun testParseRealWorldQuitoScreenshotSanMartin() {
        val input = """
            $1.76 \
            $0.35/km (estimado)
            @ Evaluación de seguridad o Tarjeta
            Xx 5.00 (3)
            A 9 min (1.8 km)
            La Concordia, Quitumbe
            Viaje: 13 min (3.4 km)
            S35 835, San Martin, Quitumbe
        """.trimIndent()
        val result = parser.parse(input)
        assertEquals(1.76, result.pay, 0.001)
        assertEquals(1.8, result.pickupDistanceKm, 0.01)
        assertEquals(9, result.pickupDurationMinutes)
        assertEquals(3.4, result.tripDistanceKm, 0.01)
        assertEquals(13, result.tripDurationMinutes)
        assertEquals(5.2, result.totalDistanceKm, 0.01)
        assertEquals(22, result.totalDurationMinutes)
    }

    @Test
    fun testParseRealWorldQuitoScreenshotRatingTripCountNotConfusedWithPay() {
        val input = """
            UberX
            $2.08
            $0.27/km (estimado)
            Identidad digital verificada o Tarjeta
            ★ 4.82 (69)
            A 12 min (3.5 km)
            Av. Morán Valverde, Moran Valverde, Qutumbe
            Viaje: 13 min (4.3 km)
            Oe3B &, La Concordia, La Arcadia
            Me interesa
        """.trimIndent()
        val result = parser.parse(input)
        assertEquals("Pay must be 2.08, not 69 from rating trip count", 2.08, result.pay, 0.001)
        assertEquals(3.5, result.pickupDistanceKm, 0.01)
        assertEquals(12, result.pickupDurationMinutes)
        assertEquals(4.3, result.tripDistanceKm, 0.01)
        assertEquals(13, result.tripDurationMinutes)
        assertEquals(7.8, result.totalDistanceKm, 0.01)
        assertEquals(25, result.totalDurationMinutes)
    }

    @Test
    fun testParseRealWorld1000218618() {
        val input = """
            into; a
            6: 10 O - ae 110 A ll IS Ps : 95 ) o
            NDA
            alud San ()
            illogallo
            $2.49
            $0.29/km (estimado)
            Y Identidad digital verificada o Tarjeta
            *& 4.90 (252)
            A14 min (4.1 km)
            Av. Tnte. Hugo Ortiz, Turubamba
            Bajo, Solanda
            Viaje: 17 min (4.5 km)
            Av. Mariscal Sucre $37-110,
            Ciudadela Ibarra, La Ecuatoriana
            Me interesa
        """.trimIndent()
        val result = parser.parse(input)
        org.junit.Assert.assertEquals("Pay must be 2.49, not 110 or 37 from address", 2.49, result.pay, 0.001)
    }

    @Test
    fun testParseRealWorld1000218619() {
        val input = """
            UberX
            $1.22
            $0.39/km (estimado)
            Identidad digital verificada o Tarjeta
            ★ 4.93 (288)
            A 7 min (1.8 km)
            La Concordia, Quitumbe
            Viaje: 6 min (1.3 km)
            Av. Guayanay Ñan Oe2-113, La Concordia, Quitumbe
            Me interesa
        """.trimIndent()
        val result = parser.parse(input)
        org.junit.Assert.assertEquals("Pay must be 1.22, not 113 from house address Oe2-113", 1.22, result.pay, 0.001)
    }

    @Test
    fun testParseRealWorld1000218619MissingDirectPayUsesEstimatedRate() {
        // When OCR misses the huge bold $1.22, it MUST NOT pick 113 from Oe2-113!
        // It should either compute from rate $0.39/km * 3.1km or reject absurd house numbers.
        val input = """
            UberX
            $0.39/km (estimado)
            Identidad digital verificada o Tarjeta
            ★ 4.93 (288)
            A 7 min (1.8 km)
            La Concordia, Quitumbe
            Viaje: 6 min (1.3 km)
            Av. Guayanay Ñan Oe2-113, La Concordia, Quitumbe
            Me interesa
        """.trimIndent()
        val result = parser.parse(input)
        org.junit.Assert.assertTrue("Pay cannot be 113 from address!", result.pay < 10.0)
    }

    @Test
    fun ignoresMapDistancesWhenOfferSummaryMatchesLabeledLegsAndFareIsMissing() {
        // Feedback acc1cc15, with addresses omitted.
        val input = """
            Oe3C
            140 m
            S37E
            Exclusivo
            UberX
            X
            50 m
            10 min 3.1 km $0,39/km est.
            * 4.91 (225) O Verificado
            A5 min (1.4 km) de distancia
            Viaje: 5 min (1.7 km)
            4 min
            2 km
        """.trimIndent()
        val result = parser.parse(input)
        org.junit.Assert.assertEquals(3.1, result.totalDistanceKm, 0.001)
        org.junit.Assert.assertEquals(10, result.totalDurationMinutes)
        org.junit.Assert.assertEquals(1.4, result.pickupDistanceKm, 0.001)
        org.junit.Assert.assertEquals(5, result.pickupDurationMinutes)
        org.junit.Assert.assertEquals(1.7, result.tripDistanceKm, 0.001)
        org.junit.Assert.assertEquals(5, result.tripDurationMinutes)
        // The displayed unit rate is rounded, so the inferred fare can differ by a cent.
        org.junit.Assert.assertEquals(1.21, result.pay, 0.001)
    }

    @Test
    fun testParseRealWorld1000218621() {
        val input = """
            LOS CHILLOS GUAJALO
            $91.00 tarifa - 10.7 km (31
            6:46 VPN 89
            CHILLOGALLO
            Centro de Salud
            Google
            Exclusivo x
            $2.41
            $0.23/km (estimado)
            Identidad digital verificada o Tarjeta
            *& 4.91 (217)
            A 8 min (1.8 km)
            La Concordia, Quitumbe
            Viaje: 23 min (8.9 km)
            E 10B, Divino Niño, Turubamba
            Aceptar
        """.trimIndent()
        val result = parser.parse(input)
        org.junit.Assert.assertEquals("Pay must be 2.41, not 91 from previous HUD or battery/rating", 2.41, result.pay, 0.001)
        org.junit.Assert.assertEquals(10.7, result.totalDistanceKm, 0.01)
        org.junit.Assert.assertEquals(31, result.totalDurationMinutes)
    }

    @Test
    fun testParseOcrDegradedRatingTripCountNeverBecomesPayEvenWithoutStar() {
        // Simulates ML Kit OCR output where the star symbol is dropped and (69) is orphaned
        val input = """
            UberX
            $2.08
            $0.27/km (estimado)
            Identidad digital verificada o Tarjeta
            4.82 (69)
            A 12 min (3.5 km)
            Av. Morán Valverde, Moran Valverde, Qutumbe
            Viaje: 13 min (4.3 km)
            Oe3B &, La Concordia, La Arcadia
            Me interesa
        """.trimIndent()
        val result = parser.parse(input)
        assertEquals("Pay must be 2.08, not 69 from orphaned trip count", 2.08, result.pay, 0.001)
    }

    @Test
    fun testParseSecondRealWorldScreenshotFromUser() {
        val input = """
            3:25 VPN 35
            OFERTA DETECTADA OCR
            ACEPTAR (EXCELENTE)
            Ganancia: +${'$'}29.21 (83%)
            Neto: ${'$'}0.82/km · Ritmo: ${'$'}31.30/hr
            Tarifa: ${'$'}35.00 · Recorrido: 35.8 km (56 min)
            UberX Exclusivo
            ${'$'}7.49
            ${'$'}0.21/km (estimado)
            Identidad digital verificada o Tarjeta
            ★ 4.76 (50)
            A 6 min (1.2 km)
            Av. Cóndor Ñan, La Concordia, Quitumbe
            Viaje: 50 min (34.6 km)
            De las Gardenias 5, Tumbaco
            Viaje largo (45+ min)
            Aceptar
        """.trimIndent()
        val result = parser.parse(input)
        assertEquals("Debe ignorar la tarjeta flotante previa de $35.00 y tomar $7.49", 7.49, result.pay, 0.001)
        assertEquals(35.8, result.totalDistanceKm, 0.01)
        assertEquals(56, result.totalDurationMinutes)
    }

    @Test
    fun testParseThirdRealWorldScreenshotWithIncentiveBonus() {
        val input = """
            3:38 VPN 49
            Uber Priority
            ${'$'}1.56
            ${'$'}0.54/km (estimado)
            Identidad digital verificada o Tarjeta
            ★ 5.00 (17)
            +${'$'}0.34 por inicio de viaje
            A 3 min (0.7 km)
            La Concordia, Quitumbe
            Viaje: 9 min (2.3 km)
            José Rodríguez &, La Merced, La Ecuatoriana
            Me interesa
        """.trimIndent()
        val result = parser.parse(input)
        assertEquals("Debe seleccionar la tarifa principal $1.56 y no el desglose de inicio de viaje $0.34", 1.56, result.pay, 0.001)
        assertEquals(3.0, result.totalDistanceKm, 0.01)
        assertEquals(12, result.totalDurationMinutes)
    }

    @Test
    fun testParseSelectsPrimaryFareWhenOcrOmitsDollarSignAndIncentiveBonusPresent() {
        val input = """
            Uber Priority
            1.56
            ${'$'}0.54/km (estimado)
            Identidad digital verificada o Tarjeta
            ★ 5.00 (17)
            +${'$'}0.34 por inicio de viaje
            A 3 min (0.7 km)
            La Concordia, Quitumbe
            Viaje: 9 min (2.3 km)
            José Rodríguez &, La Merced, La Ecuatoriana
            Me interesa
        """.trimIndent()
        val result = parser.parse(input)
        assertEquals("Debe seleccionar la tarifa principal 1.56 aunque no tenga '$' y haya un incentivo menor de $0.34", 1.56, result.pay, 0.001)
        assertEquals(3.0, result.totalDistanceKm, 0.01)
        assertEquals(12, result.totalDurationMinutes)
    }

    @Test
    fun testParseShouldIgnoreTopStatusBarBatteryChargingSign() {
        val input = """
            3:25 VPN ${'$'}35
            UberX Exclusivo
            ${'$'}7.49
            ${'$'}0.21/km (estimado)
            Identidad digital verificada o Tarjeta
            ★ 4.76 (50)
            A 6 min (1.2 km)
            Av. Cóndor Ñan, La Concordia, Quitumbe
            Viaje: 50 min (34.6 km)
            De las Gardenias 5, Tumbaco
            Viaje largo (45+ min)
            Aceptar
        """.trimIndent()
        val result = parser.parse(input)
        assertEquals(7.49, result.pay, 0.001)
    }

    @Test
    fun testParseIgnoresRatingsAndOtherNumbersBeforePay() {
        val input = "4.98 ★ Juan · Recogida: 1.2 km (4 min) · Destino: 5.0 km (12 min) · $11.75"
        val result = parser.parse(input)
        assertEquals(11.75, result.pay, 0.001)
        assertEquals(6.2, result.totalDistanceKm, 0.001)
        assertEquals(16, result.totalDurationMinutes)
    }

    @Test
    fun testParseSelectsLargestMonetaryAmountWhenBreakdownPresent() {
        val input = "Tarifa total $15.50 (incluye incentivo de $2.00) - 10 km - 20 min"
        val result = parser.parse(input)
        assertEquals(15.50, result.pay, 0.001)
        assertEquals(10.0, result.totalDistanceKm, 0.001)
        assertEquals(20, result.totalDurationMinutes)
    }

    @Test
    fun testParseNotificationTypicalFormat() {
        val input = "Uber Driver · Nueva solicitud · $8.50 · 4.2 km (11 min)"
        val result = parser.parse(input)
        assertEquals(8.50, result.pay, 0.001)
        assertEquals(4.2, result.totalDistanceKm, 0.001)
        assertEquals(11, result.totalDurationMinutes)
    }

    @Test
    fun testParseLatAmThousandsDotCurrency() {
        val input = "Uber Driver · $ 4.500 · 3.5 km (10 min)"
        val result = parser.parse(input)
        assertEquals(4500.0, result.pay, 0.001)
        assertEquals(3.5, result.totalDistanceKm, 0.001)
        assertEquals(10, result.totalDurationMinutes)
    }

    @Test
    fun testParseLatAmCurrencyWithDecimals() {
        val input = "AR$ 12.500,50 · 15.0 km · 25 min"
        val result = parser.parse(input)
        assertEquals(12500.50, result.pay, 0.001)
        assertEquals(15.0, result.totalDistanceKm, 0.001)
        assertEquals(25, result.totalDurationMinutes)
    }

    @Test
    fun testParseCOPCurrency() {
        val input = "COP 25.000 · 5.2 km · 18 min"
        val result = parser.parse(input)
        assertEquals(25000.0, result.pay, 0.001)
        assertEquals(5.2, result.totalDistanceKm, 0.001)
        assertEquals(18, result.totalDurationMinutes)
    }

    @Test
    fun testParsePeruCurrencyWithDot() {
        val input = "S/. 14.50 - 5.2 km - 12 min"
        val result = parser.parse(input)
        assertEquals(14.50, result.pay, 0.001)
        assertEquals(5.2, result.totalDistanceKm, 0.001)
        assertEquals(12, result.totalDurationMinutes)
    }

    @Test
    fun testParsePeruCurrencyWithoutDot() {
        val input = "S/ 18.20 - 7.0 km - 15 min"
        val result = parser.parse(input)
        assertEquals(18.20, result.pay, 0.001)
        assertEquals(7.0, result.totalDistanceKm, 0.001)
        assertEquals(15, result.totalDurationMinutes)
    }

    @Test
    fun testParsePeruCurrencyDirectNoSpace() {
        val input = "S/.16.00 4.0 km (10 min)"
        val result = parser.parse(input)
        assertEquals(16.00, result.pay, 0.001)
        assertEquals(4.0, result.totalDistanceKm, 0.001)
        assertEquals(10, result.totalDurationMinutes)
    }

    @Test
    fun testParseFloatingWidgetNoCurrencySymbol() {
        val input = "UberX 15.50 5.2 km 14 min Aceptar"
        val result = parser.parse(input)
        assertEquals(15.50, result.pay, 0.001)
        assertEquals(5.2, result.totalDistanceKm, 0.001)
        assertEquals(14, result.totalDurationMinutes)
    }

    @Test
    fun testParseContextualKeywordsTarifa() {
        val input = "Tarifa estimada 22.50 · 8.5 km · 20 min"
        val result = parser.parse(input)
        assertEquals(22.50, result.pay, 0.001)
        assertEquals(8.5, result.totalDistanceKm, 0.001)
        assertEquals(20, result.totalDurationMinutes)
    }

    @Test
    fun testParseContextualKeywordsGana() {
        val input = "Gana 17.80 en este viaje · 6.2 km · 16 min"
        val result = parser.parse(input)
        assertEquals(17.80, result.pay, 0.001)
        assertEquals(6.2, result.totalDistanceKm, 0.001)
        assertEquals(16, result.totalDurationMinutes)
    }

    @Test
    fun testParseMetersPickup() {
        val input = "Recogida a 500 m (2 min) · Destino: 6.0 km (14 min) · $ 12.00"
        val result = parser.parse(input)
        assertEquals(12.00, result.pay, 0.001)
        assertEquals(6.5, result.totalDistanceKm, 0.001)
        assertEquals(16, result.totalDurationMinutes)
    }

    @Test
    fun testParseHoursAndMinutes() {
        val input = "1 h 15 min · 45.0 km · $ 55.00"
        val result = parser.parse(input)
        assertEquals(55.00, result.pay, 0.001)
        assertEquals(45.0, result.totalDistanceKm, 0.001)
        assertEquals(75, result.totalDurationMinutes)
    }

    @Test
    fun testParsePartialOfferInfersMinutes() {
        val input = "$ 20.00 · 10.0 km"
        val result = parser.parse(input)
        assertEquals(20.00, result.pay, 0.001)
        assertEquals(10.0, result.totalDistanceKm, 0.001)
        assertTrue(result.totalDurationMinutes > 0)
    }

    @Test
    fun testParsePartialOfferInfersDistance() {
        val input = "$ 15.00 · 12 min"
        val result = parser.parse(input)
        assertEquals(15.00, result.pay, 0.001)
        assertEquals(12, result.totalDurationMinutes)
        assertTrue(result.totalDistanceKm > 0.0)
    }

    @Test
    fun testParseFloatingWidgetWithAddressAndCountdown() {
        val input = "UberX 14.50 Calle 50 # 12-30 15 s 4.5 km 11 min Aceptar"
        val result = parser.parse(input)
        assertEquals(14.50, result.pay, 0.001)
        assertEquals(4.5, result.totalDistanceKm, 0.001)
        assertEquals(11, result.totalDurationMinutes)
    }

    @Test
    fun testParseScreenTextWithDriverDailyBalance() {
        val input = "Hoy: $ 95.00 · 4 viajes · En línea · UberX $ 14.50 · Recogida: 1.5 km (4 min) · Destino: 6.0 km (18 min) · Aceptar"
        val result = parser.parse(input)
        assertEquals(14.50, result.pay, 0.001)
        assertEquals(7.5, result.totalDistanceKm, 0.001)
        assertEquals(22, result.totalDurationMinutes)
    }

    @Test
    fun testParseScreenTextWithDuplicatedDistancesAndDurations() {
        val input = "UberX $ 12.00 · 5.2 km (14 min) · 5.2 km (14 min) · Aceptar"
        val result = parser.parse(input)
        assertEquals(12.00, result.pay, 0.001)
        assertEquals(5.2, result.totalDistanceKm, 0.001)
        assertEquals(14, result.totalDurationMinutes)
    }

    @Test
    fun testParseScreenTextWithPickupTripAndTotalListed() {
        val input = "UberX $ 16.00 · 1.5 km (5 min) · 6.0 km (18 min) · 7.5 km en total (23 min) · Aceptar"
        val result = parser.parse(input)
        assertEquals(16.00, result.pay, 0.001)
        assertEquals(7.5, result.totalDistanceKm, 0.001)
        assertEquals(23, result.totalDurationMinutes)
    }

    @Test
    fun testParseRealWorldScreenshot1000218624WithEqualDurations() {
        val input = """
            UberX Exclusivo
            ${'$'}1.52
            ${'$'}0.45/km (estimado)
            Identidad digital verificada o Tarjeta
            ★ 4.87 (359) +${'$'}0.30 incluido
            A 7 min (1.9 km)
            La Concordia, Quitumbe
            Viaje: 7 min (1.4 km)
            1 1616, Ciudadela Ibarra, La Ecuatoriana
            Aceptar
        """.trimIndent()
        val result = parser.parse(input)
        assertEquals(1.52, result.pay, 0.001)
        assertEquals(3.3, result.totalDistanceKm, 0.01)
        assertEquals(14, result.totalDurationMinutes)
    }

    @Test
    fun testParseRealWorldScreenshot1000218624WithOcrMissingDecimalInDistance() {
        val input = """
            UberX Exclusivo
            ${'$'}1.52
            ${'$'}0.45/km (estimado)
            Identidad digital verificada o Tarjeta
            ★ 4.87 (359) +${'$'}0.30 incluido
            A 7 min (19 km)
            La Concordia, Quitumbe
            Viaje: 7 min (1.4 km)
            1 1616, Ciudadela Ibarra, La Ecuatoriana
            Aceptar
        """.trimIndent()
        val result = parser.parse(input)
        assertEquals(1.52, result.pay, 0.001)
        assertEquals(3.3, result.totalDistanceKm, 0.01)
        assertEquals(14, result.totalDurationMinutes)
    }

    @Test
    fun testParseRealWorldScreenshot1000218623() {
        val input = """
            Uber Priority Exclusivo
            ${'$'}5.13
            ${'$'}0.33/km (estimado)
            Identidad digital verificada o Tarjeta
            ★ 5.00 (7) +${'$'}0.30 incluido
            +${'$'}0.66 por inicio de viaje
            A 7 min (1.8 km)
            La Concordia, Quitumbe
            Viaje: 31 min (13.7 km)
            Pedro Fermín Cevallos 6-78, Centro Historico
            Aceptar
        """.trimIndent()
        val result = parser.parse(input)
        assertEquals(5.13, result.pay, 0.001)
        assertEquals(15.5, result.totalDistanceKm, 0.01)
        assertEquals(38, result.totalDurationMinutes)
    }

    @Test
    fun testHudOverlayStripWithMiddleDot() {
        val input = """
            ${'$'}1.52 tarifa · 20.4 km (7 min)
            UberX Exclusivo
            ${'$'}1.52
            ${'$'}0.45/km (estimado)
            A 7 min (1.9 km)
            La Concordia, Quitumbe
            Viaje: 7 min (1.4 km)
            1 1616, Ciudadela Ibarra
            Aceptar
        """.trimIndent()
        val result = parser.parse(input)
        assertEquals(1.52, result.pay, 0.001)
        assertEquals(3.3, result.totalDistanceKm, 0.01)
        assertEquals(14, result.totalDurationMinutes)
    }

    @Test
    fun testParseReportFromSupabaseBug() {
        val input = """
            RIANA
            Gi
            Google
            El 2 Black Exclusivo
            Ce
            ${'$'}2.40
            * 4.93 (110)
            ldentidad digital verificadao Tarjeta
            A6 min (2.3 km)
            Moran Valverde, Qutumbe
            Viaje: 10 min (3.7 km)
            C. E5
            Argelia
            S28 125, La Lucha de los Pobres, La
            CENTRAL
            X
            Aceptar
            ch
            ang
            Su
            Av Simon Bolivar
        """.trimIndent()
        val result = parser.parse(input)
        assertEquals(2.40, result.pay, 0.001)
        assertEquals(6.0, result.totalDistanceKm, 0.01)
        assertEquals(16, result.totalDurationMinutes)
    }

    @Test
    fun testParseReportComfortExclusivoE2HStreetCodeBug() {
        val input = """
            eri
            Ex
            2 Comfort Exclusivo
            ${'$'}2.52
            ${'$'}0.47/km (estimado)
            ★ 4.90 (583)
            A3 min (0.4 km)
            O ldentidad digital verificada o Tarjeta
            PUCARÁ
            Pje. B, La Concordia, Quitumbe
            Viaje: 12 min (5.0 km)
            X
            Aceptar
            E2H 665, Santo Thomas, Turubamba
            Caupi
            De Fu
            Sim
            SimorDOlvar
        """.trimIndent()
        val result = parser.parse(input)
        assertEquals(2.52, result.pay, 0.001)
        assertEquals(5.4, result.totalDistanceKm, 0.01)
        assertEquals(15, result.totalDurationMinutes)
        assertEquals(0.4, result.pickupDistanceKm, 0.01)
        assertEquals(5.0, result.tripDistanceKm, 0.01)
        assertEquals(3, result.pickupDurationMinutes)
        assertEquals(12, result.tripDurationMinutes)
    }

    @Test
    fun testParseReport10OcrArtifactLInsteadOf1() {
        val input = """
            Av
            arl
            Ma
            A
            Google
            2 UberX
            ${'$'}l.77
            ${'$'}0.35/km (estimado)
            ★ 4.94 (826)
            ldentidad digital verificada o Tarjeta
            A 4 min (0.8 km)
            El Norte, Iñaquito
            Viaje: 17 min (4.2 km)
            Av. Mariana de Jesús s/n, Belisario Quevedo
            Me interesa
        """.trimIndent()
        val result = parser.parse(input)
        assertEquals("Pay must be 1.77, not 77.0 from lowercase l misread", 1.77, result.pay, 0.001)
        assertEquals(5.0, result.totalDistanceKm, 0.01)
        assertEquals(21, result.totalDurationMinutes)
    }

    @Test
    fun testParseReport8MissingLeadingDigitBeforeDot() {
        val input = """
            CH
            2 UberX
            ${'$'}.89
            LA FLORESTA
            ${'$'}0.42/km (estimado)
            * 4.81 (251)
            ldentidad digital verificadao Tarjeta
            Al min (0.1 km)
            Av. Naciones Unidas, Iñaquito
            Viaje: 18 min (4.5 km)
            X
            José Tamayo E10 25 y, Mariscal Sucre
            Me interesa
        """.trimIndent()
        val result = parser.parse(input)
        assertEquals("Pay must be recovered as 1.89 (or ~1.93 via unit rate), never 89.0", 1.89, result.pay, 0.05)
        assertEquals(4.6, result.totalDistanceKm, 0.01)
        assertEquals(19, result.totalDurationMinutes)
    }

    @Test
    fun testParseReport858a4aeeAlminOcrGlitch() {
        val input = """
            Google
            o Aquazul
            Cas
            UberX
            ${'$'}1.22
            ${'$'}0.38/km (estimado)
            * 4.61 (103)
            Funeraria
            ldentidad digital verificada o Tarjeta
            Almin (0.1 km)
            Curaca, La Concordia, Quitumbe
            Viaje:9 min (3.1 km)
            X
            Ủ Dionisio Mejía Oe4-132, Santa Rita,
            Solanda
            Me interesa
            LA VICTORIA
            CENTRAL
            C. E5B
        """.trimIndent()
        val result = parser.parse(input)
        assertEquals(1.22, result.pay, 0.001)
        assertEquals(3.2, result.totalDistanceKm, 0.01)
        assertEquals(10, result.totalDurationMinutes)
        assertEquals(1, result.pickupDurationMinutes)
        assertEquals(0.1, result.pickupDistanceKm, 0.01)
        assertEquals(9, result.tripDurationMinutes)
        assertEquals(3.1, result.tripDistanceKm, 0.01)
    }

    @Test
    fun testParseOfferWithStatusBarBatteryAndDisconnectedCurrency() {
        // Simulates report 4df0fccf where battery 89% was on status bar and fare is $2.11
        val input = """
            3:45 VPN LTE 89%
            UberX
            $ 2.11
            * 4.88 (45)
            9 min (2.6 km)
            Viaje: 14 min (5.2 km)
            Avenida Pichincha
        """.trimIndent()
        val result = parser.parse(input)
        assertEquals(2.11, result.pay, 0.001)
        assertEquals(7.8, result.totalDistanceKm, 0.01)
        assertEquals(23, result.totalDurationMinutes)
    }

    @Test
    fun testParseStackedOfferWithBatteryNumber() {
        // Exact ocr_raw_text from Supabase report ca7c90a9-543d-47d5-8db1-3128fb510683
        val input = """
            2:44 .
            Google
            EL CONDADO
            COTOCOLLAO
            4.87
            ${'$'}5.07
            & UberX (2) Exclusivo
            * 4.92
            MITE
            DEPDUEBLO
            ROLINA
            LA FLORESTA
            A5 min (1.6 km)
            Saquisili, La Ferroviaria
            Viaje: 50 min (19.5 km)
            l destino, 1 Inicio de viaje (2 min)
            SU Conjunto de viajes
            CUMBAYÁ
            Lumbisi
            Aceptar 2 viajes
            Av. Juan Molineros El159, San Isidro
            del Inca
            X
            Pasochoa
        """.trimIndent()
        val result = parser.parse(input)
        assertEquals(5.07, result.pay, 0.001)
        assertEquals(21.1, result.totalDistanceKm, 0.01)
        assertEquals(57, result.totalDurationMinutes)
    }

    @Test
    fun testParseReportA9d5795aWithPickup11MinMisreadAs1l() {
        // Exact ocr_raw_text from Supabase report a9d5795a-08c9-467a-96a9-56c36c4dee97
        val input = """
            Quito
            GU
            Google
            LA TOLA
            UberX Exclusivo
            ${'$'}1.85
            Anón Bolívar
            ${'$'}0.24/km (estimado)
            * 4.80 (672)
            Av. Velasco lbar
            A 1l min (4.4 km)
            Identidad digital verificada o Tarjeta
            Planada, Puengasi
            Viaje: 9 min (3.4 km)
            Upano 408, Chimbacalle
            LULUNCOTO
            Aceptar
            X
        """.trimIndent()
        val result = parser.parse(input)
        assertEquals(1.85, result.pay, 0.001)
        assertEquals(7.8, result.totalDistanceKm, 0.01)
        assertEquals(20, result.totalDurationMinutes)
        assertEquals(11, result.pickupDurationMinutes)
        assertEquals(4.4, result.pickupDistanceKm, 0.01)
        assertEquals(9, result.tripDurationMinutes)
        assertEquals(3.4, result.tripDistanceKm, 0.01)
    }

    @Test
    fun testParseReportCda82528_centsBeforeHospitalLetterHNotParsedAsHours() {
        // Exact ocr_raw_text from Supabase report cda82528-cbaa-4584-87fa-8b253d59c6ed
        val input = """
            :HAPAMBA
            jercial
            osque
            (+
            Parque
            Bicentenario
            EL INCA
            Quicentro
            GoogleA CA
            2 Uber Priority
            ${'$'}3.17
            H Hospita eSolca
            * 4.88 (153)
            Parque
            Metropolitano
            Guangüiltagua
            ${'$'}0.31/km (estimado)
            Exclusivo
            Universidad de
            Las Américas...
            ldentidad digital verificada o Tarjeta
            +${'$'}0.46 por inicio de viaje
            A4 min (0.9 km)
            Finlandia, Iñaquito
            Viaje: 20 min (9.2 km)
            Pichincha 2221, Llano Chico
            Aceptar
            X
            s
            brie
            Con
            Cris
            Unverseo
        """.trimIndent()

        val result = parser.parse(input)
        assertEquals(3.17, result.pay, 0.001)
        assertEquals(4, result.pickupDurationMinutes)
        assertEquals(0.9, result.pickupDistanceKm, 0.01)
        assertEquals(20, result.tripDurationMinutes)
        assertEquals(9.2, result.tripDistanceKm, 0.01)
        assertEquals(24, result.totalDurationMinutes)
        assertEquals(10.1, result.totalDistanceKm, 0.01)
    }

    @Test
    fun testParseReportF8381f82_totalDurationNotParsedAsPay() {
        // Exact ocr_raw_text from Supabase report f8381f82-c821-409c-b426-31c947d410d3
        // Notice ") Total: 24 min (4.3 km)" where 24 was misidentified as $24.0 pay instead of $1.94
        val input = """
            a Alegre
            MARIANA
            DE JESUS
            Av. América
            e ArtGoogle
            Doráneo de Quito
            0 de Agosto
            A)Mall EI Jardín
            LA PRADERA
            Av. Cristóbal Colón
            ${'$'}1.94
            Quito
            Mercado Artesanal
            La Mariscal
            Y? Entrega Exclusivo
            dana
            LA FLORESTA
            Coliseo General
            Shawarma Persa
            ) Total: 24 min (4.3 km)
            Aceptar
            X
            Avenida González Suárez & N30,
            GUÁPUL
        """.trimIndent()

        val result = parser.parse(input)
        assertEquals(1.94, result.pay, 0.001)
        assertEquals(24, result.totalDurationMinutes)
        assertEquals(4.3, result.totalDistanceKm, 0.01)
    }

    @Test
    fun testParseReportId70_mapTrafficRangeBubblesStrippedFromDuration() {
        // Exact raw OCR text from Supabase trip #70
        // Notice background map traffic bubbles: "a 1-18 min", "G1-6 min", "1-10 m^ 1-9 min"
        // These must be stripped so the trip parses in 27 min (8 + 19) instead of 60 min.
        val input = """
            Lloa
            Db
            np
            ro!
            Hospital del Sur
            Enrique Garcés
            a 1-18 min
            G1-6 min
            2 UberX
            ${'$'}3.04
            ${'$'}0.30/km (estimado)
            SOLANDA
            4.79 (935)
            A8 min (2.0 km)
            ldentidad digital verificada o Tarjeta
            1-10 m^ 1-9 min
            Viaje: 19 min (8.1 km)
            Lentro Cor
            El Recreo
            Av. Pedro Vicente Maldonado, Valle
            del Sur, Quitumbe
            Av Rodrigo de Chávez &, La
            Magdalena
            X
            Me interesa
            K Haz3 viajes para obtener más de
            Simón Bolia
            cON
            hag
        """.trimIndent()

        val result = parser.parse(input)
        assertEquals(3.04, result.pay, 0.001)
        assertEquals(8, result.pickupDurationMinutes)
        assertEquals(2.0, result.pickupDistanceKm, 0.01)
        assertEquals(19, result.tripDurationMinutes)
        assertEquals(8.1, result.tripDistanceKm, 0.01)
        assertEquals(27, result.totalDurationMinutes)
        assertEquals(10.1, result.totalDistanceKm, 0.01)
    }

    @Test
    fun testParseReport425b6888_inspectParsedValues() {
        val input = """
            Lloa
            CHILLOGALLO
            Google
            2 UberX
            ${'$'}3.04
            ${'$'}0.30/km (estimado)
            * 4.79 (935)
            ldentidad digital verificada o Tarjeta
            A8 min (2.0 km)
            Viaje: 19 min (8.1 km)
            cONOCOTO
            Av. Pedro Vicente Maldonado, Valle
            del Sur, Quitumbe
            Ü Av Rodrigo de Chávez &, La
            Magdalena
            X
            Me interesa
            K Haz3 viajes para obtener más de
            URB. EL
            PORVENIR
            LA AI
        """.trimIndent()
        val result = parser.parse(input)
        println("PARSED 425B6888: pay=${result.pay}, dist=${result.totalDistanceKm}, dur=${result.totalDurationMinutes}, pickupDur=${result.pickupDurationMinutes}, tripDur=${result.tripDurationMinutes}, pickupDist=${result.pickupDistanceKm}, tripDist=${result.tripDistanceKm}")
    }

    @Test
    fun testParseReportF902c6c2_ocrLetterBeforeHoursRecognized() {
        val input = """
            Lloa
            Google
            Quito
            28A
            ${'$'}9.82
            & UberX (2) Exclusivo
            4.84 * 4.91
            A2 min (0.3 km)
            E35)
            Av. América, San Juan
            Sangolquí
            Lumbisi
            S Conjunto de viajes
            Viaje:l h 19 min (42.4 km)
            La Joya, Cutuglahua
            l destino, 1 Inicio de viaje (4 min)
            Aceptar 2 viajes
            F35
            (28c
            LA TOLA
            UNCOTUC
            X
            E35
            Pintag
            jalit
            da
        """.trimIndent()

        val result = parser.parse(input)
        assertEquals(9.82, result.pay, 0.001)
        // Pickup 2 min + trip 1h 19min (79 min) + extra stop (4 min) = 83 min trip, 85 min total
        assertEquals(83, result.tripDurationMinutes)
        assertEquals(85, result.totalDurationMinutes)
        assertEquals(42.7, result.totalDistanceKm, 0.1)
    }

    @Test
    fun testParseReportTrip115_ocrLetterLInTwoDigitFareNormalized() {
        // Raw text from Supabase trip #115 where $1l.88 was previously misparsed as $1.00
        val input = """
            guil
            ite
            e20
            that
            Lloa
            google
            san
            quito
            2 UberX Exclusivo
            ${'$'}1l.88
            ${'$'}0.28/km (estimado)
            * 4.83 (258)
            A5 min (1.5 km)
            Viaje: 52 min (42.8 km)
            Me interesa
        """.trimIndent()

        val result = parser.parse(input)
        assertEquals("Tarifa $1l.88 debe normalizarse a $11.88", 11.88, result.pay, 0.001)
        assertEquals(5, result.pickupDurationMinutes)
        assertEquals(1.5, result.pickupDistanceKm, 0.01)
        assertEquals(52, result.tripDurationMinutes)
        assertEquals(42.8, result.tripDistanceKm, 0.01)
    }

    @Test
    fun testParseNewUberInterface_report43a405a0_totalAtTopNotDuplicated() {
        val input = """
            Av Un
            Asun
            M
            Cerlo de Arte
            Co
            emporáneo de Quit
            2 UberX
            BARRIO EL
            DORADO
            ${'$'}1.22
            HIRIYACU
            Parque Itchimbía
            Mercado Artesanal
            La Mariscal
            * 4.81 (874)
            Exclusivo
            13 min 4.8 km ${'$'}0.25/km est.
            olón
            Viaje: 9 min (3.6 km)
            C. E16 2-28, Itchimbía
            LA FLORESTA
            O Colised
            ñaln
            ldentidad digital verificada o Tarje..
            Aceptar
            A3 min (1.2 km) de distancia
            Venezuela, San Juan
            BALCON
            VICENTINA
            X
            ALI
            N
        """.trimIndent()

        val result = parser.parse(input)
        assertEquals(1.22, result.pay, 0.001)
        assertEquals(4.8, result.totalDistanceKm, 0.05)
        assertEquals(13, result.totalDurationMinutes)
        assertEquals(1.2, result.pickupDistanceKm, 0.05)
        assertEquals(3, result.pickupDurationMinutes)
        assertEquals(3.6, result.tripDistanceKm, 0.05)
        assertEquals(9, result.tripDurationMinutes)
    }

    @Test
    fun testParseNewUberInterface_report83c9de33_totalAtTopNotDuplicated() {
        val input = """
            AJA
            Quicentro
            LA CAROLN
            ${'$'}2.02
            KADERA
            GUÁPULO
            LA FLORESTA
            2 UberX Exclusivo
            * 5.00 (42)
            22 min 9.2 km • ${'$'}0.22/km est.
            Parque
            Metropolitano
            Guangüiltagua
            ldentidad digital verificada o Tarje...
            A6 min (2.0 km) de distancia
            9 de Octubre, Mariscal Sucre
            o Viaje: 16 min (7.2 km)
            Aceptar
            V, Simón Bolivar
            X
            Lu
        """.trimIndent()

        val result = parser.parse(input)
        assertEquals(2.02, result.pay, 0.001)
        assertEquals(9.2, result.totalDistanceKm, 0.05)
        assertEquals(22, result.totalDurationMinutes)
        assertEquals(2.0, result.pickupDistanceKm, 0.05)
        assertEquals(6, result.pickupDurationMinutes)
        assertEquals(7.2, result.tripDistanceKm, 0.05)
        assertEquals(16, result.tripDurationMinutes)
    }

    @Test
    fun testParseNewUberInterface_reportB47e382c_totalAtTopNotDuplicated() {
        val input = """
            blógico Rumipamba
            lasílica del)
            cre
            de
            Av. la Gasca
            Selva Alegre
            1ercado Artesanal
            La Mariscal
            M
            ${'$'}2.17
            Av. Améric
            2 UberX Exclusivo
            Av. 10 de Agost
            * 4.83 (531)
            LA PRADERA
            de Diciembre
            21 min • 7.0 km• ${'$'}0.31/kmn est.
            LA CAROLINA
            La Habana, San Juan
            Viaje: 19 min (6.2 km)
            LA FLORESTA
            ldentidad digital verificada o Tarje..
            A2 min (0.8 km) de distancia
            Aceptar
            GUÁPULO
            X
            Av. 6 de Diciembre S/Ny, Iñaquito
        """.trimIndent()

        val result = parser.parse(input)
        assertEquals(2.17, result.pay, 0.001)
        assertEquals(7.0, result.totalDistanceKm, 0.05)
        assertEquals(21, result.totalDurationMinutes)
        assertEquals(0.8, result.pickupDistanceKm, 0.05)
        assertEquals(2, result.pickupDurationMinutes)
        assertEquals(6.2, result.tripDistanceKm, 0.05)
        assertEquals(19, result.tripDurationMinutes)
    }

    @Test
    fun testParseNewUberInterface_report9fced3ec_largeTripSanityPreserved() {
        val input = """
            Hospital del Sur H
            Enrique Garcés
            Goody
            Comfort
            ${'$'}4.43
            BasilicaD
            Voto Naç
            * 4.83 (114)
            Exclusivo
            San Juan
            44 min 13.7 km ${'$'}0.32/km est.
            Quito
            AECILLo
            ldentidad digital verificada o Tarje...
            Viaje: 36 min (11.1 km)
            A8 min (2.6 km) de distancia
            Centro Comercial
            El Recreo
            Aceptar
            Umina 424, Mena 2, La Mena
            X
            Av. Gral r
        """.trimIndent()

        val result = parser.parse(input)
        assertEquals(4.43, result.pay, 0.001)
        assertEquals(13.7, result.totalDistanceKm, 0.05)
        assertEquals(44, result.totalDurationMinutes)
        assertEquals(2.6, result.pickupDistanceKm, 0.05)
        assertEquals(8, result.pickupDurationMinutes)
        assertEquals(11.1, result.tripDistanceKm, 0.05)
        assertEquals(36, result.tripDurationMinutes)
    }

    @Test
    fun testParseNewUberInterface_reportCe2f1e0c_summaryMissingDecimalCorrected() {
        val input = """
            Pedro de Texeira 595
            Basilica del ,
            Voto Nacional
            na Moreno
            arcia
            Asignado a un viaje
            2 Uber Priority
            Quito
            ${'$'}4.01
            28 min •78 km• ${'$'}0.51/km est.
            ldentidad digital verificada o Tarje..
            * 4.91 (191) 9 +${'$'}0.90 incluido
            +${'$'}0.37 incluido para inicio de
            A7min (2.4 km) de distancia
            Pedro de Texeira, Centro Historico
            Viaje: 21 min (5.4 km)
            La Pinta e6-29 y, Mariscal Sucre
        """.trimIndent()

        val result = parser.parse(input)
        assertEquals(4.01, result.pay, 0.01)
        assertEquals(7.8, result.totalDistanceKm, 0.1)
        assertEquals(2.4, result.pickupDistanceKm, 0.1)
        assertEquals(5.4, result.tripDistanceKm, 0.1)
        assertEquals(28, result.totalDurationMinutes)
    }

    @Test
    fun testParseNewUberInterface_report459e3105_summaryMissingDecimalCorrected() {
        val input = """
            Selva Go
            negre
            Das
            M
            QUITO TENIS
            RUMIPAMBA
            América
            ${'$'}3.95
            Av. 10 de A:
            IÑAQUITO
            Quicentro
            ★ 4.80 (1191)
            de cembre
            2 Comfort Exclusivo
            LA CAROLINA
            36 min •71 km •${'$'}0.56/km est.
            A3 min (0.8 km) de distancia
            ldentidad digital verificadao Tarje...
            Ay Eloy Alfaro
            Viaje: 33 min (6.3 km)
            Calle San Gabriel Nicolás, Belisario
            Quevedo
            Av. Eloy Alfaro 40-497 y, Iñaquito
            Aceptar
            X
        """.trimIndent()

        val result = parser.parse(input)
        assertEquals(3.95, result.pay, 0.01)
        assertEquals(7.1, result.totalDistanceKm, 0.1)
        assertEquals(0.8, result.pickupDistanceKm, 0.1)
        assertEquals(6.3, result.tripDistanceKm, 0.1)
        assertEquals(36, result.totalDurationMinutes)
    }

    @Test
    fun testParseNewUberInterface_report3b789fc0_summaryMissingDecimalCorrected() {
        val input = """
            Centro Comercial
            El Bosque
            Google
            COCHAPAMBA
            2 UberX
            ${'$'}1.97
            Radar de solicitud de viaje
            Quicentroa
            * 4.89 (475)
            EL INCA
            17 min 71 km •${'$'}0.28/km est.
            LA CAROLINA
            A4 min (1.3 km) de distancia
            Viaje: 12 min (5.8 km)
            ldentidad digital verificada o Tarje...
            Av. Mariana de Jesús, Belisario
            Quevedo
            Altar 250, Pinar Bajo, Concepción
            Me interesa
            CONOCOTO
        """.trimIndent()

        val result = parser.parse(input)
        assertEquals(1.97, result.pay, 0.01)
        assertEquals(7.1, result.totalDistanceKm, 0.1)
        assertEquals(1.3, result.pickupDistanceKm, 0.1)
        assertEquals(5.8, result.tripDistanceKm, 0.1)
        assertEquals(17, result.totalDurationMinutes)
    }

    @Test
    fun testParseNewUberInterface_report53e53bfa_summaryMissingDecimalAndLCorrected() {
        val input = """
            CENTENO
            Gőogle
            Centro Com
            Iñaquitg Cc
            ${'$'}1.56
            Uber Priority Exclusivo
            ann Carlton Quito
            6 min l.5 km•${'$'}1.04/km est.
            4.88 (264)
            LA CAROLINA
            +${'$'}0.34 incluido para inicio de
            Iñaquito
            ldentidad digital verificada o Tarje..
            A2 min (0.3 km) de distancia
            Viaje: 4 min (1.2 km)
            A) Quice
            X
            Aceptar
        """.trimIndent()

        val result = parser.parse(input)
        assertEquals(1.56, result.pay, 0.01)
        assertEquals(1.5, result.totalDistanceKm, 0.1)
        assertEquals(0.3, result.pickupDistanceKm, 0.1)
        assertEquals(1.2, result.tripDistanceKm, 0.1)
        assertEquals(6, result.totalDurationMinutes)
    }

    @Test
    fun testParseOcrLetterOAsZeroDoesNotCrash() {
        val input = "UberX $ 2.50 · 1o min (3.5 km) · Aceptar"
        val result = parser.parse(input)
        assertEquals(2.50, result.pay, 0.01)
        assertEquals(3.5, result.totalDistanceKm, 0.1)
        assertEquals(10, result.totalDurationMinutes)
    }

    @Test
    fun testParseReport8f0fbe47_gluedMinAndKm_16min5_1km() {
        val input = """
            2 Uber Priority
            X
            ${'$'}1.62
            16 min5.1 km - ${'$'}0.32/km est.
            E
            Identidad digital verificada o Tarje...
            * 4.80 (943)
            +${'$'}0.34 incluido para inicio de
            Al min (0.1 km) de distancia
            Curaca, La Concordia, Quitumbe
            Viaje: 15 min (5.0 km)
            Mulalillo S22-144, San Bartolo
            Me interesa
            EL BREATERIO
        """.trimIndent()

        val result = parser.parse(input)
        assertEquals(1.62, result.pay, 0.01)
        assertEquals(5.1, result.totalDistanceKm, 0.1)
        assertEquals(0.1, result.pickupDistanceKm, 0.1)
        assertEquals(5.0, result.tripDistanceKm, 0.1)
        assertEquals(16, result.totalDurationMinutes)
    }

    @Test
    fun testParseReport8c2c7050_RatePerKmAndPickupTime() {
        val input = """
            Uber Priority
            X
            ${'$'}47
            ${'$'}1.56
            DIA
            RB
            A
            12 min 2.7 km• ${'$'}0.58/km est.
            Identidad digital verificada o Tarje..
            * 4.88 (930)
            +${'$'}0.34 incluido para inicio de
            A6 min (1.0 km) de distancia
            S37D, La Concordia, Quitumbe
            Viaje: 6 min (1.7 km)
            Alonso Pablos 543-125, Florida, La
            2
            Ecuatoriana
            NI
            Me interesa
            ria
            )sd
        """.trimIndent()

        val result = parser.parse(input)
        assertEquals(1.56, result.pay, 0.01)
        assertEquals(2.7, result.totalDistanceKm, 0.05)
        assertEquals(12, result.totalDurationMinutes)
        assertEquals(1.0, result.pickupDistanceKm, 0.05)
        assertEquals(6, result.pickupDurationMinutes)
        assertEquals(1.7, result.tripDistanceKm, 0.05)
        assertEquals(6, result.tripDurationMinutes)
    }

    @Test
    fun testParseReport22b2978e_AllMin_11minPickup_11minTrip_22minTotal() {
        val input = """
            Centro de
            2 UberX
            X
            AN
            ${'$'}3.22
            22 min 8.1 km ${'$'}0.40/km est.
            ldentidad digital verificada o Tarje...
            ★ 4.89 (47) 9 +${'$'}1.10 incluido
            All min (3.0 km) de distancia
            Av. Rumichaca Nan, Santa Rita,
            N
            Solanda
            TU
            Viaje: 11 min (5.1 km)
            M 212, San Blass II, Quitumbe
            nta
            TO
            Me interesa
            UT
        """.trimIndent()

        val result = parser.parse(input)
        assertEquals(3.22, result.pay, 0.01)
        assertEquals(8.1, result.totalDistanceKm, 0.05)
        assertEquals(3.0, result.pickupDistanceKm, 0.05)
        assertEquals(5.1, result.tripDistanceKm, 0.05)
        assertEquals(11, result.pickupDurationMinutes)
        assertEquals(11, result.tripDurationMinutes)
        assertEquals(22, result.totalDurationMinutes)
    }

    @Test
    fun testParseReport8fbc62f3_excludeDanubHudOverlayAndIsolatedMeters() {
        val ocr = """
            3.Opción Gama Alta
            Tri
            ${'$'}211.69
            ${'$'}10.84/h
            ${'$'}0.44/km
            0.0k 20m
            m0 Tmaes convAemouoo etoeosUS ceupos y materanees Lumane ue obre bese uou
            instalación, montaje y configuración de cámara Wi-Fi exterior con tendido superficial de hasta 20 m. En las
            2 Uber Priority
            X
            ${'$'}3.93
            32 min 9.0 km• ${'$'}0.44/km est.
            * 4.87 (595) 4 +${'$'}0.90 incluido
            +${'$'}0.34 incluido para inicio de
            A 20 min (5.8 km) de distancia
            Oe2J, San Bartolo
            Viaje: 12 min (3.2 km)
            Hualcopo 1360, Chilibulo
            Me interesa
            Cobre (hasta 20 m)
            Exterior
            Cód. 19517
            Chagueta neara intemperie. 8 hilos
        """.trimIndent()

        val result = parser.parse(ocr)
        assertEquals(3.93, result.pay, 0.01)
        assertEquals(9.0, result.totalDistanceKm, 0.05)
        assertEquals(32, result.totalDurationMinutes)
        assertEquals(5.8, result.pickupDistanceKm, 0.05)
        assertEquals(20, result.pickupDurationMinutes)
        assertEquals(3.2, result.tripDistanceKm, 0.05)
        assertEquals(12, result.tripDurationMinutes)
    }

    private fun ocrF49e6ac4Raw(): String = """
        El GatO Manaba
        RESID rio Cununyacu
        Google
        ${'$'}9.39/h
        0.8k 4m ${'$'}0.98/km
        ni
        Comfort Exclusivo
        X
        ${'$'}4.46
        25 min 14.3 km • ${'$'}0.31/km est.
        al
        4.95 (65) 9 +${'$'}0.60 incluido
        A4 min (1.1 km) de distancia
        ia
        in
        Av. Cristóbal Colón, Belisario
        Quevedo
        Viaje: 21 min (13.2 km)
        C.A 205, La Primavera, Cumbaya
        Aceptar
        ieShannin
    """.trimIndent()

    @Test
    fun testParseReportF49e6ac4_honorUberEstimatedRateOverDanubOverlay() {
        val result = parser.parse(ocrF49e6ac4Raw())
        assertEquals(4.46, result.pay, 0.01)
        assertEquals(14.3, result.totalDistanceKm, 0.05)
        assertEquals(25, result.totalDurationMinutes)
        assertEquals(1.1, result.pickupDistanceKm, 0.05)
        assertEquals(4, result.pickupDurationMinutes)
        assertEquals(13.2, result.tripDistanceKm, 0.05)
        assertEquals(21, result.tripDurationMinutes)
    }

    @Test
    fun testParseReportDdba088f_obscuredFareWithoutRealPayDoesNotFabricateHourlyRate() {
        val ocr = """
            ${'$'}0.36/km ${'$'}9.13/h
            min 34.7 km -${'$'}0.36/km est.
            * 4.88 (382)
            Verificado
            as
            9 +${'$'}0.50 incluido
            ${'$'}2.20 Turbo+ incluido
            A 13 min (4.9 km) de distancia
            El4B & N45, Quito
            Viaje: 41 min (29.8 km)
            Cosme Renella & Gonzalo Gallo,
            Quito
            A Viaje largo (45+ min)
            Me interesa
        """.trimIndent()

        val result = parser.parse(ocr)
        // Must never fabricate pay from hourly chip $9.13/h
        org.junit.Assert.assertNotEquals(9.13, result.pay, 0.01)
        // Recovers pay via valid Uber rate estimate ($0.36/km * 34.7 km = $12.49, approximating $12.36)
        assertEquals(12.49, result.pay, 0.05)
        assertEquals(34.7, result.totalDistanceKm, 0.05)
        assertEquals(54, result.totalDurationMinutes)
        assertEquals(4.9, result.pickupDistanceKm, 0.05)
        assertEquals(13, result.pickupDurationMinutes)
        assertEquals(29.8, result.tripDistanceKm, 0.05)
        assertEquals(41, result.tripDurationMinutes)
    }

    @Test
    fun testPreserveMeterUnits_below50AndAbove1000() {
        val r1 = parser.parse("Recogida a 1200 m (4 min) · Destino: 6.0 km (14 min) · ${'$'} 12.00")
        assertEquals(12.00, r1.pay, 0.01)
        assertEquals(7.2, r1.totalDistanceKm, 0.01)
        assertEquals(1.2, r1.pickupDistanceKm, 0.01)
        assertEquals(6.0, r1.tripDistanceKm, 0.01)
        assertEquals(18, r1.totalDurationMinutes)

        val r2 = parser.parse("UberX ${'$'}4.00 · 1200 m · Aceptar")
        assertEquals(4.00, r2.pay, 0.01)
        assertEquals(1.2, r2.totalDistanceKm, 0.01)

        val r3 = parser.parse("Recogida a 30 m (1 min) · Destino: 6.0 km (14 min) · ${'$'} 12.00")
        assertEquals(12.00, r3.pay, 0.01)
        assertEquals(6.03, r3.totalDistanceKm, 0.005)
        assertEquals(0.03, r3.pickupDistanceKm, 0.005)
        assertEquals(6.0, r3.tripDistanceKm, 0.01)
        assertEquals(15, r3.totalDurationMinutes)

        val r4 = parser.parse("UberX ${'$'}2.50 · A 1 min (40 m) · Viaje: 10 min (3.0 km) · Aceptar")
        assertEquals(2.50, r4.pay, 0.01)
        assertEquals(3.04, r4.totalDistanceKm, 0.005)
        assertEquals(0.04, r4.pickupDistanceKm, 0.005)
        assertEquals(3.0, r4.tripDistanceKm, 0.01)
        assertEquals(11, r4.totalDurationMinutes)
    }

    @Test
    fun testParseReportF49e6ac4_withoutOfficialEstStillPrefersSummaryRateOverHudChip() {
        val result = parser.parse(ocrF49e6ac4Raw().replace(" • ${'$'}0.31/km est.", " • ${'$'}0.31/km"))
        assertEquals(4.46, result.pay, 0.01)
        assertEquals(14.3, result.totalDistanceKm, 0.05)
        assertEquals(25, result.totalDurationMinutes)
        assertEquals(1.1, result.pickupDistanceKm, 0.05)
        assertEquals(4, result.pickupDurationMinutes)
        assertEquals(13.2, result.tripDistanceKm, 0.05)
        assertEquals(21, result.tripDurationMinutes)
    }

    @Test
    fun testIdenticalPickupAndTripLegsAreBothCounted() {
        // Feedback a2ef2f8f (v1.0.223): both legs were 2.2 km / 8 min and the consecutive dedup
        // collapsed them into one 2.2 km / 8 min leg, showing $1.21/km and $17.98/h.
        val text = """
            Google
            2 UberX Exclusivo
            X
            ${'$'}2.66
            ${'$'}0.60/km est.
            4.92 (401) ${'$'}0.98 Turbo+ incluido
            A 8 min (2.2 km) de distancia
            Av. Pedro Vicente Maldonado, La
            Magdalena
            Viaje: 8 min (2.2 km)
            Pedro Cobo 210, Chimbacalle
            Aceptar
        """.trimIndent()

        val result = parser.parse(text)
        assertEquals(2.66, result.pay, 0.01)
        assertEquals(2.2, result.pickupDistanceKm, 0.01)
        assertEquals(2.2, result.tripDistanceKm, 0.01)
        assertEquals(8, result.pickupDurationMinutes)
        assertEquals(8, result.tripDurationMinutes)
        assertEquals(4.4, result.totalDistanceKm, 0.01)
        assertEquals(16, result.totalDurationMinutes)
    }

    @Test
    fun testDynamicFareFeeNeverReplacesTheRealTripFare() {
        val text = """
            UberX Exclusivo
            ${'$'}2.26
            A 3 min (1.48 km) de distancia
            Viaje: 3 min (1.48 km)
            ${'$'}0.70 Tarifa dinámica
            Aceptar
        """.trimIndent()

        val result = parser.parse(text)
        assertEquals(2.26, result.pay, 0.01)
        org.junit.Assert.assertNotEquals(0.70, result.pay, 0.01)
    }

    @Test
    fun testParseCardWithLostFareGlyphRecoversFareFromCurrencyDistanceAndDuration() {
        // Cause 4 (D4): OCR/crop lost the "$" on the fare, there is no "Aceptar" and no vehicle
        // badge. The fare digits, the estimated-rate currency and both metrics must still parse
        // into the real fare instead of being discarded.
        val text = """
            3.85
            ${'$'}0.30/km (estimado)
            A 4 min (1.2 km)
            Viaje: 10 min (4.0 km)
        """.trimIndent()

        val result = parser.parse(text)
        assertEquals("La tarifa sin glifo debe recuperarse del número huérfano", 3.85, result.pay, 0.01)
        assertEquals(5.2, result.totalDistanceKm, 0.01)
        assertEquals(14, result.totalDurationMinutes)
        assertEquals(1.2, result.pickupDistanceKm, 0.01)
        assertEquals(4, result.pickupDurationMinutes)
        assertEquals(4.0, result.tripDistanceKm, 0.01)
        assertEquals(10, result.tripDurationMinutes)
    }
}
