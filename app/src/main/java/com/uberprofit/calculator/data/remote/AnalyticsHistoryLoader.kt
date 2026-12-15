package com.uberprofit.calculator.data.remote

import com.uberprofit.calculator.domain.analytics.CompletedTripSample
import com.uberprofit.calculator.domain.analytics.TripOfferSample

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
        offerLimit: Int = 250,
        completedLimit: Int = 100
    ): AnalyticsHistoryResult {
        if (!sessions.state().isSignedIn) return AnalyticsHistoryResult.SignedOut
        val session = sessions.authenticatedSession().getOrElse { failure ->
            return AnalyticsHistoryResult.Failure(failure.message ?: "No se pudo autenticar la sesión")
        }
        val offersRes = client.fetchRecentOffers(session, offerLimit)
        val offers = offersRes.getOrElse { failure ->
            return AnalyticsHistoryResult.Failure(failure.message ?: "No se pudieron leer las ofertas")
        }
        val completedRes = client.fetchRecentCompletedTrips(session, completedLimit)
        val completed = completedRes.getOrElse { failure ->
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
                    category = row.category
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
                    rawText = row.offerRawText
                )
            }
        )
    }
}
