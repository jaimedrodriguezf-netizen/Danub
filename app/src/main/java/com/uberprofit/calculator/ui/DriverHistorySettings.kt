package com.uberprofit.calculator.ui

import com.uberprofit.calculator.data.export.DriverHistoryDownload
import com.uberprofit.calculator.data.remote.DriverHistoryRegistration
import com.uberprofit.calculator.data.remote.DriverHistorySessionController
import com.uberprofit.calculator.data.remote.DriverHistorySessionException
import com.uberprofit.calculator.data.remote.DriverHistorySessionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex

/**
 * Account status the Ajustes card shows (spec S2/S4, task T3).
 *
 * It only carries non-secret identity and the token-expiry flag; the visible copy lives in
 * `strings.xml`, so the card stays translatable and this seam stays free of Android types.
 */
data class DriverHistoryAccountStatus(
    val signedIn: Boolean = false,
    val email: String? = null,
    val accessExpired: Boolean = false
)

/** Outcome of a registration the card has to distinguish for the driver. */
sealed interface DriverHistorySignUp {
    /** The project returned a live session: the driver is signed in. */
    data object SignedIn : DriverHistorySignUp

    /** The project requires e-mail confirmation first; no owner exists yet. */
    data object ConfirmationPending : DriverHistorySignUp
}

/** Why an account action was refused or failed. Stable for the card's copy mapping. */
class DriverHistoryAccountException(
    val reason: Reason,
    message: String,
    cause: Throwable? = null
) : Exception(message, cause) {

    enum class Reason {
        /** The e-mail or password field is empty; nothing was sent. */
        MISSING_CREDENTIALS,

        /** Another account action already runs. */
        BUSY,

        /** The project rejected or could not complete the sign-in. */
        SIGN_IN_FAILED,

        /** The project rejected or could not complete the registration. */
        SIGN_UP_FAILED,

        /** The sign-out could not be completed durably. */
        SIGN_OUT_FAILED,

        /** The persisted session could not be loaded. */
        RESTORE_FAILED
    }
}

/**
 * In-app account controls handed to the Ajustes card by the application.
 *
 * [settings] performs the e-mail/password actions and [download] is the private XLSX download;
 * both use the process runtime's single session controller and private transport.
 */
data class DriverHistoryServices(
    val settings: DriverHistorySettings,
    val download: DriverHistoryDownload
)

/**
 * Account/session seam for the in-app Ajustes card (spec S1-S4, task T3).
 *
 * Wraps the existing [DriverHistorySessionController] so the Activity only handles UI state:
 * sign-in, registration (including "confirmation pending"), sign-out and status all go through
 * this one place, and a successful sign-in kicks the runtime's drain for the account that just
 * signed in. No new auth transport, endpoint or client is introduced.
 *
 * Properties:
 *  * At most one account action runs at a time; an overlapping call is refused with
 *    [DriverHistoryAccountException.Reason.BUSY] instead of starting a second attempt.
 *  * Empty credentials are refused locally, so no request is made for an obviously incomplete
 *    form.
 *  * A registration that still needs e-mail confirmation assigns no account and kicks no drain.
 *  * Failed actions are reported as failed results with a stable reason, never as a signed-in
 *    state, and a failed sign-out is never reported as a completed sign-out.
 *  * Passwords are only passed through to the session controller; they are never stored in the
 *    status, in an exception message or in any field of this class.
 *  * Cancellation propagates untouched instead of being turned into a failure.
 */
class DriverHistorySettings(
    private val sessions: DriverHistorySessionController,
    /** Runtime kick for the account that just signed in, normally `DriverHistoryRuntime::requestDrain`. */
    private val onSignedIn: () -> Unit = {}
) {

    /** Serialises the interactive actions so two taps cannot race the session. */
    private val operation = Mutex()

    /** Redacted status for the card; safe to render at any time. */
    fun status(): DriverHistoryAccountStatus = sessions.state().toCardStatus()

    /** True while [status] still reports a signed-in account. */
    fun isSignedIn(): Boolean = status().signedIn

    /** Loads the persisted session for the card (app restart); idempotent while signed in. */
    suspend fun restore(): Result<DriverHistoryAccountStatus> = withOperation {
        sessions.restore().fold(
            onSuccess = { statusResult() },
            onFailure = { error -> Result.failure(accountFailure(DriverHistoryAccountException.Reason.RESTORE_FAILED, "restore", error)) }
        )
    }

    /** Signs in with e-mail/password and reports the new status. */
    suspend fun signIn(email: String, password: String): Result<DriverHistoryAccountStatus> {
        val normalized = email.trim()
        if (normalized.isEmpty() || password.isEmpty()) {
            return Result.failure(missingCredentials())
        }
        return withOperation {
            sessions.signIn(normalized, password).fold(
                onSuccess = {
                    onSignedIn()
                    statusResult()
                },
                onFailure = { error -> Result.failure(accountFailure(DriverHistoryAccountException.Reason.SIGN_IN_FAILED, "sign-in", error)) }
            )
        }
    }

    /**
     * Registers an account. A project with e-mail confirmation enabled reports
     * [DriverHistorySignUp.ConfirmationPending] and leaves the card signed out.
     */
    suspend fun register(email: String, password: String): Result<DriverHistorySignUp> {
        val normalized = email.trim()
        if (normalized.isEmpty() || password.isEmpty()) {
            return Result.failure(missingCredentials())
        }
        return withOperation {
            sessions.register(normalized, password).fold(
                onSuccess = { registration ->
                    when (registration) {
                        is DriverHistoryRegistration.ConfirmationPending ->
                            Result.success(DriverHistorySignUp.ConfirmationPending)
                        is DriverHistoryRegistration.SignedIn -> {
                            onSignedIn()
                            Result.success(DriverHistorySignUp.SignedIn)
                        }
                    }
                },
                onFailure = { error -> Result.failure(accountFailure(DriverHistoryAccountException.Reason.SIGN_UP_FAILED, "sign-up", error)) }
            )
        }
    }

    /** Deliberate sign-out: ends ownership for new captures and reports the signed-out status. */
    suspend fun signOut(): Result<DriverHistoryAccountStatus> = withOperation {
        sessions.signOut().fold(
            onSuccess = { statusResult() },
            onFailure = { error -> Result.failure(accountFailure(DriverHistoryAccountException.Reason.SIGN_OUT_FAILED, "sign-out", error)) }
        )
    }

    /**
     * Runs [block] only while no other action holds the card and always releases it. The status is
     * re-read after the action instead of being cached, so it can never show a stale account.
     */
    private suspend fun <T> withOperation(block: suspend () -> Result<T>): Result<T> {
        if (!operation.tryLock()) {
            return Result.failure(
                DriverHistoryAccountException(
                    DriverHistoryAccountException.Reason.BUSY,
                    "Another driver account action is already running"
                )
            )
        }
        return try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } finally {
            operation.unlock()
        }
    }

    private fun statusResult(): Result<DriverHistoryAccountStatus> = Result.success(status())

    private fun missingCredentials() = DriverHistoryAccountException(
        DriverHistoryAccountException.Reason.MISSING_CREDENTIALS,
        "An e-mail and a password are required"
    )

    /**
     * Technical, non-secret failure detail. A superseded or mismatched session means the account
     * changed under the action; either way the card reports the failed action itself.
     */
    private fun accountFailure(
        reason: DriverHistoryAccountException.Reason,
        action: String,
        error: Throwable
    ): DriverHistoryAccountException {
        val message = if (error is DriverHistorySessionException) {
            "Driver $action was refused: ${error.reason}"
        } else {
            "Driver $action failed"
        }
        return DriverHistoryAccountException(reason, message, error)
    }

    private fun DriverHistorySessionState.toCardStatus(): DriverHistoryAccountStatus =
        DriverHistoryAccountStatus(
            signedIn = owner != null,
            email = owner?.email,
            accessExpired = accessExpired
        )
}
