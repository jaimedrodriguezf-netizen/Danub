package com.uberprofit.calculator.data.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/**
 * Narrow persistence seam for the driver account session (spec S2/S5, T2).
 *
 * A later Android adapter implements this on top of app-private, encrypted
 * storage (for example `EncryptedSharedPreferences` or an encrypted file); the
 * controller itself never touches the file system, never logs the tokens and
 * never persists them anywhere else.
 *
 * Dispatcher contract: the controller calls [load], [save], [invalidate] and [clear] on the
 * coroutine context it is already using (its state mutex is held across the
 * call so the write commits atomically with the state transition) and never
 * hops to `Dispatchers.IO` for them. An adapter that does file, keystore or
 * `EncryptedSharedPreferences` work must therefore switch to IO itself (for
 * example `withContext(Dispatchers.IO) { ... }`) and must report success only
 * once the credential is durably written, invalidated or removed.
 *
 * Implementations are called one at a time and must report failures as a
 * failed [Result] instead of throwing where possible.
 */
interface DriverHistorySessionStore {
    /**
     * Last persisted session, or `null` when none was stored or it was invalidated
     * by [invalidate].
     */
    suspend fun load(): Result<DriverHistorySession?>

    /**
     * Replaces the persisted session and drops any restore invalidation as one
     * atomic durable transition.
     */
    suspend fun save(session: DriverHistorySession): Result<Unit>

    /**
     * Durably invalidates restore: after success [load] reports `null` until the
     * next successful [save], even if the credential bytes cannot be removed, so it
     * must be a durable tombstone rather than a best-effort deletion.
     */
    suspend fun invalidate(): Result<Unit>

    /** Removes the persisted session. Reporting success means it is gone. */
    suspend fun clear(): Result<Unit>
}

/**
 * Non-secret account identity captured while signed in.
 *
 * This is what a capture needs: the endpoint that issued the session and the
 * owner the server will attribute the row to. It stays usable when the access
 * token has expired or a refresh failed offline, and it never contains tokens,
 * so it is safe to persist beside a queued capture and to log.
 */
data class DriverHistoryOwner(
    val endpoint: String,
    val userId: String,
    val email: String?
) {
    override fun toString(): String =
        "DriverHistoryOwner(endpoint=$endpoint, userId=$userId, email=$email)"
}

/** Redacted account/session status. Never carries tokens or passwords. */
data class DriverHistorySessionState(
    val owner: DriverHistoryOwner?,
    val accessExpired: Boolean,
    val lastFailure: String? = null
) {
    val isSignedIn: Boolean get() = owner != null
}

/** Session control refused or discarded an attempt; [reason] is stable for callers. */
class DriverHistorySessionException(
    val reason: Reason,
    message: String,
    cause: Throwable? = null
) : IllegalStateException(message, cause) {

    enum class Reason {
        /** No account is signed in (never signed in, or deliberately signed out). */
        NOT_SIGNED_IN,

        /** A sign-in or refresh finished after the account was signed out. */
        SUPERSEDED,

        /** A refresh returned a session that belongs to another account or project. */
        OWNER_MISMATCH
    }
}

/**
 * Account/session controller for private driver history (spec S2/S5, T2).
 *
 * Responsibilities:
 *  * Wraps existing email/password sign-in and registration from
 *    [DriverHistoryClient]; a registration that requires e-mail confirmation
 *    assigns no owner.
 *  * Keeps exactly one account's session and mirrors it into a
 *    [DriverHistorySessionStore], so the established endpoint and owner are
 *    available for captures even when the access token expired or the network
 *    is gone ([captureOwner]).
 *  * Serves uploads and exports a refresh-aware session
 *    ([authenticatedSession]): a live token is returned as is, an expired one is
 *    refreshed and must stay bound to the same endpoint and owner, otherwise it
 *    is rejected instead of mixing accounts.
 *  * A deliberate [signOut] ends ownership for new captures immediately and
 *    clears the persisted credentials, so guests and later accounts can never
 *    inherit the previous owner. Any sign-in or refresh response that lands
 *    after that sign-out is discarded, so it cannot repopulate the session.
 *  * Failures are explicit: transport or persistence problems are reported as
 *    failed [Result]s, never as a signed-in state.
 *  * No credentials are logged, returned in status/owner snapshots or embedded
 *    in error messages; the stored [DriverHistorySession] redacts itself.
 */
class DriverHistorySessionController(
    private val client: DriverHistoryClient,
    private val store: DriverHistorySessionStore,
    private val nowEpochSeconds: () -> Long = { System.currentTimeMillis() / 1_000L }
) {

    private data class Held(
        val generation: Long = 0L,
        val session: DriverHistorySession? = null,
        val lastFailure: String? = null,
        /** A deliberate sign-out that could not clear storage must not restore. */
        val restoreSealed: Boolean = false
    )

    /** Serialises every state transition incl. the store write it commits with. */
    private val mutex = Mutex()

    @Volatile
    private var held = Held()

    /** Current redacted account status; safe to show, log or persist. */
    fun state(): DriverHistorySessionState {
        val snapshot = held
        val session = snapshot.session
        return DriverHistorySessionState(
            owner = session?.toOwner(),
            accessExpired = session != null && session.isExpired(nowEpochSeconds()),
            lastFailure = snapshot.lastFailure
        )
    }

    /**
     * Endpoint/owner a new capture must be attributed to, or `null` when nobody
     * is signed in. Valid offline and after the access token expired, because it
     * is the identity established at sign-in, not a live credential.
     */
    fun captureOwner(): DriverHistoryOwner? = held.session?.toOwner()

    /** Loads the persisted session (app restart) without requiring a network. */
    suspend fun restore(): Result<DriverHistorySessionState> = mutex.withLock {
        val current = held
        if (current.session != null) return@withLock Result.success(state())
        if (current.restoreSealed) return@withLock Result.success(state())

        val loaded = storeCall("load") { store.load() }
        val persisted = loaded.getOrElse { error ->
            held = held.copy(lastFailure = "Driver session could not be restored")
            return@withLock Result.failure(
                IOException("Driver session could not be restored", error)
            )
        } ?: return@withLock Result.success(state())

        if (held.generation != current.generation) {
            return@withLock Result.failure(
                DriverHistorySessionException(
                    DriverHistorySessionException.Reason.SUPERSEDED,
                    "Driver session restore completed after sign-out"
                )
            )
        }
        held = held.copy(session = persisted, lastFailure = null)
        Result.success(state())
    }

    /** Signs in with e-mail/password and commits the account as the capture owner. */
    suspend fun signIn(email: String, password: String): Result<DriverHistorySessionState> {
        val generation = startAttempt()
        val attempt = try {
            client.signInWithPassword(email.trim(), password, nowEpochSeconds())
        } catch (cancelled: CancellationException) {
            throw cancelled
        }
        val session = attempt.getOrElse { error ->
            recordFailure(generation, "Sign-in failed")
            return Result.failure(error)
        }
        return commit(generation, session)
    }

    /**
     * Registers an account. A project with e-mail confirmation enabled returns
     * [DriverHistoryRegistration.ConfirmationPending], which assigns no owner and
     * leaves the signed-out state untouched.
     */
    suspend fun register(email: String, password: String): Result<DriverHistoryRegistration> {
        val generation = startAttempt()
        val attempt = try {
            client.registerAccount(email.trim(), password, nowEpochSeconds())
        } catch (cancelled: CancellationException) {
            throw cancelled
        }
        val registration = attempt.getOrElse { error ->
            recordFailure(generation, "Sign-up failed")
            return Result.failure(error)
        }
        return when (registration) {
            is DriverHistoryRegistration.ConfirmationPending -> Result.success(registration)
            is DriverHistoryRegistration.SignedIn -> commit(generation, registration.session)
                .map { registration }
        }
    }

    /**
     * Deliberate sign-out: ownership for new captures ends immediately, then the
     * store durably invalidates restore before best-effort credential cleanup, and
     * any in-flight sign-in/refresh is discarded. When no durable write succeeds
     * the sign-out fails instead of claiming a durable sign-out.
     */
    suspend fun signOut(): Result<DriverHistorySessionState> = mutex.withLock {
        held = Held(generation = held.generation + 1, restoreSealed = true)
        val invalidated = storeCall("invalidate") { store.invalidate() }
        val cleared = storeCall("clear") { store.clear() }
        if (invalidated.isFailure && cleared.isFailure) {
            held = held.copy(lastFailure = "Driver session could not be durably invalidated")
            return@withLock Result.failure(
                IOException("Driver session could not be durably invalidated", invalidated.exceptionOrNull())
            )
        }
        held = held.copy(
            lastFailure = if (cleared.isFailure) "Driver session credentials could not be removed" else null
        )
        Result.success(state())
    }

    /**
     * Session for uploads and exports. Returns the live session unchanged, or
     * refreshes an expired one and keeps the exact established owner; an expired
     * session whose refresh fails stays available for captures via [captureOwner].
     *
     * The snapshot is re-validated after the clock read, so a sign-out (or an
     * account switch) that completes while the snapshot is being aged out can
     * never hand an upload the previous owner's token.
     */
    suspend fun authenticatedSession(): Result<DriverHistorySession> {
        val start = mutex.withLock { held }
        val current = start.session ?: return notSignedIn()
        val now = nowEpochSeconds()

        // Same generation/identity rule as the refresh slow path: the account we
        // started with must still be the account that owns the session.
        val bound = mutex.withLock { revalidate(start.generation, current) }
            .getOrElse { error -> return Result.failure(error) }

        if (!bound.isExpired(now)) return Result.success(bound)

        val refresh = try {
            client.refreshSession(bound, now)
        } catch (cancelled: CancellationException) {
            throw cancelled
        }
        val refreshed = refresh.getOrElse { error -> return Result.failure(error) }

        return mutex.withLock {
            if (held.generation != start.generation) {
                return@withLock Result.failure(
                    DriverHistorySessionException(
                        DriverHistorySessionException.Reason.SUPERSEDED,
                        "Driver session refresh completed after sign-out"
                    )
                )
            }
            val established = held.session ?: return@withLock notSignedIn()
            if (refreshed.endpoint != established.endpoint || refreshed.userId != established.userId) {
                return@withLock Result.failure(
                    DriverHistorySessionException(
                        DriverHistorySessionException.Reason.OWNER_MISMATCH,
                        "Refreshed session does not belong to the established driver account"
                    )
                )
            }
            val saved = storeCall("save") { store.save(refreshed) }
            if (saved.isFailure) {
                // The rotated session keeps working in this process, but a
                // credential that is not durable is never reported as success.
                held = held.copy(session = refreshed, lastFailure = "Driver session could not be stored")
                return@withLock Result.failure(
                    IOException("Driver session could not be stored", saved.exceptionOrNull())
                )
            }
            held = held.copy(session = refreshed, lastFailure = null)
            Result.success(refreshed)
        }
    }

    /**
     * Starts a new interactive attempt: the bumped generation is its identity, so
     * an older overlap can neither commit an account nor overwrite status.
     */
    private suspend fun startAttempt(): Long = mutex.withLock {
        held = held.copy(generation = held.generation + 1)
        held.generation
    }

    /** Records a non-secret failure status only while this attempt is still current. */
    private suspend fun recordFailure(generation: Long, status: String) {
        mutex.withLock {
            if (held.generation == generation) held = held.copy(lastFailure = status)
        }
    }

    /** Persists [session] as the one account, unless a newer sign-in or sign-out superseded it. */
    private suspend fun commit(
        generation: Long,
        session: DriverHistorySession
    ): Result<DriverHistorySessionState> = mutex.withLock {
        if (held.generation != generation) {
            return@withLock Result.failure(
                DriverHistorySessionException(
                    DriverHistorySessionException.Reason.SUPERSEDED,
                    "Driver sign-in finished after a newer sign-in or sign-out"
                )
            )
        }
        val saved = storeCall("save") { store.save(session) }
        if (saved.isFailure) {
            held = held.copy(lastFailure = "Driver session could not be stored")
            return@withLock Result.failure(
                IOException("Driver session could not be stored", saved.exceptionOrNull())
            )
        }
        held = Held(generation = generation, session = session)
        Result.success(state())
    }

    /**
     * Binds [snapshot] to the account that currently holds the session, or fails
     * when a sign-out or an account switch completed meanwhile. Call under [mutex].
     */
    private fun revalidate(
        generation: Long,
        snapshot: DriverHistorySession
    ): Result<DriverHistorySession> {
        if (held.generation != generation) {
            return Result.failure(
                DriverHistorySessionException(
                    DriverHistorySessionException.Reason.SUPERSEDED,
                    "Driver session was signed out while an upload was being prepared"
                )
            )
        }
        val established = held.session ?: return notSignedIn()
        if (established.endpoint != snapshot.endpoint || established.userId != snapshot.userId) {
            return Result.failure(
                DriverHistorySessionException(
                    DriverHistorySessionException.Reason.OWNER_MISMATCH,
                    "Driver session no longer belongs to the account that prepared the upload"
                )
            )
        }
        return Result.success(established)
    }

    private fun notSignedIn(): Result<DriverHistorySession> = Result.failure(
        DriverHistorySessionException(
            DriverHistorySessionException.Reason.NOT_SIGNED_IN,
            "No driver account is signed in"
        )
    )

    private suspend fun <T> storeCall(label: String, block: suspend () -> Result<T>): Result<T> =
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(IOException("Driver session store could not $label", error))
        }

    private fun DriverHistorySession.toOwner(): DriverHistoryOwner =
        DriverHistoryOwner(endpoint = endpoint, userId = userId, email = email)
}
