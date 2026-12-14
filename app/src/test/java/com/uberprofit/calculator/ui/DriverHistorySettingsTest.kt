package com.uberprofit.calculator.ui

import com.uberprofit.calculator.data.remote.DriverHistoryClient
import com.uberprofit.calculator.data.remote.DriverHistorySession
import com.uberprofit.calculator.data.remote.DriverHistorySessionController
import com.uberprofit.calculator.data.remote.DriverHistorySessionStore
import com.uberprofit.calculator.data.remote.SupabaseConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Deterministic, network-free tests for the Ajustes account card seam (spec S2/S4, task T3).
 *
 * The card controller is pure Kotlin: it is driven here through its public API on top of the real
 * session controller with an in-process auth transport and an in-memory session store, so no
 * socket, device or production project is involved. Copy for the UI lives in `strings.xml`.
 */
class DriverHistorySettingsTest {

    private val transport = FakeAuthTransport()
    private val store = FakeSessionStore()
    private var nowEpochSeconds = 1_000L

    private val client: DriverHistoryClient by lazy {
        DriverHistoryClient(
            SupabaseConfig(supabaseUrl = PROJECT_URL, supabaseAnonKey = ANON_KEY),
            OkHttpClient.Builder().addInterceptor(transport.interceptor).build()
        )
    }

    private val sessions: DriverHistorySessionController by lazy {
        DriverHistorySessionController(client, store) { nowEpochSeconds }
    }

    private val drainKicks = AtomicInteger()

    private fun settings() = DriverHistorySettings(sessions, onSignedIn = { drainKicks.incrementAndGet() })

    // ------------------------------------------------------------------
    // Sign in
    // ------------------------------------------------------------------

    @Test
    fun `sign in stores the account, reports it and kicks one drain for that account`() = runBlocking {
        val settings = settings()

        val status = settings.signIn(EMAIL, PASSWORD).getOrElse { throw AssertionError(it) }

        assertTrue(status.signedIn)
        assertEquals(EMAIL, status.email)
        assertFalse(status.accessExpired)
        assertEquals("a successful sign-in drains the new account's queue", 1, drainKicks.get())
        assertFalse("the status must never echo the password", status.toString().contains(PASSWORD))
        assertFalse(
            "the persisted session must never echo the password",
            store.persistedSession()!!.toString().contains(PASSWORD)
        )
    }

    @Test
    fun `a registration that still needs e-mail confirmation does not sign in nor drain`() = runBlocking {
        transport.registrationNeedsConfirmation = true
        val settings = settings()

        val result = settings.register(EMAIL, PASSWORD)

        assertEquals(DriverHistorySignUp.ConfirmationPending, result.getOrThrow())
        assertFalse(settings.status().signedIn)
        assertEquals("a pending confirmation has no account to drain", 0, drainKicks.get())
    }

    @Test
    fun `a registration that returns a live session signs in and drains once`() = runBlocking {
        val settings = settings()

        val result = settings.register(EMAIL, PASSWORD)

        assertEquals(DriverHistorySignUp.SignedIn, result.getOrThrow())
        assertTrue(settings.status().signedIn)
        assertEquals(1, drainKicks.get())
    }

    @Test
    fun `blank credentials are refused without any network request`() = runBlocking {
        val settings = settings()

        val result = settings.signIn("   ", "")

        assertEquals(
            DriverHistoryAccountException.Reason.MISSING_CREDENTIALS,
            (result.exceptionOrNull() as DriverHistoryAccountException).reason
        )
        assertEquals(0, transport.requests.get())
        assertFalse(settings.status().signedIn)
        assertEquals(0, drainKicks.get())
    }

    @Test
    fun `a rejected sign in stays signed out and reports a failed attempt`() = runBlocking {
        transport.statusCode = 400
        val settings = settings()

        val result = settings.signIn(EMAIL, PASSWORD)

        assertEquals(
            DriverHistoryAccountException.Reason.SIGN_IN_FAILED,
            (result.exceptionOrNull() as DriverHistoryAccountException).reason
        )
        assertFalse(settings.status().signedIn)
        assertEquals(0, drainKicks.get())
    }

    @Test
    fun `an expired session is reported so the card can announce the renewal`() = runBlocking {
        val settings = settings()
        settings.signIn(EMAIL, PASSWORD).getOrThrow()

        nowEpochSeconds += 7_200L

        val status = settings.status()
        assertTrue(status.signedIn)
        assertTrue("the card must be able to tell the driver the session will renew", status.accessExpired)
    }

    @Test
    fun `overlapping account actions are refused instead of running twice`() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        transport.beforeReply = {
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
        }
        val settings = settings()

        val first = async(Dispatchers.IO) { settings.signIn(EMAIL, PASSWORD) }
        assertTrue("the first sign-in never reached the transport", entered.await(5, TimeUnit.SECONDS))
        val second = settings.signIn(EMAIL, PASSWORD)
        release.countDown()

        assertEquals(
            DriverHistoryAccountException.Reason.BUSY,
            (second.exceptionOrNull() as DriverHistoryAccountException).reason
        )
        assertNull(first.await().exceptionOrNull())
        assertEquals("only one sign-in may reach the transport", 1, transport.requests.get())
        assertEquals(1, drainKicks.get())
    }

    // ------------------------------------------------------------------
    // Sign out / restore
    // ------------------------------------------------------------------

    @Test
    fun `sign out ends the session and reports the signed out status`() = runBlocking {
        val settings = settings()
        settings.signIn(EMAIL, PASSWORD).getOrThrow()

        val status = settings.signOut().getOrElse { throw AssertionError(it) }

        assertFalse(status.signedIn)
        assertNull(status.email)
        assertFalse(settings.status().signedIn)
    }

    @Test
    fun `sign out failure is reported honestly instead of claiming the session ended`() = runBlocking {
        val settings = settings()
        settings.signIn(EMAIL, PASSWORD).getOrThrow()
        store.invalidateFailure = IllegalStateException("keystore locked")
        store.clearFailure = IllegalStateException("keystore locked")

        val result = settings.signOut()

        assertEquals(
            DriverHistoryAccountException.Reason.SIGN_OUT_FAILED,
            (result.exceptionOrNull() as DriverHistoryAccountException).reason
        )
    }

    @Test
    fun `restore reports the persisted account without a drain kick`() = runBlocking {
        store.persisted = session(userId = "user-1", email = EMAIL)
        val settings = settings()

        val status = settings.restore().getOrElse { throw AssertionError(it) }

        assertTrue(status.signedIn)
        assertEquals(EMAIL, status.email)
        assertEquals("restoring an existing session is not a new sign-in", 0, drainKicks.get())
    }

    @Test
    fun `restore reports a store failure instead of inventing a session`() = runBlocking {
        store.loadFailure = IllegalStateException("corrupted store")
        val settings = settings()

        val result = settings.restore()

        assertEquals(
            DriverHistoryAccountException.Reason.RESTORE_FAILED,
            (result.exceptionOrNull() as DriverHistoryAccountException).reason
        )
        assertFalse(settings.status().signedIn)
    }

    // ------------------------------------------------------------------
    // fakes
    // ------------------------------------------------------------------

    private fun session(userId: String, email: String) = DriverHistorySession(
        endpoint = PROJECT_URL,
        userId = userId,
        email = email,
        accessToken = ACCESS_TOKEN,
        refreshToken = "refresh-token",
        expiresAtEpochSeconds = nowEpochSeconds + 3_600L
    )

    private class FakeSessionStore : DriverHistorySessionStore {
        var persisted: DriverHistorySession? = null
        var loadFailure: Exception? = null
        var saveFailure: Exception? = null
        var invalidateFailure: Exception? = null
        var clearFailure: Exception? = null
        private var invalidated = false

        fun persistedSession(): DriverHistorySession? = persisted

        override suspend fun load(): Result<DriverHistorySession?> {
            loadFailure?.let { return Result.failure(it) }
            return Result.success(if (invalidated) null else persisted)
        }

        override suspend fun save(session: DriverHistorySession): Result<Unit> {
            saveFailure?.let { return Result.failure(it) }
            persisted = session
            invalidated = false
            return Result.success(Unit)
        }

        override suspend fun invalidate(): Result<Unit> {
            invalidateFailure?.let { return Result.failure(it) }
            invalidated = true
            return Result.success(Unit)
        }

        override suspend fun clear(): Result<Unit> {
            clearFailure?.let { return Result.failure(it) }
            persisted = null
            return Result.success(Unit)
        }
    }

    private class FakeAuthTransport {
        @Volatile var requests = AtomicInteger()
        @Volatile var statusCode = 200
        @Volatile var registrationNeedsConfirmation = false
        @Volatile var beforeReply: () -> Unit = {}

        val interceptor = Interceptor { chain ->
            val request = chain.request()
            requests.incrementAndGet()
            beforeReply()
            val body = when {
                request.url.encodedPath.endsWith("/auth/v1/signup") && registrationNeedsConfirmation ->
                    "{\"id\":\"user-1\",\"email\":\"$EMAIL\"}"
                else -> sessionJson()
            }
            respond(request, body, statusCode)
        }

        private fun sessionJson(): String = """
            {
              "access_token":"$ACCESS_TOKEN",
              "refresh_token":"refresh-token",
              "token_type":"bearer",
              "expires_in":3600,
              "user":{"id":"user-1","email":"$EMAIL"}
            }
        """.trimIndent()

        private fun respond(request: Request, body: String, code: Int): Response =
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code == 200) "OK" else "Error")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
    }

    private companion object {
        const val PROJECT_URL = "https://project.supabase.co"
        const val ANON_KEY = "anon-key"
        const val EMAIL = "driver@example.com"
        const val PASSWORD = "super-secret-pw"
        const val ACCESS_TOKEN = "secret-access-token"
    }
}
