package com.uberprofit.calculator.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RealWorldOfferSimulationTest {

    private val calculator = TripProfitabilityCalculator()

    // Typical driver config: $1.20/L gas, 12 km/L -> $0.10/km fuel + $0.06/km maintenance/depr = $0.16/km total cost
    private val driverConfig = CostConfiguration(
        fuelPricePerLiter = 1.20,
        kmPerLiter = 12.0,
        maintenanceCostPerKm = 0.04,
        depreciationCostPerKm = 0.02,
        targetHourlyRate = 15.0,
        minAcceptableRatePerKm = 0.40,
        greenRatePerKm = 0.80,
        orangeRatePerKm = 0.55
    )

    @Test
    fun testShortHighMarginTrip() {
        val uberText = "$7.50 · Recogida: 1.0 km (3 min) · Destino: 2.5 km (7 min)"
        val evaluation = calculator.evaluateOfferText(uberText, driverConfig)

        assertEquals(7.50, evaluation.offer.pay, 0.001)
        assertEquals(3.5, evaluation.metrics.totalDistanceKm, 0.001)
        assertEquals(10, evaluation.metrics.totalDurationMinutes)
        
        // Net profit = 7.50 - (3.5 * 0.16) = $6.94
        assertEquals(6.94, evaluation.metrics.netProfit, 0.01)
        assertEquals(92.53, evaluation.metrics.profitMarginPercentage, 0.1)
        assertEquals(1.98, evaluation.metrics.netRatePerKm, 0.01)
        assertEquals(41.64, evaluation.metrics.effectiveHourlyRate, 0.01)
        
        assertEquals(Category.GREAT, evaluation.category)
        assertTrue(evaluation.isProfitable)
    }

    @Test
    fun testTrapLongDeadheadLossTrip() {
        val uberText = "$9.00 · Recogida: 8.0 km (18 min) · Destino: 12.0 km (25 min)"
        val evaluation = calculator.evaluateOfferText(uberText, driverConfig)

        assertEquals(9.00, evaluation.offer.pay, 0.001)
        assertEquals(20.0, evaluation.metrics.totalDistanceKm, 0.001)
        assertEquals(43, evaluation.metrics.totalDurationMinutes)

        // Cost = 20 * 0.16 = $3.20 -> Net profit = $5.80
        assertEquals(5.80, evaluation.metrics.netProfit, 0.01)
        // Net $/km = 5.80 / 20 = $0.29/km (< min 0.40)
        assertEquals(0.29, evaluation.metrics.netRatePerKm, 0.01)
        // Hourly rate = (5.80 / 43) * 60 = $8.09/hr (< min $15/hr)
        assertEquals(8.09, evaluation.metrics.effectiveHourlyRate, 0.01)

        // Must reject because it's a trap trip below minimum profitability floor
        assertEquals(Category.POOR, evaluation.category)
    }

    @Test
    fun testRealWorldQuitoScreenshotSanMartinDangerZoneAndLowRate() {
        val quitoGrooveConfig = CostConfiguration(
            fuelPricePerLiter = 0.634, // Extra gas $2.40/gal
            kmPerLiter = 13.0,         // Chevrolet Groove city efficiency
            maintenanceCostPerKm = 0.05,
            depreciationCostPerKm = 0.02,
            targetHourlyRate = 10.0,
            minAcceptableRatePerKm = 0.30, // User requirement: minimum 30 cents net per km
            greenRatePerKm = 0.60,
            orangeRatePerKm = 0.45
        )

        val ocrText = """
            $1.76 \
            $0.35/km (estimado)
            @ Evaluación de seguridad o Tarjeta
            Xx 5.00 (3)
            A 9 min (1.8 km)
            La Concordia, Quitumbe
            Viaje: 13 min (3.4 km)
            S35 835, San Martin, Quitumbe
        """.trimIndent()

        val evaluation = calculator.evaluateOfferText(ocrText, quitoGrooveConfig)

        assertEquals(1.76, evaluation.offer.pay, 0.001)
        assertEquals(5.2, evaluation.metrics.totalDistanceKm, 0.01)
        assertEquals(22, evaluation.metrics.totalDurationMinutes)

        // Net rate is ~$0.218/km which is below the $0.30/km floor
        assertTrue("Net rate per km debe ser menor al mínimo de $0.30", evaluation.metrics.netRatePerKm < 0.30)
        assertEquals(Category.POOR, evaluation.category)

        // Safety Guard MUST flag San Martin as danger zone
        assertNotNull(evaluation.safety)
        assertEquals(false, evaluation.safety?.isSafe)
        assertTrue(evaluation.safety?.flags?.contains(SafetyFlag.DANGER_ZONE) == true)
        assertEquals("san martin", evaluation.safety?.matchedDangerZone)
        assertTrue(evaluation.safety?.warningMessage?.contains("SAN MARTIN") == true)
    }

    @Test
    fun testRealWorldQuitoReport21_1lDistanceTypoAndFareIntegrity() {
        val ocrRaw = """
            11:12adel
            Votoiacional
            Dill
            28A
            Google
            Vto
            GUAJALO
            htro Comercia
            El Recreo
            UberX
            ${'$'}5.76
            ${'$'}0.22/km (estimado)
            * 4.76 (1078)
            LA FLORESTA
            Parque de
            Conocoto
            La Libertad
            A 20 min (5.6 km)
            OVPN Il 9
            Chillos
            LA ARMENIA
            ldentidad digital verificada o Tarjeta
            Viaje: 32 min (21,1l km)
            CUMBAYÁ
            Me interesa
            Lumbisi
            !Supermax
            X
            Av. de la Luz 8, Alangasi, Valle de los
            Ruta
            hill
            e
            ch
            AR
            AN
        """.trimIndent()

        val evaluation = calculator.evaluateOfferText(ocrRaw, driverConfig)

        // Fare must be preserved as $5.76, NOT corrupted to $1.23
        assertEquals(5.76, evaluation.offer.pay, 0.001)

        // Distance: 5.6 km + 21.1 km = 26.7 km (21,1l normalized to 21.1)
        assertEquals(26.7, evaluation.metrics.totalDistanceKm, 0.05)

        // Duration: 20 min + 32 min = 52 min
        assertEquals(52, evaluation.metrics.totalDurationMinutes)

        // Effective rate per km is ~0.22/km ($5.76 / 26.7km)
        assertEquals(0.22, evaluation.offer.pay / evaluation.metrics.totalDistanceKm, 0.01)
    }

    @Test
    fun testRealWorldQuitoReport_de851857_1_81_Kennedy() {
        val ocr = """
            UberX Exclusivo
            ${'$'}1.81
            ${'$'}0.24/km (estimado)
            Identidad digital verificada o Tarjeta
            ★ 4.92 (622)
            A 3 min (0.9 km)
            Domingo Juan, Quito Norte, Cotocollao
            Viaje: 17 min (6.4 km)
            Av. Río Amazonas N45-96, Kennedy
            Aceptar
        """.trimIndent()

        val evaluation = calculator.evaluateOfferText(ocr, driverConfig)

        assertEquals(1.81, evaluation.offer.pay, 0.001)
        assertEquals(7.3, evaluation.metrics.totalDistanceKm, 0.05)
        assertEquals(20, evaluation.metrics.totalDurationMinutes)
        assertEquals(Category.POOR, evaluation.category)
    }

    @Test
    fun testRealWorldQuitoReport_d04e3980_1_22_Cochapamba() {
        val ocr = """
            UberX Exclusivo
            ${'$'}1.22
            ${'$'}0.29/km (estimado)
            Identidad digital verificada o Tarjeta
            ★ 4.91 (672)
            A 3 min (0.5 km)
            Hernando de Soto, Quito Norte, Cotocollao
            Viaje: 8 min (3.7 km)
            Manuel Valdiviezo 153, El Pinar Alto, Cochapamba
            Aceptar
        """.trimIndent()

        val evaluation = calculator.evaluateOfferText(ocr, driverConfig)

        assertEquals(1.22, evaluation.offer.pay, 0.001)
        assertEquals(4.2, evaluation.metrics.totalDistanceKm, 0.05)
        assertEquals(11, evaluation.metrics.totalDurationMinutes)
        assertEquals(Category.POOR, evaluation.category)
    }

    @Test
    fun testRealWorldQuitoReport_9846cd72_2_59_ElCondado() {
        val ocr = """
            UberX Exclusivo
            ${'$'}2.59
            ${'$'}0.27/km (estimado)
            Identidad digital verificada o Tarjeta
            ★ 4.93 (455)
            A 3 min (0.7 km)
            Ángel Ludeña, Quito Norte, Cotocollao
            Viaje: 22 min (8.9 km)
            N92, La Campiña, El Condado
            Aceptar
        """.trimIndent()

        val evaluation = calculator.evaluateOfferText(ocr, driverConfig)

        assertEquals(2.59, evaluation.offer.pay, 0.001)
        assertEquals(9.6, evaluation.metrics.totalDistanceKm, 0.05)
        assertEquals(25, evaluation.metrics.totalDurationMinutes)
        assertEquals(Category.POOR, evaluation.category)
    }

    @Test
    fun testRealWorldExclusiveReport_95f6f368_3_59_KennedyAceptar() {
        val ocr = """
            Ruta
            2 UberX Exclusivo
            X
            ${'$'}3.59
            25 min 13.3 kmn${'$'}0.27/km est.
            Identidad digital verificada o Tarje...
            LAI
            4.83 (255) 9 +${'$'}0.60 incluido
            na)
            A6 min (2.8 km) de distancia
            Diego Ladrón de Guevara, Itchimbía
            Ur
            Viaje: 19 min (10.5 km)
            de
            Fray Leonardo Murialdo E9-170,
            Ar
            Kennedy
            Aceptar
            CTO Chil
        """.trimIndent()

        val evaluation = calculator.evaluateOfferText(ocr, driverConfig)

        assertEquals(3.59, evaluation.offer.pay, 0.001)
        assertEquals(13.3, evaluation.metrics.totalDistanceKm, 0.05)
        assertEquals(25, evaluation.metrics.totalDurationMinutes)
        assertEquals(Category.POOR, evaluation.category)
    }

    @Test
    fun testRealWorldExclusiveReport_652c866a_5_57_GuamaniAceptar() {
        val ocr = """
            Uber Priority Exclusivo
            X
            ${'$'}5.57
            32 min •15.9 kmn•${'$'}0.35/km est.
            Identidad digital verificada o Tarje...
            Co
            ★ 4.87 (231) 9 +${'$'}0.70 incluido
            +${'$'}0.63 incluido para inicio de
            A5 min (2.0 km) de distancia
            García Moreno, San Juan
            Viaje: 27 min (13.9 km)
            Camilo Orejuela &, El Manantial,
            Vi
            Guamani
            Aceptar
        """.trimIndent()

        val evaluation = calculator.evaluateOfferText(ocr, driverConfig)

        assertEquals(5.57, evaluation.offer.pay, 0.001)
        assertEquals(15.9, evaluation.metrics.totalDistanceKm, 0.05)
        assertEquals(32, evaluation.metrics.totalDurationMinutes)
        assertEquals(Category.POOR, evaluation.category)
    }
}
