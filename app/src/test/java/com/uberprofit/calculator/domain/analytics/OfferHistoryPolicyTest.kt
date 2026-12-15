package com.uberprofit.calculator.domain.analytics

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class OfferHistoryPolicyTest {

    private fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.set(year, month - 1, day, hour, minute, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    @Test
    fun `groups by local day newest first and keeps best offers first inside each day`() {
        val utc = TimeZone.getTimeZone("UTC")
        val offers = listOf(
            TripOfferSample(
                fare = 2.0, totalDistanceKm = 10.0, totalDurationMin = 40,
                category = "POOR", timestampMillis = millis(2026, 12, 15, 9, 0)
            ),
            TripOfferSample(
                fare = 8.0, totalDistanceKm = 8.0, totalDurationMin = 20,
                category = "GREAT", timestampMillis = millis(2026, 12, 15, 8, 0)
            ),
            TripOfferSample(
                fare = 5.0, totalDistanceKm = 10.0, totalDurationMin = 25,
                category = "GOOD", timestampMillis = millis(2026, 12, 14, 22, 0)
            ),
            TripOfferSample(
                fare = 7.0, totalDistanceKm = 10.0, totalDurationMin = 25,
                category = "GOOD", timestampMillis = millis(2026, 12, 15, 7, 0)
            )
        )

        val groups = OfferHistoryPolicy.groupByDayBestFirst(offers, utc)

        assertEquals(2, groups.size)
        assertEquals(millis(2026, 12, 15, 0, 0), groups[0].dayStartMillis)
        assertEquals(3, groups[0].offers.size)
        assertEquals("GREAT", groups[0].offers[0].category)
        assertEquals("GOOD", groups[0].offers[1].category)
        assertEquals(7.0, groups[0].offers[1].fare, 0.001)
        assertEquals("POOR", groups[0].offers[2].category)
        assertEquals(millis(2026, 12, 14, 0, 0), groups[1].dayStartMillis)
    }

    @Test
    fun `offers without timestamp go to a trailing undated group`() {
        val groups = OfferHistoryPolicy.groupByDayBestFirst(
            listOf(
                TripOfferSample(fare = 3.0, totalDistanceKm = 5.0, totalDurationMin = 15, category = "GOOD"),
                TripOfferSample(
                    fare = 4.0, totalDistanceKm = 5.0, totalDurationMin = 15, category = "GOOD",
                    timestampMillis = millis(2026, 12, 15, 10, 0)
                )
            )
        )
        assertEquals(2, groups.size)
        assertEquals(0, groups.last().dayKey)
        assertEquals(null, groups.last().dayStartMillis)
        assertEquals(1, groups.last().offers.size)
    }

    @Test
    fun `rejects chat or settings captures that lack real offer leg lines`() {
        val chatCapture = TripOfferSample(
            fare = 1.35,
            totalDistanceKm = 3.3,
            totalDurationMin = 17,
            rawText = "pending; 4 son de la v1.0.211). El problema del\nrecuadro no es uno solo...",
            category = "POOR"
        )
        val realOffer = TripOfferSample(
            fare = 2.57,
            totalDistanceKm = 9.6,
            totalDurationMin = 28,
            rawText = "2 UberX\n${'$'}2.57\nA 6 min (2.8 km) de distancia\nLa Concordia, Quitumbe\nViaje: 22 min (6.8 km)\nS51, Caupicho, Turubamba\nMe interesa",
            category = "POOR"
        )

        org.junit.Assert.assertFalse(OfferHistoryPolicy.isPlausibleOffer(chatCapture))
        org.junit.Assert.assertTrue(OfferHistoryPolicy.isPlausibleOffer(realOffer))
    }

    @Test
    fun `computes robust market median gross rate`() {
        val offers = listOf(
            TripOfferSample(fare = 2.0, totalDistanceKm = 8.0, totalDurationMin = 20),   // 0.25
            TripOfferSample(fare = 3.0, totalDistanceKm = 10.0, totalDurationMin = 25),  // 0.30
            TripOfferSample(fare = 3.5, totalDistanceKm = 10.0, totalDurationMin = 25),  // 0.35
            TripOfferSample(fare = 5.0, totalDistanceKm = 10.0, totalDurationMin = 25),  // 0.50
            TripOfferSample(fare = 900.0, totalDistanceKm = 900.0, totalDurationMin = 900) // outlier ignored
        )
        assertEquals(0.325, OfferHistoryPolicy.medianGrossRatePerKm(offers), 0.0001)
        assertEquals(0.0, OfferHistoryPolicy.medianGrossRatePerKm(emptyList()), 0.0001)
    }

    @Test
    fun `computes gross metrics and labels`() {
        val offer = TripOfferSample(fare = 5.0, totalDistanceKm = 10.0, totalDurationMin = 30)
        assertEquals(0.5, OfferHistoryPolicy.grossRatePerKm(offer), 0.001)
        assertEquals(10.0, OfferHistoryPolicy.grossHourlyRate(offer), 0.001)
        assertEquals("EXCELENTE", OfferHistoryPolicy.categoryLabel("GREAT"))
        assertEquals("PÉRDIDA", OfferHistoryPolicy.categoryLabel("POOR"))
        assertEquals("🟢", OfferHistoryPolicy.categoryIcon("GREAT"))
    }
}
