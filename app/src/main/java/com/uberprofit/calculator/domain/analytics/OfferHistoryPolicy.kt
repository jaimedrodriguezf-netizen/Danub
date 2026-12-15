package com.uberprofit.calculator.domain.analytics

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class OfferDayGroup(
    val dayKey: Int,
    val dayStartMillis: Long?,
    val offers: List<TripOfferSample>
)

object OfferHistoryPolicy {

    fun grossRatePerKm(offer: TripOfferSample): Double =
        if (offer.totalDistanceKm > 0.0) offer.fare / offer.totalDistanceKm else 0.0

    fun grossHourlyRate(offer: TripOfferSample): Double =
        if (offer.totalDurationMin > 0) (offer.fare / offer.totalDurationMin) * 60.0 else 0.0

    /** Robust median gross $/km over sane offers; 0 when no offer qualifies. */
    fun medianGrossRatePerKm(offers: List<TripOfferSample>): Double {
        val rates = offers
            .filter {
                it.fare in 1.20..35.0 &&
                    it.totalDistanceKm in 0.5..45.0 &&
                    it.totalDurationMin in 3..90
            }
            .map { grossRatePerKm(it) }
            .sorted()
        if (rates.isEmpty()) return 0.0
        val middle = rates.size / 2
        return if (rates.size % 2 == 1) rates[middle] else (rates[middle - 1] + rates[middle]) / 2.0
    }

    fun categoryRank(category: String?): Int = when (category?.uppercase(Locale.US)) {
        "GREAT" -> 0
        "GOOD" -> 1
        "ACCEPTABLE" -> 2
        "POOR" -> 3
        else -> 4
    }

    fun categoryLabel(category: String?): String = when (category?.uppercase(Locale.US)) {
        "GREAT" -> "EXCELENTE"
        "GOOD" -> "BUENA"
        "ACCEPTABLE" -> "ACEPTABLE"
        "POOR" -> "PÉRDIDA"
        else -> "SIN DATOS"
    }

    fun categoryIcon(category: String?): String = when (category?.uppercase(Locale.US)) {
        "GREAT" -> "🟢"
        "GOOD" -> "🔵"
        "ACCEPTABLE" -> "🟠"
        "POOR" -> "🔴"
        else -> "⚪"
    }

    /** Real offer card only: drops chat/settings/map OCR captures that lack offer-card leg lines. */
    fun isPlausibleOffer(offer: TripOfferSample): Boolean {
        return offer.fare > 0.0 &&
            offer.totalDistanceKm > 0.0 &&
            offer.totalDurationMin > 0 &&
            OfferAddressParser.hasStructuredLegs(offer.rawText)
    }

    /** Best runs first: category, then $/km, then $/h, then fare. */
    fun sortBestFirst(offers: List<TripOfferSample>): List<TripOfferSample> =
        offers.sortedWith(
            compareBy<TripOfferSample> { categoryRank(it.category) }
                .thenByDescending { grossRatePerKm(it) }
                .thenByDescending { grossHourlyRate(it) }
                .thenByDescending { it.fare }
        )

    /** Groups by local calendar day (newest day first), sorting leads inside each day. */
    fun groupByDayBestFirst(
        offers: List<TripOfferSample>,
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<OfferDayGroup> {
        val dated = ArrayList<TripOfferSample>()
        val undated = ArrayList<TripOfferSample>()
        for (offer in offers) {
            if (offer.timestampMillis > 0L) dated.add(offer) else undated.add(offer)
        }
        val calendar = Calendar.getInstance(timeZone)
        val grouped = linkedMapOf<Int, Pair<Long, MutableList<TripOfferSample>>>()
        for (offer in dated) {
            calendar.timeInMillis = offer.timestampMillis
            val year = calendar.get(Calendar.YEAR)
            val month = calendar.get(Calendar.MONTH) + 1
            val day = calendar.get(Calendar.DAY_OF_MONTH)
            val key = year * 10000 + month * 100 + day
            calendar.set(Calendar.HOUR_OF_DAY, 0)
            calendar.set(Calendar.MINUTE, 0)
            calendar.set(Calendar.SECOND, 0)
            calendar.set(Calendar.MILLISECOND, 0)
            val start = calendar.timeInMillis
            val bucket = grouped.getOrPut(key) { start to ArrayList() }
            bucket.second.add(offer)
        }
        val result = grouped.entries
            .sortedByDescending { it.value.first }
            .map { (key, pair) ->
                OfferDayGroup(dayKey = key, dayStartMillis = pair.first, offers = sortBestFirst(pair.second))
            }
            .toMutableList()
        if (undated.isNotEmpty()) {
            result.add(OfferDayGroup(dayKey = 0, dayStartMillis = null, offers = sortBestFirst(undated)))
        }
        return result
    }

    fun formatDayHeader(dayStartMillis: Long?, locale: Locale = Locale("es", "EC")): String {
        if (dayStartMillis == null) return "Sin fecha"
        val formatter = SimpleDateFormat("EEEE d MMM", locale)
        val label = formatter.format(Date(dayStartMillis)).replaceFirstChar { it.titlecase(locale) }
        return label
    }

    fun formatTime(timestampMillis: Long): String {
        if (timestampMillis <= 0L) return "--:--"
        return SimpleDateFormat("HH:mm", Locale.US).format(Date(timestampMillis))
    }
}
