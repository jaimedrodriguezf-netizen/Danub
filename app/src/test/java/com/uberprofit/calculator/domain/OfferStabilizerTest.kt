package com.uberprofit.calculator.domain

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class OfferStabilizerTest {

    private lateinit var stabilizer: OfferStabilizer

    private fun createEvaluation(
        pay: Double = 3.50,
        totalDist: Double = 5.0,
        totalDur: Int = 15,
        pickupDist: Double = 1.0,
        tripDist: Double = 4.0,
        pickupDur: Int = 4,
        tripDur: Int = 11,
        category: Category = Category.GOOD,
        rawText: String = "Offer for $$pay"
    ): TripEvaluation {
        val offer = OfferData(
            pay = pay,
            distanceKm = totalDist,
            estimatedDurationMinutes = totalDur,
            pickupDistanceKm = pickupDist,
            tripDistanceKm = tripDist,
            pickupDurationMinutes = pickupDur,
            tripDurationMinutes = tripDur,
            rawText = rawText
        )
        val metrics = CalculationMetrics(
            pay = pay,
            totalDistanceKm = totalDist,
            totalDurationMinutes = totalDur,
            operatingCost = totalDist * 0.15,
            netProfit = pay - (totalDist * 0.15),
            profitMarginPercentage = 60.0,
            grossRatePerKm = pay / totalDist,
            netRatePerKm = (pay - (totalDist * 0.15)) / totalDist,
            effectiveHourlyRate = (pay / totalDur) * 60.0
        )
        val safety = SafetyEvaluation(
            isSafe = true,
            flags = emptyList(),
            matchedGoodZone = "Sector Central"
        )
        return TripEvaluation(
            offer = offer,
            metrics = metrics,
            category = category,
            safety = safety
        )
    }

    @Before
    fun setUp() {
        stabilizer = OfferStabilizer(offerWindowMs = 12_000L)
    }

    @Test
    fun testFirstOfferPublishesImmediately() {
        val eval = createEvaluation(pay = 4.00, totalDist = 6.0, totalDur = 18)
        val result = stabilizer.process(eval, nowMs = 1000L)

        assertTrue(result is StabilizationResult.Publish)
        val publish = result as StabilizationResult.Publish
        assertFalse("Primer frame no debe ser considerado upgrade", publish.isUpgrade)
        assertEquals(4.00, publish.evaluation.offer.pay, 0.001)
        assertEquals(eval, stabilizer.currentBestEvaluation)
    }

    @Test
    fun testMinorOcrJitterRetainsWithoutFlicker() {
        val eval1 = createEvaluation(pay = 3.98, totalDist = 11.2, totalDur = 38)
        stabilizer.process(eval1, nowMs = 1000L)

        // Frame 2 at +150ms: OCR slightly misreads pay as 3.97 and dist as 11.1
        val eval2 = createEvaluation(pay = 3.97, totalDist = 11.1, totalDur = 38)
        val result = stabilizer.process(eval2, nowMs = 1150L)

        assertTrue("Pequeña variación de OCR debe retener la lectura anterior para evitar parpadeo", result is StabilizationResult.Retain)
        val retain = result as StabilizationResult.Retain
        assertEquals(3.98, retain.currentEvaluation.offer.pay, 0.001)
        assertEquals(eval1, stabilizer.currentBestEvaluation)
    }

    @Test
    fun testUpgradeWhenSubsequentFrameHasMoreCompleteData() {
        // Frame 1: Partial initial frame without split pickup/dropoff legs
        val partialEval = createEvaluation(
            pay = 5.00, totalDist = 8.0, totalDur = 20,
            pickupDist = 0.0, tripDist = 0.0, pickupDur = 0, tripDur = 0
        )
        stabilizer.process(partialEval, nowMs = 1000L)

        // Frame 2: Animation finished, full card with pickup and trip legs visible
        val completeEval = createEvaluation(
            pay = 5.00, totalDist = 8.0, totalDur = 20,
            pickupDist = 1.5, tripDist = 6.5, pickupDur = 4, tripDur = 16
        )
        val result = stabilizer.process(completeEval, nowMs = 1200L)

        assertTrue("Frame más completo debe generar una actualización (Upgrade)", result is StabilizationResult.Publish)
        val publish = result as StabilizationResult.Publish
        assertTrue(publish.isUpgrade)
        assertEquals(completeEval, stabilizer.currentBestEvaluation)
    }

    @Test
    fun testSingleConflictingFrameGeneratesDiscrepancyAndRetainsStableReading() {
        val stableEval = createEvaluation(pay = 2.50, totalDist = 4.0, totalDur = 12)
        stabilizer.process(stableEval, nowMs = 1000L)

        // Sudden conflicting reading (e.g. background noise parsed as $18.00)
        val noisyEval = createEvaluation(pay = 18.00, totalDist = 25.0, totalDur = 60)
        val result = stabilizer.process(noisyEval, nowMs = 1300L)

        assertTrue("Lectura conflictiva aislada debe reportar Discrepancy", result is StabilizationResult.Discrepancy)
        val disc = result as StabilizationResult.Discrepancy
        assertEquals(2.50, disc.current.offer.pay, 0.001)
        assertEquals(18.00, disc.candidate.offer.pay, 0.001)
        assertEquals("Debe mantener el valor estable en memoria", stableEval, stabilizer.currentBestEvaluation)
    }

    @Test
    fun testTwoConsecutiveConflictingFramesConfirmsNewOffer() {
        val firstOffer = createEvaluation(pay = 2.00, totalDist = 3.0, totalDur = 10)
        stabilizer.process(firstOffer, nowMs = 1000L)

        // New genuine stacked offer arrives: Frame 1
        val newOffer1 = createEvaluation(pay = 7.50, totalDist = 12.0, totalDur = 30)
        val res1 = stabilizer.process(newOffer1, nowMs = 1500L)
        assertTrue(res1 is StabilizationResult.Discrepancy)

        // New genuine stacked offer: Frame 2 confirms it
        val newOffer2 = createEvaluation(pay = 7.50, totalDist = 12.0, totalDur = 30)
        val res2 = stabilizer.process(newOffer2, nowMs = 1650L)
        assertTrue("Dos frames consecutivos confirmando el cambio deben publicar la nueva oferta", res2 is StabilizationResult.Publish)
        val publish = res2 as StabilizationResult.Publish
        assertEquals(7.50, publish.evaluation.offer.pay, 0.001)
    }

    @Test
    fun testNewOfferArrivingAfterInterFrameGapPublishesImmediately() {
        val firstOffer = createEvaluation(pay = 5.37, totalDist = 15.1, totalDur = 22)
        stabilizer.process(firstOffer, nowMs = 1000L)

        // 3.5 seconds later (previous offer expired or was skipped), an exclusive offer arrives ($3.59)
        // With > 2.5s gap, previous offer is no longer actively on screen and new complete offer must publish immediately
        val exclusiveOffer = createEvaluation(pay = 3.59, totalDist = 13.3, totalDur = 25)
        val result = stabilizer.process(exclusiveOffer, nowMs = 4500L)

        assertTrue("Oferta nueva tras pausa inter-frame (>2.5s) debe publicarse de inmediato sin discrepancia", result is StabilizationResult.Publish)
        val publish = result as StabilizationResult.Publish
        assertEquals(3.59, publish.evaluation.offer.pay, 0.001)
        assertEquals(exclusiveOffer, stabilizer.currentBestEvaluation)
    }

    @Test
    fun testOfferWindowExpirationResetsStabilizerForNextOffer() {
        val eval1 = createEvaluation(pay = 3.00, totalDist = 5.0, totalDur = 15)
        stabilizer.process(eval1, nowMs = 1000L)

        // 15 seconds later (window was 12_000ms), a completely different offer arrives
        val eval2 = createEvaluation(pay = 9.00, totalDist = 18.0, totalDur = 45)
        val result = stabilizer.process(eval2, nowMs = 17_000L)

        assertTrue("Tras expirar la ventana de la oferta, una nueva oferta se publica de inmediato", result is StabilizationResult.Publish)
        val publish = result as StabilizationResult.Publish
        assertFalse(publish.isUpgrade)
        assertEquals(9.00, publish.evaluation.offer.pay, 0.001)
    }

    @Test
    fun testStackedOfferWithSimilarValuesButDifferentRoutePublishesImmediately() {
        val firstCard = createEvaluation(
            pay = 3.49,
            totalDist = 8.6,
            totalDur = 23,
            rawText = "Uber Priority \$3.49 \$0.41/km est. A 8 min (2.9 km) de distancia " +
                "Fray Jodoco Ricke, Itchimbia Viaje: 15 min (5.7 km) " +
                "Gral. Alberto Enriquez S8-78, La Magdalena Me interesa"
        )
        val secondCard = createEvaluation(
            pay = 3.37,
            totalDist = 7.4,
            totalDur = 18,
            rawText = "\$3.37 \$0.46/km est. Verificado A 7 min (2.6 km) de distancia " +
                "Mariana de Jesus, Iñaquito Viaje: 18 min (4.8 km) " +
                "Fernandez de Recalde 187, Belisario Quevedo Me interesa"
        )
        stabilizer.process(firstCard, nowMs = 1000L)

        val result = stabilizer.process(secondCard, nowMs = 2500L)

        assertTrue("A stacked card with a different route must publish immediately, not wait for a second frame", result is StabilizationResult.Publish)
        val publish = result as StabilizationResult.Publish
        assertEquals(secondCard, publish.evaluation)
        assertEquals(secondCard, stabilizer.currentBestEvaluation)
    }

    @Test
    fun testStackedOfferWithNearlyIdenticalValuesButDifferentRouteDoesNotGetMerged() {
        val firstCard = createEvaluation(
            pay = 3.50,
            totalDist = 8.0,
            totalDur = 20,
            rawText = "UberX \$3.50 \$0.44/km est. A 6 min (2.4 km) de distancia " +
                "Francisco de Caldas, Centro Historico Viaje: 14 min (5.6 km) " +
                "Gral. Melchor Aymerich, Centro Historico Me interesa"
        )
        val secondCard = createEvaluation(
            pay = 3.42,
            totalDist = 8.1,
            totalDur = 21,
            rawText = "UberX \$3.42 \$0.42/km est. A 7 min (2.6 km) de distancia " +
                "Av. Mariana de Jesus, San Gabriel Viaje: 14 min (5.5 km) " +
                "Panama 157, San Juan Me interesa"
        )
        stabilizer.process(firstCard, nowMs = 1000L)

        val result = stabilizer.process(secondCard, nowMs = 2500L)

        assertTrue("Similar-looking stacked cards from different routes must not be merged as OCR jitter", result is StabilizationResult.Publish)
        assertEquals(3.42, (result as StabilizationResult.Publish).evaluation.offer.pay, 0.001)
    }

    @Test
    fun testExternalDismissalPublishesTheFollowingSimilarCardAgain() {
        val card = createEvaluation(pay = 4.20, totalDist = 7.0, totalDur = 20)
        val first = stabilizer.process(card, nowMs = 1000L)
        assertTrue(first is StabilizationResult.Publish)

        // El usuario descarta la tarjeta (clic de accesibilidad, watchdog, pantalla de estado...)
        OfferStabilizer.signalExternalDismissal()

        // La siguiente tarjeta similar llega 150 ms después: debe publicarse como oferta nueva
        val afterDismissal = stabilizer.process(card, nowMs = 1150L)
        assertTrue(
            "Tras un descarte externo la siguiente tarjeta similar debe publicarse, no retenerse",
            afterDismissal is StabilizationResult.Publish
        )
        val publish = afterDismissal as StabilizationResult.Publish
        assertFalse("El primer frame del nuevo segmento no es una mejora de datos", publish.isUpgrade)
        assertEquals(card, publish.evaluation)
        assertEquals(card, stabilizer.currentBestEvaluation)
    }

    @Test
    fun testDuplicateFrameWithoutDismissalStillRetains() {
        val card = createEvaluation(pay = 4.20, totalDist = 7.0, totalDur = 20)
        stabilizer.process(card, nowMs = 1000L)

        val duplicate = stabilizer.process(card, nowMs = 1100L)

        assertTrue(
            "Un frame duplicado de una tarjeta aún visible debe seguir retenido",
            duplicate is StabilizationResult.Retain
        )
        assertEquals(card, (duplicate as StabilizationResult.Retain).currentEvaluation)
    }

    @Test
    fun testFramesAfterExternalDismissalRetainAgain() {
        val card = createEvaluation(pay = 4.20, totalDist = 7.0, totalDur = 20)
        stabilizer.process(card, nowMs = 1000L)
        OfferStabilizer.signalExternalDismissal()

        val republished = stabilizer.process(card, nowMs = 1100L)
        assertTrue(republished is StabilizationResult.Publish)

        // El segmento se cierra una sola vez: los frames siguientes vuelven a retener
        val retained = stabilizer.process(card, nowMs = 1200L)
        assertTrue(
            "Tras el primer frame del nuevo segmento, la misma tarjeta debe retenerse otra vez",
            retained is StabilizationResult.Retain
        )
    }

    @Test
    fun testClearResetsAllState() {
        val eval = createEvaluation(pay = 4.50)
        stabilizer.process(eval, nowMs = 1000L)
        assertNotNull(stabilizer.currentBestEvaluation)

        stabilizer.clear()
        assertNull(stabilizer.currentBestEvaluation)
        assertEquals(0L, stabilizer.currentOfferFirstSeenMs)
        assertEquals(0L, stabilizer.currentOfferLastSeenMs)
    }
}
