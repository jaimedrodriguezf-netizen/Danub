package com.uberprofit.calculator.data.remote

import com.uberprofit.calculator.domain.analytics.CompletedTripSample
import com.uberprofit.calculator.domain.analytics.TripOfferSample
import java.util.Calendar
import java.util.TimeZone

sealed interface AnalyticsHistoryResult {
    data class Loaded(
        val offers: List<TripOfferSample>,
        val completedTrips: List<CompletedTripSample>
    ) : AnalyticsHistoryResult

    data object SignedOut : AnalyticsHistoryResult

    data class Failure(val reason: String) : AnalyticsHistoryResult
}

/**
 * Loads analytics inputs from the driver-owned private history when an account is signed in.
 * It fails explicitly on any read/ownership error so the dashboard never renders a partial
 * sample as if it were complete.
 */
class AnalyticsHistoryLoader(
    private val client: DriverHistoryClient,
    private val sessions: DriverHistorySessionController
) {
    suspend fun load(
        offerLimit: Int = DEFAULT_MAX_ROWS,
        completedLimit: Int = DEFAULT_MAX_ROWS
    ): AnalyticsHistoryResult {
        if (!sessions.state().isSignedIn) return AnalyticsHistoryResult.SignedOut
        val session = sessions.authenticatedSession().getOrElse { failure ->
            return AnalyticsHistoryResult.Failure(failure.message ?: "No se pudo autenticar la sesión")
        }
        val offers = loadAllOffers(session, offerLimit).getOrElse { failure ->
            return AnalyticsHistoryResult.Failure(failure.message ?: "No se pudieron leer las ofertas")
        }
        val completed = loadAllCompletedTrips(session, completedLimit).getOrElse { failure ->
            return AnalyticsHistoryResult.Failure(failure.message ?: "No se pudieron leer los viajes completados")
        }
        return AnalyticsHistoryResult.Loaded(
            offers = offers.map { row ->
                TripOfferSample(
                    fare = row.fare ?: 0.0,
                    pickupDistanceKm = row.pickupDistanceKm ?: 0.0,
                    pickupDurationMin = row.pickupDurationMin ?: 0,
                    tripDistanceKm = row.tripDistanceKm ?: 0.0,
                    tripDurationMin = row.tripDurationMin ?: 0,
                    totalDistanceKm = row.totalDistanceKm ?: 0.0,
                    totalDurationMin = row.totalDurationMin ?: 0,
                    rawText = row.rawText,
                    category = row.category,
                    timestampMillis = row.timestamp ?: parseEpochMillis(row.createdAt)
                )
            },
            completedTrips = completed.map { row ->
                CompletedTripSample(
                    id = row.id,
                    estimatedPay = row.estimatedPay ?: 0.0,
                    actualPay = row.actualPay ?: 0.0,
                    estimatedDistanceKm = row.estimatedDistanceKm ?: 0.0,
                    estimatedDurationMin = row.estimatedDurationMin ?: 0,
                    actualDurationMin = row.actualDurationMin ?: 0,
                    profitCategory = row.profitCategory,
                    rawText = row.offerRawText,
                    completedAtMillis = parseEpochMillis(row.completedAt).takeIf { it > 0L }
                        ?: parseEpochMillis(row.startedAt)
                )
            }
        )
    }

    /** Counts the signed-in driver's trips completed on the current local day, or null when unavailable. */
    suspend fun countCompletedOnLocalDay(
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Int? {
        if (!sessions.state().isSignedIn) return null
        val session = sessions.authenticatedSession().getOrNull() ?: return null
        val rows = client.fetchRecentCompletedTrips(session, 200).getOrNull() ?: return null
        val calendar = Calendar.getInstance(timeZone)
        calendar.timeInMillis = nowMillis
        calendar.set(Calendar.HOUR_OF_DAY, 0)
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        val dayStart = calendar.timeInMillis
        calendar.add(Calendar.DAY_OF_YEAR, 1)
        val dayEnd = calendar.timeInMillis
        return rows.count { row ->
            val completedAt = parseEpochMillis(row.completedAt).takeIf { it > 0L }
                ?: parseEpochMillis(row.startedAt)
            completedAt in dayStart until dayEnd
        }
    }

    private suspend fun loadAllOffers(
        session: DriverHistorySession,
        maxRows: Int
    ): Result<List<DriverOfferRow>> = loadAll(
        maxRows = maxRows,
        fetchPage = { afterId ->
            client.fetchOffers(session, DriverHistoryClient.DEFAULT_PAGE_SIZE, afterId, null).mapCatching { page ->
                if (page.rows.any { it.ownerId != session.userId }) {
                    throw IllegalStateException("Supabase driver_offers returned a row owned by another account")
                }
                page
            }
        }
    )

    private suspend fun loadAllCompletedTrips(
        session: DriverHistorySession,
        maxRows: Int
    ): Result<List<DriverCompletedTripRow>> = loadAll(
        maxRows = maxRows,
        fetchPage = { afterId ->
            client.fetchCompletedTrips(session, DriverHistoryClient.DEFAULT_PAGE_SIZE, afterId, null).mapCatching { page ->
                if (page.rows.any { it.ownerId != session.userId }) {
                    throw IllegalStateException("Supabase driver_completed_trips returned a row owned by another account")
                }
                page
            }
        }
    )

    private suspend fun <T> loadAll(
        maxRows: Int,
        fetchPage: suspend (String?) -> Result<DriverHistoryPage<T>>
    ): Result<List<T>> {
        val all = ArrayList<T>()
        val seenCursors = HashSet<String>()
        var afterId: String? = null
        while (all.size < maxRows) {
            val page = fetchPage(afterId).getOrElse { return Result.failure(it) }
            all.addAll(page.rows)
            val next = page.nextCursor ?: break
            if (!seenCursors.add(next)) {
                return Result.failure(IllegalStateException("Analytics pagination cursor did not advance"))
            }
            afterId = next
        }
        return Result.success(if (all.size > maxRows) all.subList(0, maxRows) else all)
    }

    private fun parseEpochMillis(iso: String?): Long {
        if (iso.isNullOrBlank()) return 0L
        val normalized = iso.trim().replace(' ', 'T')
        val withOffset = if (Regex(""".*[+-]\d{2}$""").matches(normalized)) "$normalized:00" else normalized
        return runCatching { java.time.OffsetDateTime.parse(withOffset).toInstant().toEpochMilli() }
            .recoverCatching { java.time.Instant.parse(normalized).toEpochMilli() }
            .getOrDefault(0L)
    }

    private companion object {
        const val DEFAULT_MAX_ROWS = 10_000
    }
}
