package com.uberprofit.calculator.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SafetySecurityGuardTest {

    private lateinit var guard: SafetySecurityGuard

    @Before
    fun setUp() {
        guard = SafetySecurityGuard(
            minPassengerRating = 4.80,
            rejectCash = true,
            rejectMultipleStops = true,
            dangerZones = setOf("san roque", "comite del pueblo", "la bota", "la argelia", "pisuli", "roldos", "guamani", "solanda", "la marin", "el tejar")
        )
    }

    @Test
    fun evaluate_returnsSafe_whenNoFlagsTriggered() {
        val safeText = "UberX $6.50 · 15 min (5.2 km) ★ 4.92 · Recogida en Cumbayá hacia La Carolina"
        val result = guard.evaluate(safeText)

        assertTrue(result.isSafe)
        assertTrue(result.flags.isEmpty())
        assertNull(result.warningMessage)
        assertEquals(4.92, result.detectedRating ?: 0.0, 0.01)
        assertFalse(result.isCash)
        assertFalse(result.hasMultipleStops)
    }

    @Test
    fun evaluate_detectsLowRating_belowThreshold() {
        val lowRatingText = "UberX $5.00 · 12 min (4.0 km) ★ 4.65 · Mariscal Sucre"
        val result = guard.evaluate(lowRatingText)

        assertFalse(result.isSafe)
        assertTrue(result.flags.contains(SafetyFlag.LOW_RATING))
        assertEquals(4.65, result.detectedRating ?: 0.0, 0.01)
        assertTrue(result.warningMessage?.contains("4.65★") == true)
    }

    @Test
    fun evaluate_detectsCashPayment() {
        val cashText = "UberX $8.00 · 20 min (7.0 km) ★ 4.88 · Cobro en efectivo al finalizar"
        val result = guard.evaluate(cashText)

        assertFalse(result.isSafe)
        assertTrue(result.flags.contains(SafetyFlag.CASH_PAYMENT))
        assertTrue(result.isCash)
        assertTrue(result.warningMessage?.contains("EFECTIVO") == true)
    }

    @Test
    fun evaluate_detectsMultipleStops() {
        val multiStopText = "UberX $9.00 · 30 min (10.0 km) ★ 4.90 · 2 paradas incluidas"
        val result = guard.evaluate(multiStopText)

        assertFalse(result.isSafe)
        assertTrue(result.flags.contains(SafetyFlag.MULTIPLE_STOPS))
        assertTrue(result.hasMultipleStops)
        assertTrue(result.warningMessage?.contains("PARADAS") == true)
    }

    @Test
    fun evaluate_detectsDangerZoneInQuito() {
        val dangerText = "UberX $7.00 · 18 min (6.0 km) ★ 4.85 · Destino: San Roque, Centro Histórico"
        val result = guard.evaluate(dangerText)

        assertFalse(result.isSafe)
        assertTrue(result.flags.contains(SafetyFlag.DANGER_ZONE))
        assertEquals("san roque", result.matchedDangerZone?.lowercase())
        assertTrue(result.warningMessage?.contains("ZONA") == true)
    }

    @Test
    fun evaluate_supportsDynamicZoneAddition() {
        val customGuard = guard.withAdditionalZones(listOf("chillogallo", "guapulo"))
        val text = "UberX $4.50 · 10 min (3.0 km) ★ 4.95 · Destino: Chillogallo sur"
        val result = customGuard.evaluate(text)

        assertFalse(result.isSafe)
        assertTrue(result.flags.contains(SafetyFlag.DANGER_ZONE))
        assertEquals("chillogallo", result.matchedDangerZone?.lowercase())
    }

    @Test
    fun parseZones_splitsCommaAndNewlinesAndSemicolons() {
        val rawInput = "San Roque, Comité del Pueblo\nLa Bota; Pisulí , Carapungo"
        val parsed = SafetySecurityGuard.parseZones(rawInput)

        assertTrue(parsed.contains("san roque"))
        assertTrue(parsed.contains("comité del pueblo"))
        assertTrue(parsed.contains("la bota"))
        assertTrue(parsed.contains("pisulí"))
        assertTrue(parsed.contains("carapungo"))
        assertEquals(5, parsed.size)
    }

    @Test
    fun parseZones_returnsDefaultsOnNullOrBlank() {
        val defaultZones = SafetySecurityGuard.parseZones(null)
        assertEquals(SafetySecurityGuard.DEFAULT_QUITO_DANGER_ZONES, defaultZones)

        val emptyZones = SafetySecurityGuard.parseZones("   ")
        assertEquals(SafetySecurityGuard.DEFAULT_QUITO_DANGER_ZONES, emptyZones)
    }

    @Test
    fun evaluate_matchesAccentedAndUnaccentedDangerZones() {
        val customGuard = SafetySecurityGuard(
            dangerZones = setOf("comité del pueblo", "la tola")
        )
        // Offer text has NO accents: "Comite del Pueblo"
        val text = "UberX $5.00 · 15 min (5.0 km) ★ 4.90 · Comite del Pueblo"
        val result = customGuard.evaluate(text)

        assertFalse(result.isSafe)
        assertTrue(result.flags.contains(SafetyFlag.DANGER_ZONE))
        assertEquals("comité del pueblo", result.matchedDangerZone)
    }

    @Test
    fun evaluate_combinesMultipleSafetyWarnings() {
        val riskyOffer = "UberX $6.00 · 20 min (6.0 km) ★ 4.60 · Cobro en efectivo · Destino: Solanda"
        val result = guard.evaluate(riskyOffer)

        assertFalse(result.isSafe)
        assertEquals(3, result.flags.size)
        assertTrue(result.flags.contains(SafetyFlag.LOW_RATING))
        assertTrue(result.flags.contains(SafetyFlag.CASH_PAYMENT))
        assertTrue(result.flags.contains(SafetyFlag.DANGER_ZONE))
        assertTrue(result.warningMessage?.contains("4.60★") == true)
        assertTrue(result.warningMessage?.contains("EFECTIVO") == true)
        assertTrue(result.warningMessage?.contains("SOLANDA") == true)
    }

    @Test
    fun evaluate_detectsSanMartinDangerZoneFromUserScreenshot() {
        val defaultGuard = SafetySecurityGuard()
        val text = """
            $1.76 \
            $0.35/km (estimado)
            @ Evaluación de seguridad o Tarjeta
            Xx 5.00 (3)
            A 9 min (1.8 km)
            La Concordia, Quitumbe
            Viaje: 13 min (3.4 km)
            S35 835, San Martin, Quitumbe
        """.trimIndent()
        val result = defaultGuard.evaluate(text)

        assertFalse("Debe marcar la oferta como insegura por zona de riesgo", result.isSafe)
        assertTrue(result.flags.contains(SafetyFlag.DANGER_ZONE))
        assertEquals("san martin", result.matchedDangerZone)
        assertTrue(result.warningMessage?.contains("SAN MARTIN") == true)
    }

    @Test
    fun evaluate_detectsGoodDestinationZone() {
        val defaultGuard = SafetySecurityGuard()
        val text = "UberX $4.50 · 12 min (3.2 km) ★ 4.95 · Recogida en Mariscal Sucre hacia Parque La Carolina"
        val result = defaultGuard.evaluate(text)

        assertTrue(result.isSafe)
        assertTrue(result.isGoodDestination)
        assertEquals("la carolina", result.matchedGoodZone)
    }

    @Test
    fun evaluate_detectsMountainTerrainZone() {
        val defaultGuard = SafetySecurityGuard()
        val text = "UberX $5.20 · 16 min (4.0 km) ★ 4.91 · Destino en San Juan Alto"
        val result = defaultGuard.evaluate(text)

        assertTrue(result.isSafe)
        assertTrue(result.isMountainTerrain)
        assertEquals("san juan", result.matchedMountainZone)
    }

    @Test
    fun parseGoodAndMountainZones_splitsCommaAndNewlines() {
        val parsedGood = SafetySecurityGuard.parseGoodZones("La Carolina, Cumbayá\nIñaquito")
        assertTrue(parsedGood.contains("la carolina"))
        assertTrue(parsedGood.contains("cumbayá"))
        assertTrue(parsedGood.contains("iñaquito"))

        val parsedMountain = SafetySecurityGuard.parseMountainZones("San Juan, El Panecillo; Guápulo")
        assertTrue(parsedMountain.contains("san juan"))
        assertTrue(parsedMountain.contains("el panecillo"))
        assertTrue(parsedMountain.contains("guápulo"))
    }

    @Test
    fun evaluate_detectsLowPassengerTripsCount_belowThreshold() {
        val guard25 = SafetySecurityGuard(minPassengerTrips = 25)
        // User with perfect 5.00★ but only 3 trips (burner account)
        val text = "UberX $4.50 · 10 min (3.0 km) 5.00 (3) · Destino La Carolina"
        val result = guard25.evaluate(text)

        assertFalse("Debe marcarse como inseguro por historial insuficiente de viajes", result.isSafe)
        assertTrue(result.flags.contains(SafetyFlag.LOW_TRIPS_COUNT))
        assertEquals(3, result.detectedTripsCount)
        assertEquals(5.00, result.detectedRating ?: 0.0, 0.01)
        assertTrue(result.warningMessage?.contains("POCOS VIAJES") == true)
    }

    @Test
    fun evaluate_acceptsPassengerTripsCount_aboveThreshold() {
        val guard25 = SafetySecurityGuard(minPassengerTrips = 25)
        val text = "UberX $4.50 · 10 min (3.0 km) ★ 4.95 (120) · Destino La Carolina"
        val result = guard25.evaluate(text)

        assertTrue("Debe ser seguro con 120 viajes y nota 4.95", result.isSafe)
        assertEquals(120, result.detectedTripsCount)
        assertEquals(4.95, result.detectedRating ?: 0.0, 0.01)
        assertFalse(result.flags.contains(SafetyFlag.LOW_TRIPS_COUNT))
    }

    @Test
    fun evaluate_detectsPlusFormatInTripsCount() {
        val guard25 = SafetySecurityGuard(minPassengerTrips = 25)
        val text = "UberX $5.00 · 12 min (4.0 km) 4.92 (50+) · Destino La Carolina"
        val result = guard25.evaluate(text)

        assertTrue(result.isSafe)
        assertEquals(50, result.detectedTripsCount)
        assertFalse(result.flags.contains(SafetyFlag.LOW_TRIPS_COUNT))
    }

    @Test
    fun testEvaluateDetectsLaEcuatorianaAcrossNewlineFromUserReport() {
        val guard = SafetySecurityGuard()
        val text = """
            nt
            HI
            ${'$'}1.56
            ${'$'}0.36/km (estimado)
            ldentidad digital verificada o Tarjeta
            * 4.93 (524)
            +${'$'}0.34 por inicio de viaje
            A5 min (1.5 km)
            Av. Guayanay Nan, La Concordia,
            Quitumbe
            Viaje: 8 min (2.9 km)
            X
            Ü Joaquin Játiva S43-214 y, Florida, La
            Ecuatoriana
            Aceptar
        """.trimIndent()
        val result = guard.evaluate(text)

        assertFalse("Debe marcarse como inseguro por destino en zona de riesgo La Ecuatoriana", result.isSafe)
        assertTrue(result.flags.contains(SafetyFlag.DANGER_ZONE))
        assertEquals("la ecuatoriana", result.matchedDangerZone)
        assertTrue(result.warningMessage?.contains("ECUATORIANA") == true)
    }

    @Test
    fun testLaTolaLaFlorestaAndItchimbiaClassifiedAsGoodZonesNotDangerZones() {
        val guard = SafetySecurityGuard()
        
        // Test La Tola
        val tolaText = "UberX $3.50 · 10 min (3.0 km) ★ 4.90 (50) · Destino: La Tola"
        val tolaResult = guard.evaluate(tolaText)
        assertTrue("La Tola debe ser segura", tolaResult.isSafe)
        assertFalse("La Tola no debe ser zona de riesgo", tolaResult.flags.contains(SafetyFlag.DANGER_ZONE))
        assertEquals("la tola", tolaResult.matchedGoodZone)
        assertTrue(tolaResult.isGoodDestination)

        // Test Itchimbia
        val itchimbiaText = "UberX $2.80 · 8 min (2.5 km) ★ 4.88 (45) · Parque Itchimbía"
        val itchimbiaResult = guard.evaluate(itchimbiaText)
        assertTrue("Itchimbía debe ser seguro", itchimbiaResult.isSafe)
        assertEquals("itchimbia", itchimbiaResult.matchedGoodZone)
        assertTrue(itchimbiaResult.isGoodDestination)

        // Test La Floresta
        val florestaText = "UberX $4.20 · 11 min (3.8 km) ★ 4.92 (120) · Destino: La Floresta, Madrid y Coruña"
        val florestaResult = guard.evaluate(florestaText)
        assertTrue("La Floresta debe ser segura", florestaResult.isSafe)
        assertFalse("La Floresta no debe ser zona de riesgo", florestaResult.flags.contains(SafetyFlag.DANGER_ZONE))
        assertEquals("la floresta", florestaResult.matchedGoodZone)
        assertTrue(florestaResult.isGoodDestination)
    }

    @Test
    fun testLaLibertadIsDangerZoneAndNeverGoodZone() {
        val guard = SafetySecurityGuard()

        val libertadText = "UberX $4.00 · 12 min (4.5 km) ★ 4.90 (50) · Destino: La Libertad, Templo de la Patria"
        val libertadResult = guard.evaluate(libertadText)
        assertFalse("La Libertad debe ser marcada como zona de riesgo", libertadResult.isSafe)
        assertTrue(libertadResult.flags.contains(SafetyFlag.DANGER_ZONE))
        assertEquals("la libertad", libertadResult.matchedDangerZone)
        assertNull(libertadResult.matchedGoodZone)
        assertFalse(libertadResult.isGoodDestination)
        assertTrue(libertadResult.warningMessage?.contains("ZONA DE RIESGO: LA LIBERTAD") == true)

        val cimaText = "UberX $3.50 · 10 min (3.8 km) ★ 4.85 (30) · Destino: Cima de la Libertad"
        val cimaResult = guard.evaluate(cimaText)
        assertFalse(cimaResult.isSafe)
        assertTrue(cimaResult.flags.contains(SafetyFlag.DANGER_ZONE))
        assertEquals("cima de la libertad", cimaResult.matchedDangerZone)
    }

    @Test
    fun testNoReturnZonesClassification() {
        val guard = SafetySecurityGuard()

        // Aeropuerto / Tababela must be detected as No-Return deadhead zone, NOT good zone
        val airportText = "UberX $19.50 · 42 min (36.0 km) ★ 4.96 (210) · Destino: Aeropuerto Mariscal Sucre"
        val airportResult = guard.evaluate(airportText)
        assertTrue(airportResult.isSafe)
        assertEquals("aeropuerto", airportResult.matchedNoReturnZone)
        assertTrue(airportResult.isNoReturnZone)
        assertNull(airportResult.matchedGoodZone)
        assertFalse(airportResult.isGoodDestination)

        // Puembo
        val puemboText = "UberX $14.00 · 30 min (22.0 km) ★ 4.91 (80) · Destino Puembo Centro"
        val puemboResult = guard.evaluate(puemboText)
        assertEquals("puembo", puemboResult.matchedNoReturnZone)
        assertTrue(puemboResult.isNoReturnZone)

        // El Quinche
        val quincheText = "UberX $22.00 · 50 min (40.0 km) ★ 4.90 (65) · Hacia El Quinche"
        val quincheResult = guard.evaluate(quincheText)
        assertEquals("el quinche", quincheResult.matchedNoReturnZone)
        assertTrue(quincheResult.isNoReturnZone)
    }

    @Test
    fun parseNoReturnZones_splitsInputProperly() {
        val rawInput = "Aeropuerto, Tababela\nPuembo; Pifo, El Quinche"
        val parsed = SafetySecurityGuard.parseNoReturnZones(rawInput)
        assertTrue(parsed.contains("aeropuerto"))
        assertTrue(parsed.contains("tababela"))
        assertTrue(parsed.contains("puembo"))
        assertTrue(parsed.contains("pifo"))
        assertTrue(parsed.contains("el quinche"))
    }

    @Test
    fun testCarcelenBajoIsDangerAndNotConfusedWithCarcelenAltoOrCarcelen() {
        val guard = SafetySecurityGuard()

        // 1. Carcelen Bajo MUST be a danger zone and NEVER a good zone
        val bajoText = "UberX $3.80 · 12 min (4.1 km) ★ 4.90 (80) · Destino: Carcelén Bajo, Calle Sabanilla"
        val bajoResult = guard.evaluate(bajoText)
        assertFalse("Carcelén Bajo debe ser marcado como inseguro", bajoResult.isSafe)
        assertTrue(bajoResult.flags.contains(SafetyFlag.DANGER_ZONE))
        assertEquals("carcelen bajo", bajoResult.matchedDangerZone)
        assertNull("Carcelén Bajo no debe tener matchedGoodZone", bajoResult.matchedGoodZone)
        assertFalse("Carcelén Bajo no debe ser considerado goodDestination", bajoResult.isGoodDestination)

        // 2. Carcelen Alto MUST be safe (not a danger zone)
        val altoText = "UberX $4.50 · 15 min (5.0 km) ★ 4.95 (150) · Destino: Carcelén Alto, Colegio Einstein"
        val altoResult = guard.evaluate(altoText)
        assertTrue("Carcelén Alto debe ser seguro", altoResult.isSafe)
        assertFalse(altoResult.flags.contains(SafetyFlag.DANGER_ZONE))
        assertNull(altoResult.matchedDangerZone)

        // 3. Carcelen (central/residencial) MUST be safe (not a danger zone)
        val carcelenText = "UberX $4.00 · 14 min (4.8 km) ★ 4.92 (110) · Destino: Carcelén, Plaza Central"
        val carcelenResult = guard.evaluate(carcelenText)
        assertTrue("Carcelén central debe ser seguro", carcelenResult.isSafe)
        assertFalse(carcelenResult.flags.contains(SafetyFlag.DANGER_ZONE))
        assertNull(carcelenResult.matchedDangerZone)
    }

    @Test
    fun testExclusiveZoneMode_whenDisabled_doesNotFlagOutsideZones() {
        val guardDisabled = SafetySecurityGuard(exclusiveZoneEnabled = false)
        val text = "UberX $6.00 · 18 min (7.0 km) ★ 4.90 (80) · Destino: La Carolina"
        val result = guardDisabled.evaluate(text)

        assertFalse(result.isExclusiveZoneActive)
        assertFalse(result.isOutsideExclusiveZone)
        assertNull(result.matchedExclusiveZone)
        assertFalse(result.flags.contains(SafetyFlag.OUTSIDE_EXCLUSIVE_ZONE))
    }

    @Test
    fun testExclusiveZoneMode_whenEnabled_detectsInsideZones() {
        val guardEnabled = SafetySecurityGuard(exclusiveZoneEnabled = true)

        // Destination inside exclusive zone (e.g. Ponceano Alto)
        val insideText = "UberX $3.50 · 10 min (3.2 km) ★ 4.92 (95) · Destino: Ponceano Alto"
        val insideResult = guardEnabled.evaluate(insideText)

        assertTrue(insideResult.isExclusiveZoneActive)
        assertFalse(insideResult.isOutsideExclusiveZone)
        assertEquals("ponceano alto", insideResult.matchedExclusiveZone)
        assertFalse(insideResult.flags.contains(SafetyFlag.OUTSIDE_EXCLUSIVE_ZONE))
        assertTrue(insideResult.isSafe)
    }

    @Test
    fun testExclusiveZoneMode_whenEnabled_flagsOutsideZones() {
        val guardEnabled = SafetySecurityGuard(exclusiveZoneEnabled = true)

        // Destination outside exclusive zone (e.g. La Floresta)
        val outsideText = "UberX $8.00 · 25 min (12.0 km) ★ 4.95 (140) · Destino: La Floresta"
        val outsideResult = guardEnabled.evaluate(outsideText)

        assertTrue(outsideResult.isExclusiveZoneActive)
        assertTrue(outsideResult.isOutsideExclusiveZone)
        assertNull(outsideResult.matchedExclusiveZone)
        assertTrue(outsideResult.flags.contains(SafetyFlag.OUTSIDE_EXCLUSIVE_ZONE))
        assertTrue(outsideResult.warningMessage?.contains("FUERA DE ZONA TURBO") == true)
    }

    @Test
    fun testExclusiveZoneMode_dangerZoneStillTriggersDanger() {
        val guardEnabled = SafetySecurityGuard(exclusiveZoneEnabled = true)

        // Even in exclusive mode, Carcelén Bajo must be flagged as DANGER_ZONE
        val dangerText = "UberX $3.80 · 12 min (4.1 km) ★ 4.90 (80) · Destino: Carcelén Bajo"
        val dangerResult = guardEnabled.evaluate(dangerText)

        assertFalse("Debe ser marcado como inseguro", dangerResult.isSafe)
        assertTrue(dangerResult.flags.contains(SafetyFlag.DANGER_ZONE))
        assertEquals("carcelen bajo", dangerResult.matchedDangerZone)
    }

    @Test
    fun testExclusiveZoneMode_whenPickupInExclusiveZone_butDestinationOutside_flagsOutside() {
        val guardEnabled = SafetySecurityGuard(exclusiveZoneEnabled = true)

        // Pickup is in Cotocollao (Turbo zone), but Dropoff after Viaje is in Kennedy (outside Turbo zone)
        val offerText = """
            ★ 4.95 (120)
            A 4 min (1.2 km)
            Cotocollao, Av. de la Prensa
            Viaje: 18 min (7.5 km)
            Kennedy, Av. 6 de Diciembre
            Aceptar
        """.trimIndent()

        val result = guardEnabled.evaluate(offerText)

        assertTrue(result.isExclusiveZoneActive)
        assertTrue("Debe marcarse como FUERA de zona porque el destino Kennedy no está en la zona Turbo", result.isOutsideExclusiveZone)
        assertNull(result.matchedExclusiveZone)
        assertTrue(result.flags.contains(SafetyFlag.OUTSIDE_EXCLUSIVE_ZONE))
        assertTrue(result.warningMessage?.contains("FUERA DE ZONA TURBO") == true)
    }

    @Test
    fun testExclusiveZoneMode_whenBothPickupAndDestinationInExclusiveZone_isInside() {
        val guardEnabled = SafetySecurityGuard(exclusiveZoneEnabled = true)

        // Pickup in Cotocollao and Dropoff in Ponceano Alto (both inside Turbo zone)
        val offerText = """
            ★ 4.95 (120)
            A 3 min (1.0 km)
            Cotocollao, Av. de la Prensa
            Viaje: 10 min (3.2 km)
            Ponceano Alto, Real Audiencia
            Aceptar
        """.trimIndent()

        val result = guardEnabled.evaluate(offerText)

        assertTrue(result.isExclusiveZoneActive)
        assertFalse("Debe considerarse DENTRO de la zona", result.isOutsideExclusiveZone)
        assertEquals("ponceano alto", result.matchedExclusiveZone)
        assertFalse(result.flags.contains(SafetyFlag.OUTSIDE_EXCLUSIVE_ZONE))
    }

    @Test
    fun testExclusiveZoneMode_contiguousSectorsDetected() {
        val guardEnabled = SafetySecurityGuard(exclusiveZoneEnabled = true)

        val sanCarlosText = "UberX $3.50 · 8 min (2.5 km) ★ 4.92 (50) · Destino: San Carlos"
        val sanCarlosResult = guardEnabled.evaluate(sanCarlosText)
        assertFalse(sanCarlosResult.isOutsideExclusiveZone)
        assertEquals("san carlos", sanCarlosResult.matchedExclusiveZone)

        val pinarText = "UberX $4.20 · 12 min (3.8 km) ★ 4.90 (70) · Destino: El Pinar Alto"
        val pinarResult = guardEnabled.evaluate(pinarText)
        assertFalse(pinarResult.isOutsideExclusiveZone)
        assertEquals("el pinar alto", pinarResult.matchedExclusiveZone)

        val cochapambaText = "UberX $3.80 · 11 min (3.0 km) ★ 4.88 (40) · Destino: Cochapamba"
        val cochapambaResult = guardEnabled.evaluate(cochapambaText)
        assertFalse(cochapambaResult.isOutsideExclusiveZone)
        assertEquals("cochapamba", cochapambaResult.matchedExclusiveZone)
    }

    @Test
    fun testDangerZoneInPickup_stillFlagsDangerZoneEvenIfExclusiveEnabled() {
        val guardEnabled = SafetySecurityGuard(
            exclusiveZoneEnabled = true,
            dangerZones = setOf("comite del pueblo", "carcelen bajo")
        )

        // Pickup in Comité del Pueblo (danger zone), destination in Cotocollao (exclusive zone)
        val dangerPickupText = """
            ★ 4.90 (80)
            A 5 min (1.5 km)
            Comité del Pueblo, Av. Jorge Garcés
            Viaje: 15 min (5.0 km)
            Cotocollao, Calle Bellavista
            Aceptar
        """.trimIndent()

        val result = guardEnabled.evaluate(dangerPickupText)

        assertFalse("Debe marcarse como inseguro aunque el destino esté en zona exclusiva", result.isSafe)
        assertTrue(result.flags.contains(SafetyFlag.DANGER_ZONE))
        assertEquals("comite del pueblo", result.matchedDangerZone)
        assertTrue(result.warningMessage?.contains("ZONA DE RIESGO: COMITE DEL PUEBLO") == true)
    }

    @Test
    fun testExtractDestinationText_variousFormats() {
        val viajeText = "Cotocollao\nViaje: 12 min (4.5 km)\nPonceano Alto"
        assertEquals("12 min (4.5 km)\nPonceano Alto", SafetySecurityGuard.extractDestinationText(viajeText))

        val viajeColonSpace = "Cotocollao\nViaje : 12 min (4.5 km)\nSan Carlos"
        assertEquals("12 min (4.5 km)\nSan Carlos", SafetySecurityGuard.extractDestinationText(viajeColonSpace))

        val destinoText = "Cotocollao · Destino: El Pinar"
        assertEquals("El Pinar", SafetySecurityGuard.extractDestinationText(destinoText))

        val haciaText = "Recogida en Cotocollao hacia La Kennedy"
        assertEquals("La Kennedy", SafetySecurityGuard.extractDestinationText(haciaText))

        val noDelimiter = "UberX $5.00 · 10 min"
        assertNull(SafetySecurityGuard.extractDestinationText(noDelimiter))
    }

    @Test
    fun testRealWorldReport_6a9ee0d8_exclusiveZoneDoesNotMatchPickupLaConcepcion() {
        val guardEnabled = SafetySecurityGuard(exclusiveZoneEnabled = true)

        // Real OCR text from Supabase feedback report 6a9ee0d8
        val rawOcrText = """
            A
            tro
            Centro Comercial
            El Bosque
            Google
            COCHAPAMBA
            Battca del
            Voto Nacional
            $2.89
            Parque
            tenariO
            * 4.92 (350)
            Quicro
            UberX Exclusivo
            LA AROLINA
            LA PR
            $0.24/km (estimado)
            EL INCA
            delSur
            LA FLSTA
            A8 min (2.6 km)
            ldentidad digital verificada o Tarjeta
            PULO
            Aucas, Andalucia, La Concepción
            Viaje: 23 min (9.7 km)
            Vizcaya 573, Mariscal Sucre
            Aceptar
            Universida
            Las Améric
            SAN RAFAEL
            X
            CUMBAY
            ma
        """.trimIndent()

        val result = guardEnabled.evaluate(rawOcrText)

        assertTrue(result.isExclusiveZoneActive)
        assertTrue("Destino Vizcaya 573, Mariscal Sucre debe marcarse FUERA de zona Turbo aunque recogida esté en La Concepción", result.isOutsideExclusiveZone)
        assertNull(result.matchedExclusiveZone)
        assertTrue(result.flags.contains(SafetyFlag.OUTSIDE_EXCLUSIVE_ZONE))
    }

    @Test
    fun testFloresta_whenExclusiveZoneActive_isNotGoodDestinationAndFlagsOutside() {
        val guardExclusive = SafetySecurityGuard(exclusiveZoneEnabled = true)

        val offerText = """
            ★ 4.95 (120)
            A 3 min (1.0 km)
            Cotocollao, Av. de la Prensa
            Viaje: 20 min (8.5 km)
            La Floresta, Madrid y Toledo
            Aceptar
        """.trimIndent()

        val result = guardExclusive.evaluate(offerText)

        assertTrue(result.isExclusiveZoneActive)
        assertTrue("La Floresta está fuera de la zona Turbo", result.isOutsideExclusiveZone)
        assertNull("En modo Turbo, una zona fuera no debe considerarse destino bueno efectivo", result.matchedGoodZone)
        assertFalse(result.isGoodDestination)
        assertTrue(result.flags.contains(SafetyFlag.OUTSIDE_EXCLUSIVE_ZONE))
    }

    @Test
    fun testValleDeLosChillosAndTumbaco_classifiedAsNoReturnZones() {
        val guard = SafetySecurityGuard(exclusiveZoneEnabled = false)

        val chillosText = "UberX $8.50 · 30 min (18.0 km) ★ 4.90 (80) · Destino: Valle de los Chillos, San Rafael"
        val chillosResult = guard.evaluate(chillosText)
        assertNotNull(chillosResult.matchedNoReturnZone)
        assertTrue(chillosResult.isNoReturnZone)

        val tumbacoText = "UberX $7.00 · 25 min (15.0 km) ★ 4.88 (60) · Destino: Tumbaco, Central"
        val tumbacoResult = guard.evaluate(tumbacoText)
        assertEquals("tumbaco", tumbacoResult.matchedNoReturnZone)
        assertTrue(tumbacoResult.isNoReturnZone)
    }

    @Test
    fun testRealWorldReport_24ced083_groupedAddresses_destinationIsLaMagdalenaNotPonceano() {
        val guardExclusive = SafetySecurityGuard(exclusiveZoneEnabled = true)

        // Exact OCR raw text from report 24ced083 where both addresses appear at bottom after Aceptar
        val rawOcrText = """
            Google
            EL CONDADO
            22
            cOTOCOLLAO
            $6.79
            * 4.86
            Comfort Exclusivo
            LA CAROLINA
            ito
            $0.31/kmn (estimado)
            N
            A7min (2.5 km)
            28B
            ldentidad digital verificadao Tarjeta
            Viaje: 30 min (19.5 km)
            CUMBAYÁ
            Boost+ de $1.12
            Lumbisi
            Aceptar
            Bartolomé Sánchez, Ponceano
            Pedro Dorado 169, La Magdalena
            X
            LA
        """.trimIndent()

        val result = guardExclusive.evaluate(rawOcrText)

        assertTrue(result.isExclusiveZoneActive)
        assertTrue("Destino La Magdalena debe marcarse FUERA de zona Turbo aunque recogida esté en Ponceano", result.isOutsideExclusiveZone)
        assertNull(result.matchedExclusiveZone)
        assertTrue(result.flags.contains(SafetyFlag.OUTSIDE_EXCLUSIVE_ZONE))
    }

    @Test
    fun parseExclusiveZones_splitsInputProperly() {
        val rawInput = "Ponceano, Carcelén\nCotocollao; El Condado"
        val parsed = SafetySecurityGuard.parseExclusiveZones(rawInput)
        assertTrue(parsed.contains("ponceano"))
        assertTrue(parsed.contains("carcelén") || parsed.contains("carcelen"))
        assertTrue(parsed.contains("cotocollao"))
        assertTrue(parsed.contains("el condado"))
    }

    @Test
    fun testThreePillZoneClassification_commercialGreen_residentialOrange_dangerRed() {
        val guard = SafetySecurityGuard()

        // 1. Commercial / Bars (Green 🟢)
        val commercialOffer = "UberX $4.50 · 12 min (4.0 km) ★ 4.90 (100) · Destino: La Carolina, República de El Salvador"
        val commResult = guard.evaluate(commercialOffer)
        assertEquals(ZoneTier.COMMERCIAL_BARS, commResult.zoneTier)
        assertFalse(commResult.safetyLock.isLocked)

        // 2. Residential / Valley (Orange 🟠)
        val residentialOffer = "UberX $5.00 · 15 min (5.5 km) ★ 4.92 (80) · Destino: Urbanización El Bosque"
        val resResult = guard.evaluate(residentialOffer)
        assertEquals(ZoneTier.RESIDENTIAL, resResult.zoneTier)
        assertFalse(resResult.safetyLock.isLocked)

        // 3. Danger Zone (Red 🔴)
        val dangerOffer = "UberX $3.50 · 10 min (3.0 km) ★ 4.90 (50) · Destino: San Roque, Mercado Central"
        val dangerResult = guard.evaluate(dangerOffer)
        assertEquals(ZoneTier.DANGER, dangerResult.zoneTier)
        assertTrue(dangerResult.safetyLock.isLocked)
        assertEquals("DANGER_ZONE", dangerResult.safetyLock.reasonCode)
        assertTrue(dangerResult.safetyLock.pill1Text.startsWith("🔒"))
        assertTrue(dangerResult.safetyLock.pill2Text.startsWith("🔒"))
        assertTrue(dangerResult.safetyLock.pill3Text.startsWith("🔒"))
    }

    @Test
    fun testSafetyLockCircuitBreaker_triggersForAllRiskTypes() {
        val guard = SafetySecurityGuard()

        // Cash payment lock
        val cashOffer = "UberX $4.00 · 10 min (3.0 km) ★ 4.90 (50) · Pago en Efectivo · Destino: La Carolina"
        val cashResult = guard.evaluate(cashOffer)
        assertTrue(cashResult.safetyLock.isLocked)
        assertEquals("CASH_PAYMENT", cashResult.safetyLock.reasonCode)
        assertEquals("🔒\nEFEC", cashResult.safetyLock.pill1Text)
        assertEquals("🔒\nTIVO", cashResult.safetyLock.pill2Text)
        assertEquals("🔒\nBLOQ", cashResult.safetyLock.pill3Text)

        // Low rating lock
        val lowRatingOffer = "UberX $4.00 · 10 min (3.0 km) ★ 4.40 (50) · Destino: La Carolina"
        val lowRatingResult = guard.evaluate(lowRatingOffer)
        assertTrue(lowRatingResult.safetyLock.isLocked)
        assertEquals("LOW_RATING", lowRatingResult.safetyLock.reasonCode)
        assertEquals("🔒\nNOTA", lowRatingResult.safetyLock.pill1Text)
        assertEquals("🔒\n4.4★", lowRatingResult.safetyLock.pill2Text)
        assertEquals("🔒\nBAJA", lowRatingResult.safetyLock.pill3Text)

        // Multiple stops lock
        val multiStopOffer = "UberX $6.00 · 20 min (8.0 km) ★ 4.95 (100) · 2 paradas múltiples · Destino: La Carolina"
        val multiStopResult = guard.evaluate(multiStopOffer)
        assertTrue(multiStopResult.safetyLock.isLocked)
        assertEquals("MULTIPLE_STOPS", multiStopResult.safetyLock.reasonCode)
        assertEquals("🔒\nMULT", multiStopResult.safetyLock.pill1Text)
        assertEquals("🔒\nPARA", multiStopResult.safetyLock.pill2Text)
        assertEquals("🔒\nDAS", multiStopResult.safetyLock.pill3Text)

        // Low trips count lock
        val lowTripsGuard = SafetySecurityGuard(minPassengerTrips = 25)
        val lowTripsOffer = "UberX $3.50 · 8 min (2.5 km) ★ 4.90 (8) · Destino: La Carolina"
        val lowTripsResult = lowTripsGuard.evaluate(lowTripsOffer)
        assertTrue(lowTripsResult.safetyLock.isLocked)
        assertEquals("LOW_TRIPS_COUNT", lowTripsResult.safetyLock.reasonCode)
        assertEquals("🔒\nCUEN", lowTripsResult.safetyLock.pill1Text)
        assertEquals("🔒\nNUEV", lowTripsResult.safetyLock.pill2Text)
        assertEquals("🔒\n8v", lowTripsResult.safetyLock.pill3Text)
    }

    @Test
    fun testSolandaAndChillogalloResidentialVsCriticalSubsectorsDanger() {
        val guard = SafetySecurityGuard()

        // 1. Solanda central / avenida (Residential, not danger)
        val solandaCentral = "UberX $3.20 · 10 min (3.5 km) ★ 4.88 (150) · Destino: Av. Ajaví, Solanda"
        val solandaResult = guard.evaluate(solandaCentral)
        assertTrue("Solanda central debe ser seguro", solandaResult.isSafe)
        assertNull(solandaResult.matchedDangerZone)
        assertEquals(ZoneTier.RESIDENTIAL, solandaResult.zoneTier)
        assertFalse(solandaResult.safetyLock.isLocked)

        // 2. Solanda Baja / Solanda (Residential zone towards driver's home)
        val solandaBaja = "UberX $3.00 · 9 min (2.8 km) ★ 4.85 (40) · Destino: Solanda Baja, La Isla"
        val bajaResult = guard.evaluate(solandaBaja)
        assertTrue("Solanda Baja debe ser zona residencial para retorno a casa", bajaResult.isSafe)
        assertEquals(ZoneTier.RESIDENTIAL, bajaResult.zoneTier)
        assertFalse(bajaResult.safetyLock.isLocked)

        // 3. Chillogallo central / comercial (Residential, not blanket danger)
        val chillogalloCentral = "UberX $3.80 · 12 min (4.2 km) ★ 4.90 (85) · Destino: Chillogallo Central, Plaza Cinto"
        val chillogalloResult = guard.evaluate(chillogalloCentral)
        assertTrue("Chillogallo central debe ser seguro", chillogalloResult.isSafe)
        assertNull(chillogalloResult.matchedDangerZone)
        assertEquals(ZoneTier.RESIDENTIAL, chillogalloResult.zoneTier)
        assertFalse(chillogalloResult.safetyLock.isLocked)

        // 4. Chillogallo Alto (Critical slope / danger)
        val chillogalloAlto = "UberX $4.00 · 15 min (5.0 km) ★ 4.82 (30) · Destino: Chillogallo Alto, Laderas"
        val chillogalloAltoResult = guard.evaluate(chillogalloAlto)
        assertFalse("Chillogallo Alto debe ser marcado como zona de riesgo", chillogalloAltoResult.isSafe)
        assertTrue(chillogalloAltoResult.flags.contains(SafetyFlag.DANGER_ZONE))
        assertEquals("chillogallo alto", chillogalloAltoResult.matchedDangerZone)
        assertEquals(ZoneTier.DANGER, chillogalloAltoResult.zoneTier)

        // 5. Martha Bucaram (South danger zone)
        val marthaText = "UberX $3.50 · 12 min (4.0 km) ★ 4.85 (50) · Destino: Martha Bucaram, Quitumbe"
        val marthaResult = guard.evaluate(marthaText)
        assertFalse(marthaResult.isSafe)
        assertTrue(marthaResult.flags.contains(SafetyFlag.DANGER_ZONE))
        assertEquals("martha bucaram", marthaResult.matchedDangerZone)

        // 6. La Lucha de los Pobres (South danger zone)
        val luchaText = "UberX $3.00 · 10 min (3.0 km) ★ 4.88 (60) · Destino: La Lucha de los Pobres"
        val luchaResult = guard.evaluate(luchaText)
        assertFalse(luchaResult.isSafe)
        assertTrue(luchaResult.flags.contains(SafetyFlag.DANGER_ZONE))
        assertEquals("la lucha de los pobres", luchaResult.matchedDangerZone)
    }

    @Test
    fun testExpandedGoodZonesCommercialPill() {
        val guard = SafetySecurityGuard()

        // La Pradera
        val praderaText = "UberX $3.50 · 8 min (2.5 km) ★ 4.93 (180) · Destino: La Pradera, Av. Mariana de Jesús"
        val praderaResult = guard.evaluate(praderaText)
        assertTrue(praderaResult.isSafe)
        assertEquals("la pradera", praderaResult.matchedGoodZone)
        assertEquals(ZoneTier.COMMERCIAL_BARS, praderaResult.zoneTier)

        // Ponceano Alto (Good zone)
        val ponceanoAltoText = "UberX $4.00 · 10 min (3.0 km) ★ 4.91 (90) · Destino: Ponceano Alto"
        val ponceanoAltoResult = guard.evaluate(ponceanoAltoText)
        assertTrue(ponceanoAltoResult.isSafe)
        assertEquals("ponceano alto", ponceanoAltoResult.matchedGoodZone)
        assertEquals(ZoneTier.COMMERCIAL_BARS, ponceanoAltoResult.zoneTier)
    }

    @Test
    fun testUserRequestedQuitoZonesIncaRedAndHomeRoutesOrange() {
        val guard = SafetySecurityGuard()

        // El Inca -> Red / Danger
        val incaOffer = "UberX $4.50 · 15 min (5.0 km) ★ 4.90 · Destino: Av. El Inca y 6 de Diciembre"
        val incaResult = guard.evaluate(incaOffer)
        assertFalse("El Inca debe ser zona roja", incaResult.isSafe)
        assertTrue(incaResult.flags.contains(SafetyFlag.DANGER_ZONE))
        assertEquals(ZoneTier.DANGER, incaResult.zoneTier)

        // San Isidro del Inca -> Red / Danger
        val sanIsidroInca = "UberX $5.00 · 18 min (6.0 km) ★ 4.88 · Destino: San Isidro del Inca"
        val sanIsidroResult = guard.evaluate(sanIsidroInca)
        assertFalse("San Isidro del Inca debe ser zona roja", sanIsidroResult.isSafe)
        assertEquals(ZoneTier.DANGER, sanIsidroResult.zoneTier)

        // Quitumbe -> Orange / Residential
        val quitumbeOffer = "UberX $6.00 · 20 min (8.0 km) ★ 4.92 · Destino: Quitumbe Terminal"
        val quitumbeResult = guard.evaluate(quitumbeOffer)
        assertTrue("Quitumbe debe ser zona residencial segura", quitumbeResult.isSafe)
        assertEquals(ZoneTier.RESIDENTIAL, quitumbeResult.zoneTier)

        // La Magdalena -> Orange / Residential
        val magdalenaOffer = "UberX $3.50 · 12 min (4.0 km) ★ 4.85 · Destino: La Magdalena"
        val magdalenaResult = guard.evaluate(magdalenaOffer)
        assertTrue("La Magdalena debe ser zona residencial", magdalenaResult.isSafe)
        assertEquals(ZoneTier.RESIDENTIAL, magdalenaResult.zoneTier)

        // Chimbacalle -> Red / Danger (vetoed)
        val chimbacalleOffer = "UberX $3.00 · 10 min (3.2 km) ★ 4.89 · Destino: Chimbacalle"
        val chimbacalleResult = guard.evaluate(chimbacalleOffer)
        assertFalse("Chimbacalle debe ser zona vetada", chimbacalleResult.isSafe)
        assertTrue(chimbacalleResult.flags.contains(SafetyFlag.DANGER_ZONE))
        assertEquals(ZoneTier.DANGER, chimbacalleResult.zoneTier)

        // La Mena -> Orange / Residential
        val menaOffer = "UberX $3.80 · 14 min (4.5 km) ★ 4.90 · Destino: La Mena"
        val menaResult = guard.evaluate(menaOffer)
        assertTrue("La Mena debe ser zona residencial", menaResult.isSafe)
        assertEquals(ZoneTier.RESIDENTIAL, menaResult.zoneTier)

        // San Bartolo -> Orange / Residential
        val bartoloOffer = "UberX $4.00 · 15 min (5.0 km) ★ 4.88 · Destino: San Bartolo"
        val bartoloResult = guard.evaluate(bartoloOffer)
        assertTrue("San Bartolo debe ser zona residencial", bartoloResult.isSafe)
        assertEquals(ZoneTier.RESIDENTIAL, bartoloResult.zoneTier)

        // Puengasí -> Red / Danger
        val puengasiOffer = "UberX $3.50 · 12 min (4.0 km) ★ 4.88 · Destino: Puengasí"
        val puengasiResult = guard.evaluate(puengasiOffer)
        assertFalse("Puengasí debe ser zona roja", puengasiResult.isSafe)
        assertTrue(puengasiResult.flags.contains(SafetyFlag.DANGER_ZONE))
        assertEquals(ZoneTier.DANGER, puengasiResult.zoneTier)

        // Cumbayá -> Red / Danger
        val cumbayaOffer = "UberX $7.00 · 20 min (10.0 km) ★ 4.90 · Destino: Cumbayá"
        val cumbayaResult = guard.evaluate(cumbayaOffer)
        assertFalse("Cumbayá debe ser zona roja", cumbayaResult.isSafe)
        assertTrue(cumbayaResult.flags.contains(SafetyFlag.DANGER_ZONE))
        assertEquals(ZoneTier.DANGER, cumbayaResult.zoneTier)

        // El Valle -> Red / Danger
        val valleOffer = "UberX $8.00 · 25 min (12.0 km) ★ 4.95 · Destino: El Valle"
        val valleResult = guard.evaluate(valleOffer)
        assertFalse("El Valle debe ser zona roja", valleResult.isSafe)
        assertTrue(valleResult.flags.contains(SafetyFlag.DANGER_ZONE))
        assertEquals(ZoneTier.DANGER, valleResult.zoneTier)
    }

    @Test
    fun testMapPoiElIncaDoesNotTriggerDangerZone_whenDestinationIsSafeQuitoTennis() {
        val guard = SafetySecurityGuard()

        // Real text from Supabase feedback report a5584c98
        // Notice "EL INCA" is a background map POI, but pickup is Av. América, Rumipamba and destination is Brasil Ave 45-237, Quito Tennis, Rumipamba
        val rawOcrText = """
            Vo
            Centro Comercial
            El Bosque
            Google
            2 UberX
            ${'$'}2.92
            ${'$'}0.68/km est.
            EL INCA
            Aicentro
            LA CAROLINA
            LnPRADERA
            * 4.90 (34) 9 +${'$'}0.50 incluido
            ${'$'}0.88 Turbo+ incluido
            Evaluación de seguridad o Tarjeta..
            A7 min (1.1 km) de distancia
            Av. América, Rumipamba
            Viaje: 21 min (3.2 km)
            Brasil Ave 45-237, Quito Tennis,
            Rumipamba
            Compatibilidad
            Parque
            Metropolita
            Guangüilta
            Conocoto
            X
            X
        """.trimIndent()

        val result = guard.evaluate(rawOcrText)
        assertFalse("No debe marcar zona roja por etiqueta 'EL INCA' en el mapa cuando el destino es Quito Tennis", result.flags.contains(SafetyFlag.DANGER_ZONE))
        assertNull(result.matchedDangerZone)
        assertTrue(result.isSafe)
    }
}

