package com.uberprofit.calculator.data.remote

import kotlinx.coroutines.sync.Mutex

/**
 * Why the sync refused a capture or a drain. Stable for callers and tests.
 */
class DriverHistorySyncException(
    val reason: Reason,
    message: String,
    cause: Throwable? = null
) : IllegalStateException(message, cause) {

    enum class Reason {
        /** Nobody is signed in, so no capture owner exists and no queue may be uploaded. */
        NOT_SIGNED_IN,

        /** The active account or project no longer matches the capture partition. */
        OWNER_MISMATCH
    }
}

/** Outcome of one [DriverHistorySync.drain] pass. */
sealed interface DriverHistoryDrainResult {
    /**
     * The pass finished without a transport or queue failure. [uploaded] captures
     * were acknowledged, [pending] remain queued for a later pass.
     */
    data class Completed(
        val endpoint: String,
        val ownerId: String,
        val uploaded: Int,
        val pending: Int
    ) : DriverHistoryDrainResult

    /** Another drain already owns this capture partition; nothing was read or sent. */
    data class AlreadyRunning(
        val endpoint: String,
        val ownerId: String
    ) : DriverHistoryDrainResult
}

/**
 * Capture-to-upload seam for private driver history (spec S2/S5, T2).
 *
 * This is the only place that joins the account/session controller
 * ([DriverHistorySessionController]), the durable owner-partitioned queue
 * ([DriverHistoryCaptureQueue]) and the private transport ([DriverHistoryClient]).
 * It deliberately contains no Android lifecycle, scheduling or UI wiring: the
 * caller captures an event when it happens and invokes [drain] on capture
 * completion, reconnect, resume or a later retry.
 *
 * Safety properties:
 *  * A capture takes one explicit [DriverHistorySessionController.captureOwner]
 *    snapshot and writes the event into that exact `(endpoint, ownerId)` partition
 *    before it returns. Captures therefore survive offline, expiry and process
 *    death, and a later sign-in or account switch never reassigns them.
 *  * A guest has no capture owner, so [captureOffer] and [captureCompletedTrip]
 *    fail with [DriverHistorySyncException.Reason.NOT_SIGNED_IN] and write nothing.
 *  * The caller supplies the already-issued stable `clientEventId`; this class
 *    never generates or rewrites an event identity.
 *  * [drain] only reads and uploads the currently active account's partition. It
 *    obtains an owner-bound session with
 *    [DriverHistorySessionController.authenticatedSession] (never the legacy
 *    public client) and rechecks the active owner plus session endpoint/owner
 *    before every successive record, stopping instead of sending another
 *    account's history.
 *  * A capture is acknowledged individually only after its private write
 *    succeeded (including the server's idempotent duplicate-ignore success).
 *    Unsent records stay queued after offline, expiry, deauthentication, queue or
 *    transport failures, so the next pass retries them.
 *  * A queue read failure (for example a corrupted record) is reported as a
 *    failed [Result], never as "nothing pending". A pass with no pending records
 *    is an explicit [DriverHistoryDrainResult.Completed] with zero counts.
 *  * [drain] is single-flight per `(endpoint, ownerId)` partition: an overlapping
 *    call returns [DriverHistoryDrainResult.AlreadyRunning] without touching the
 *    queue, so one capture can never be written or acknowledged twice.
 *
 * All queue operations are blocking file I/O, so call these methods off the main
 * thread; the network calls inside [drain] already use the client's IO context.
 */
class DriverHistorySync(
    private val sessions: DriverHistorySessionController,
    private val queue: DriverHistoryCaptureQueue,
    private val client: DriverHistoryClient
) {

    /** Guards [partitionLocks]; keyed by the immutable capture partition. */
    private val partitionLocksGuard = Any()
    private val partitionLocks = HashMap<Pair<String, String>, Mutex>()

    /**
     * Durably queues one offer for the account signed in right now, before any
     * upload is attempted. [write] already carries the caller-issued stable
     * `clientEventId`; re-queueing that id is an idempotent no-op.
     */
    suspend fun captureOffer(write: DriverOfferWrite): Result<DriverHistoryCaptureRecord> =
        capture(DriverHistoryCaptureEvent.Offer(write))

    /** Completed-trip counterpart of [captureOffer]. */
    suspend fun captureCompletedTrip(write: DriverCompletedTripWrite): Result<DriverHistoryCaptureRecord> =
        capture(DriverHistoryCaptureEvent.CompletedTrip(write))

    /**
     * Uploads the active account's queued captures, oldest first across both
     * kinds, acknowledging each one right after its own successful private write.
     *
     * Stops at the first failure and leaves every unacknowledged record queued.
     * Returns [DriverHistoryDrainResult.AlreadyRunning] when an overlapping drain
     * already owns this partition.
     */
    suspend fun drain(): Result<DriverHistoryDrainResult> {
        val owner = sessions.captureOwner()
            ?: return Result.failure(
                DriverHistorySyncException(
                    DriverHistorySyncException.Reason.NOT_SIGNED_IN,
                    "No driver account is signed in; queued history cannot be uploaded"
                )
            )

        val lock = lockFor(owner.endpoint, owner.userId)
        if (!lock.tryLock()) {
            return Result.success(DriverHistoryDrainResult.AlreadyRunning(owner.endpoint, owner.userId))
        }
        return try {
            drainPartition(owner)
        } finally {
            lock.unlock()
        }
    }

    private suspend fun capture(
        event: DriverHistoryCaptureEvent
    ): Result<DriverHistoryCaptureRecord> {
        val owner = sessions.captureOwner()
            ?: return Result.failure(
                DriverHistorySyncException(
                    DriverHistorySyncException.Reason.NOT_SIGNED_IN,
                    "No driver account is signed in; a guest capture is not queued"
                )
            )
        return queue.enqueue(owner.endpoint, owner.userId, event)
    }

    private suspend fun drainPartition(owner: DriverHistoryOwner): Result<DriverHistoryDrainResult> {
        val records = ArrayList<DriverHistoryCaptureRecord>()
        DriverHistoryCaptureKind.values().forEach { kind ->
            val pending = queue.pending(owner.endpoint, owner.userId, kind)
                .getOrElse { error -> return Result.failure(error) }
            records += pending
        }
        records.sortWith(
            compareBy(
                { record: DriverHistoryCaptureRecord -> record.queuedAtEpochMillis },
                { record -> record.clientEventId },
                { record -> record.kind.name }
            )
        )

        var uploaded = 0
        records.forEach { record ->
            // The active account and the exact capture partition must still agree
            // before every successive record, so an account switch mid-drain can
            // never send a record into someone else's history.
            val active = sessions.captureOwner()
                ?: return Result.failure(
                    DriverHistorySyncException(
                        DriverHistorySyncException.Reason.NOT_SIGNED_IN,
                        "Driver signed out while queued history was being uploaded"
                    )
                )
            if (active.endpoint != record.endpoint || active.userId != record.ownerId) {
                return Result.failure(
                    DriverHistorySyncException(
                        DriverHistorySyncException.Reason.OWNER_MISMATCH,
                        "The active driver account no longer owns the queued capture partition"
                    )
                )
            }
            val session = sessions.authenticatedSession()
                .getOrElse { error -> return Result.failure(error) }
            if (session.endpoint != record.endpoint || session.userId != record.ownerId) {
                return Result.failure(
                    DriverHistorySyncException(
                        DriverHistorySyncException.Reason.OWNER_MISMATCH,
                        "The authenticated session no longer owns the queued capture partition"
                    )
                )
            }

            val written = when (val event = record.event) {
                is DriverHistoryCaptureEvent.Offer -> client.recordOffer(session, event.write)
                is DriverHistoryCaptureEvent.CompletedTrip -> client.recordCompletedTrip(session, event.write)
            }
            written.getOrElse { error -> return Result.failure(error) }

            queue.acknowledge(record).getOrElse { error -> return Result.failure(error) }
            uploaded++
        }

        // Report the durable remainder. A failed read here is an explicit failure,
        // never a successful "nothing pending".
        var remaining = 0
        DriverHistoryCaptureKind.values().forEach { kind ->
            val pending = queue.pending(owner.endpoint, owner.userId, kind)
                .getOrElse { error -> return Result.failure(error) }
            remaining += pending.size
        }
        return Result.success(
            DriverHistoryDrainResult.Completed(
                endpoint = owner.endpoint,
                ownerId = owner.userId,
                uploaded = uploaded,
                pending = remaining
            )
        )
    }

    private fun lockFor(endpoint: String, ownerId: String): Mutex =
        synchronized(partitionLocksGuard) {
            partitionLocks.getOrPut(endpoint to ownerId) { Mutex() }
        }
}
