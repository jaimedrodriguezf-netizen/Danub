package com.uberprofit.calculator.data.remote

import com.uberprofit.calculator.domain.CompletedTripRecord
import com.uberprofit.calculator.domain.TripEvaluation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * Exclusive destination of one completed trip (spec S2/S5 cutover).
 *
 * The two destinations never combine: a completion is written to the private
 * owner partition *or* to the pre-existing public analytics path, never both.
 */
sealed interface DriverHistoryTripRoute {

    /** Owner-bound private history: only the pinned owner's queue may receive it. */
    data class Private(val origin: DriverHistoryCaptureOrigin) : DriverHistoryTripRoute

    /** Genuinely legacy/guest completion: the pre-existing public analytics write. */
    data object LegacyPublic : DriverHistoryTripRoute
}

/**
 * Android-facing runtime for private driver history (spec S2/S5, task T2).
 *
 * It is deliberately free of Android imports so it can be driven from plain JVM
 * tests: the app glue ([com.uberprofit.calculator.UberProfitApplication]) supplies
 * the process scope, the Android session store, the Supabase client and the
 * connectivity/resume signals, and installs exactly one instance in
 * [DriverHistoryRuntimeHolder].
 *
 * Responsibilities:
 *  * [initialize] restores the persisted driver session exactly once per process,
 *    so captures remain attributable while offline or expired after a restart.
 *  * [onOfferPublished] / [onTripCompleted] are the two capture entry points used
 *    by the OCR service and by the accessibility service. The origin owner is
 *    snapshotted synchronously on the caller's thread and pinned through completion
 *    by [DriverHistoryCaptureBinding], so a late-running write or an account switch
 *    can never re-attribute a capture. One visible card is only ever published once,
 *    even when both services report it (see [onOfferPublished]).
 *  * [claimCompletedTrip] is the single cutover decision for a completed trip: a
 *    completion bound to a private origin goes *exclusively* to that owner's
 *    queue, and only a genuinely legacy/guest completion keeps the pre-existing
 *    public analytics path. The decision is made once, synchronously, before any
 *    work is dispatched, and it cannot be downgraded later by the current
 *    account, by an asynchronous enqueue outcome or by a repeated callback.
 *  * Every persisted capture kicks one drain pass, so the queue does not wait for
 *    the next app start to upload.
 *  * [requestDrain] is the resume / reconnected / retry kick. A pass that reports
 *    [DriverHistoryDrainResult.AlreadyRunning] is retried, so captures queued while
 *    another pass owned the partition are not stranded; the retry is bounded and
 *    anything left stays durably queued for the next kick.
 *  * [sessions] is the narrow seam for the later in-app account/export screen. No
 *    account UI is wired here.
 *
 * Safety properties:
 *  * A guest (nobody signed in) captures nothing, drains nothing and never falls
 *    back to the legacy public history.
 *  * A completion with a private origin is never also written to the legacy public
 *    `completed_trips` table, and a completion without one is never written to a
 *    private partition: the two destinations are exclusive.
 *  * A deliberate sign-out ends ownership for *new* captures: the next published
 *    card pins "nobody" and its trip is dropped. A flow that was already opened
 *    keeps its origin until that one trip completes, because dropping it would
 *    lose an in-flight capture and the record can only ever be written into that
 *    origin's private partition.
 *  * Failures are reported through [reportFailure] as fixed, non-secret strings and
 *    never propagate into the caller (an OCR frame must not crash the app). Queued
 *    records are never deleted by a failure path.
 *  * No token, e-mail or owner id is logged or included in an error message.
 */
class DriverHistoryRuntime(
    /** Account/session seam for a later in-app account and export screen. */
    val sessions: DriverHistorySessionController,
    queue: DriverHistoryCaptureQueue,
    private val scope: CoroutineScope,
    private val drain: suspend () -> Result<DriverHistoryDrainResult>,
    private val ioContext: CoroutineDispatcher = Dispatchers.IO,
    appVersion: String? = null,
    deviceInfo: String? = null,
    private val drainRetryDelayMillis: Long = 250L,
    private val drainMaxAttempts: Int = 3,
    private val nowEpochMillis: () -> Long = { System.currentTimeMillis() },
    private val newClientEventId: () -> String = { UUID.randomUUID().toString() },
    private val client: DriverHistoryClient? = null,
    private val reportFailure: (String) -> Unit = {}
) {

    private val capture = DriverHistoryCaptureBinding(
        sessions = sessions,
        queue = queue,
        appVersion = appVersion,
        deviceInfo = deviceInfo,
        nowEpochMillis = nowEpochMillis,
        newClientEventId = newClientEventId
    )

    /** Serialises the one-shot restore so two callers cannot both load the store. */
    private val initialization = Mutex()

    @Volatile
    private var initialized = false

    /** Guards [claimedTrip] so two completion callbacks cannot decide twice. */
    private val claimLock = Any()

    @Volatile
    private var claimedTrip: ClaimedTrip? = null

    /**
     * Guards [publishedOfferKey] so the OCR path and the accessibility path cannot both open the
     * flow for one visible card. Never held while [claimLock] is held by anyone else, because
     * [claim] takes [publicationLock] only after it owns [claimLock].
     */
    private val publicationLock = Any()

    /** Identity of the card that opened the flow, cleared when a completion consumes it. */
    private var publishedOfferKey: String? = null

    /**
     * The card that currently holds the flow, compared with the stabilizer's OCR tolerance so the
     * two extraction paths cannot turn one visible card into two publications.
     */
    private var publishedOffer: TripEvaluation? = null

    /** When [publishedOffer] was first reported, used to bound the cross-path duplicate window. */
    private var publishedOfferAtMillis = 0L

    /**
     * Restores the persisted driver session once per process. A failed restore does
     * not seal the runtime: a later call retries, and until then captures simply
     * report "not signed in" instead of inventing an owner.
     */
    suspend fun initialize(): Result<DriverHistorySessionState> = initialization.withLock {
        if (initialized) return@withLock Result.success(sessions.state())
        val restored = sessions.restore()
        if (restored.isSuccess) initialized = true
        restored
    }

    /**
     * Captures a newly published offer card.
     *
     * [isUpgrade] is the `StabilizationResult.Publish.isUpgrade` flag: an upgrade is
     * the same card gaining OCR detail, so it must not create a second capture or
     * replace the pinned origin. Returns `null` when nothing was captured (upgrade
     * frame, a card that already opened the flow, guest or no runtime work needed),
     * otherwise the background write job.
     */
    fun onOfferPublished(evaluation: TripEvaluation, isUpgrade: Boolean): Job? {
        if (isUpgrade) return null
        // Both the OCR path and the accessibility path publish every card they see, and both
        // see the same screen. Only the first report of one card may open - and therefore pin -
        // the flow: a second report would re-pin the owner after an account switch and write the
        // same offer twice.
        if (!beginPublication(evaluation)) {
            // A deliberate sign-out still ends ownership for the card that is already in flight,
            // so its trip is dropped instead of inheriting the previous owner's partition.
            if (sessions.captureOwner() == null) capture.beginNewOfferFlow()
            return null
        }
        val origin = capture.beginNewOfferFlow() ?: return null
        return captureJob("offer") { capture.captureOffer(evaluation, origin) }
    }

    /**
     * Claims the destination of one completed trip, exactly once and synchronously.
     *
     * The claim happens before anything is dispatched, so nothing that happens
     * afterwards can re-decide it: not an account switch, not an offline or expired
     * session, not a failed private write. Repeated callbacks for the same trip keep
     * the same private route (and its event identity) instead of dropping to the
     * public path, so a completion is captured at most once and never downgraded.
     */
    fun claimCompletedTrip(record: CompletedTripRecord): DriverHistoryTripRoute =
        claim(record)?.let { DriverHistoryTripRoute.Private(it.origin) }
            ?: DriverHistoryTripRoute.LegacyPublic

    /**
     * Captures the completed trip into the origin owner pinned when its offer was
     * published, then clears the pin; returns the private write job.
     *
     * When the trip carries no private origin, the pre-existing legacy public write
     * ([legacyPublic]) is invoked instead and `null` is returned. Exactly one of the
     * two destinations runs; [legacyPublic] is never a fallback for a failed private
     * capture.
     */
    fun onTripCompleted(record: CompletedTripRecord, legacyPublic: () -> Unit): Job? {
        val claim = claim(record)
        if (claim == null) {
            legacyPublic()
            return null
        }
        return captureJob("completed trip") {
            capture.captureCompletedTrip(record, claim.origin, claim.clientEventId)
        }
    }

    /**
     * Updates the driver rating on a private completed trip row. Returns `false` when the
     * current account is not signed in or no private row matched (the caller may then try the
     * legacy public RPC or keep the rating queued for retry).
     */
    /** Saves the signed-in driver's daily shift into the owner-scoped private table. */
    suspend fun saveDriverShift(write: DriverShiftWrite): Result<Unit> {
        val historyClient = client ?: return Result.failure(IllegalStateException("Private history is unavailable"))
        val session = sessions.authenticatedSession().getOrElse { return Result.failure(it) }
        return historyClient.upsertDriverShift(session, write)
    }

    suspend fun rateCompletedTrip(
        startedAtIso: String,
        completedAtIso: String,
        rating: Int,
        reason: String?,
        comment: String?,
        paymentMatch: String,
        actualPay: Double? = null
    ): Result<Boolean> {
        val historyClient = client ?: return Result.success(false)
        val session = sessions.authenticatedSession().getOrNull() ?: return Result.success(false)
        return historyClient.rateCompletedTrip(
            session = session,
            startedAtIso = startedAtIso,
            completedAtIso = completedAtIso,
            rating = rating,
            reason = reason,
            comment = comment,
            paymentMatch = paymentMatch,
            actualPay = actualPay
        )
    }

    /** Loads the signed-in owner's analytics inputs; returns [AnalyticsHistoryResult.SignedOut] when no client/session exists. */
    suspend fun loadAnalyticsHistory(
        offerLimit: Int = 10_000,
        completedLimit: Int = 10_000
    ): AnalyticsHistoryResult {
        val historyClient = client ?: return AnalyticsHistoryResult.SignedOut
        return AnalyticsHistoryLoader(historyClient, sessions).load(offerLimit, completedLimit)
    }

    suspend fun countTodayCompletedTrips(
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Int? {
        val historyClient = client ?: return null
        return AnalyticsHistoryLoader(historyClient, sessions).countCompletedOnLocalDay(nowMillis, timeZone)
    }

    /** Resume / reconnected / retry kick; never blocks the caller. */
    fun requestDrain(): Job = scope.launch(ioContext) { drainAndReport() }

    /**
     * Runs one logical drain pass, retrying while another pass owns the partition.
     * Returns the last observed result; a bounded [DriverHistoryDrainResult.AlreadyRunning]
     * outcome leaves every record queued for the next kick.
     */
    suspend fun drainNow(): Result<DriverHistoryDrainResult> {
        var attempt = 1
        while (true) {
            val result = drain()
            val outcome = result.getOrNull()
            if (outcome !is DriverHistoryDrainResult.AlreadyRunning) return result
            if (attempt >= drainMaxAttempts) return result
            attempt++
            if (drainRetryDelayMillis > 0L) delay(drainRetryDelayMillis)
        }
    }

    private fun captureJob(
        label: String,
        write: () -> Result<DriverHistoryCaptureRecord>
    ): Job = scope.launch(ioContext) {
        val captured = try {
            write()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            reportFailure("driver history $label capture failed")
            return@launch
        }
        if (captured.isFailure) {
            reportFailure("driver history $label capture failed")
            return@launch
        }
        // The capture is durable now, so a drain started here can never miss it.
        drainAndReport()
    }

    private suspend fun drainAndReport() {
        val result = drainNow()
        val error = result.exceptionOrNull() ?: return
        if (isExpectedSignedOut(error)) return
        reportFailure("driver history upload failed")
    }

    private fun isExpectedSignedOut(error: Throwable): Boolean = when (error) {
        is DriverHistorySyncException -> error.reason == DriverHistorySyncException.Reason.NOT_SIGNED_IN
        is DriverHistorySessionException -> error.reason == DriverHistorySessionException.Reason.NOT_SIGNED_IN
        else -> false
    }

    /**
     * Consumes the pinned origin for this trip, or repeats the previous private
     * claim when the same trip completes again. `null` means "no private origin":
     * the caller must use the pre-existing public path.
     */
    private fun claim(record: CompletedTripRecord): ClaimedTrip? = synchronized(claimLock) {
        val key = tripKey(record)
        // The flow this card opened is consumed, so a later card with the same numbers is a
        // genuinely new offer and must be able to open (and pin) a new flow.
        endPublication()
        val origin = capture.completeTripFlow()
        if (origin != null) {
            return ClaimedTrip(
                tripKey = key,
                origin = origin,
                clientEventId = newClientEventId()
            ).also { claimedTrip = it }
        }
        // A repeated callback for the same trip stays on the private route with the
        // same event identity, so it can never create a second row or a public copy.
        claimedTrip?.takeIf { it.tripKey == key }
    }

    /**
     * Records [evaluation] as the card holding the flow; returns `false` when that very card
     * already holds one, so a duplicate report can neither re-pin the owner nor capture it twice.
     *
     * The identity is the card's own printed numbers, not its raw text: the OCR path and the
     * accessibility path extract different text for the same screen, so only the fare and the
     * metrics are comparable across both. A card whose flow bound no owner (a guest publication
     * captured nothing) holds nothing, so a later signed-in report of it can still bind and capture.
     */
    private fun beginPublication(evaluation: TripEvaluation): Boolean = synchronized(publicationLock) {
        val key = publicationKey(evaluation)
        val sameCard = publishedOffer?.let { sameVisibleCard(it, evaluation) } ?: false
        val justReported = nowEpochMillis() - publishedOfferAtMillis <= CROSS_PATH_DUPLICATE_WINDOW_MS
        val alreadyHoldingFlow = capture.pinnedOrigin != null &&
            justReported && (key == publishedOfferKey || sameCard)
        if (!alreadyHoldingFlow) {
            publishedOfferKey = key
            publishedOffer = evaluation
            publishedOfferAtMillis = nowEpochMillis()
        }
        !alreadyHoldingFlow
    }

    /**
     * Whether two readings describe the same visible card, using the same OCR tolerances the
     * stabilizer applies, so a one-cent or one-tenth-of-a-kilometre difference between the OCR and
     * the accessibility path cannot turn one card into two captures.
     */
    private fun sameVisibleCard(a: TripEvaluation, b: TripEvaluation): Boolean {
        val payDiff = kotlin.math.abs(a.offer.pay - b.offer.pay)
        val distDiff = kotlin.math.abs(a.offer.totalDistanceKm - b.offer.totalDistanceKm)
        val durDiff = kotlin.math.abs(a.offer.totalDurationMinutes - b.offer.totalDurationMinutes)
        val payClose = payDiff < 0.25 || (a.offer.pay > 0.0 && payDiff / a.offer.pay < 0.15)
        val distClose = distDiff < 0.8 || (a.offer.totalDistanceKm > 0.0 && distDiff / a.offer.totalDistanceKm < 0.20)
        return payClose && (distClose || durDiff <= 3)
    }

    /** Ends the current publication segment once its flow is consumed by a completion. */
    private fun endPublication() {
        synchronized(publicationLock) {
            publishedOfferKey = null
            publishedOffer = null
        }
    }

    /**
     * Identity of one visible offer card, rounded to the precision the card prints: a fare read as
     * 12.50 by one path and 12.5 by the other, or a distance read 9.6 / 9.61, is the same card.
     */
    private fun publicationKey(evaluation: TripEvaluation): String = String.format(
        Locale.US,
        "%.2f|%.1f|%d",
        evaluation.offer.pay,
        evaluation.offer.totalDistanceKm,
        evaluation.offer.totalDurationMinutes
    )

    /** Stable identity of one completed trip: its own start and completion instants. */
    private fun tripKey(record: CompletedTripRecord): String =
        "${record.startedAt}:${record.completedAt}"

    private class ClaimedTrip(
        val tripKey: String,
        val origin: DriverHistoryCaptureOrigin,
        val clientEventId: String
    )
}

/**
 * How long after the first report of a card a second report may still be the same card seen by
 * the other extraction path. Kept at the stabilizer's own "still the same card on screen" gap so
 * two genuinely different offers a few seconds apart are never merged by the OCR tolerance.
 */
private const val CROSS_PATH_DUPLICATE_WINDOW_MS = 2_500L

/**
 * Process-wide access point for the one [DriverHistoryRuntime].
 *
 * The app installs it from `Application.onCreate`; the OCR service reads it when an
 * offer is published or a trip completes. A missing runtime (construction failed,
 * for example an unreadable configuration) makes every capture a no-op instead of
 * crashing the OCR pipeline.
 */
object DriverHistoryRuntimeHolder {

    @Volatile
    private var installed: DriverHistoryRuntime? = null

    /** Installs [runtime]; returns `false` when a runtime is already installed. */
    fun install(runtime: DriverHistoryRuntime): Boolean = synchronized(this) {
        if (installed != null) return false
        installed = runtime
        true
    }

    /** The installed runtime, or `null` before install or after a failed install. */
    fun current(): DriverHistoryRuntime? = installed
}
