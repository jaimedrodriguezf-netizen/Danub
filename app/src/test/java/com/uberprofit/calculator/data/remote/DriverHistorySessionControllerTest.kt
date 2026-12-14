package com.uberprofit.calculator.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Behaviour tests for the account/session controller (spec S2, S5; task T2).
 *
 * Everything is driven through the public controller API on top of the real
 * [DriverHistoryClient] and an in-process [Interceptor], so no socket is ever
 * opened. Time comes from a fake clock and credentials live in a fake
 * [DriverHistorySessionStore]; the store is the only seam a later Android
 * app-private adapter has to implement.
 */
class DriverHistorySessionControllerTest {

    private val transport = FakeTransport()
    private val store = FakeSessionStore()

    private var nowEpochSeconds = 1_000L

    private fun client(projectUrl: String = PROJECT_URL) = DriverHistoryClient(
        SupabaseConfig(supabaseUrl = projectUrl, supabaseAnonKey = ANON_KEY),
        OkHttpClient.Builder().addInterceptor(transport.interceptor).build()
    )

    private fun controller(
        projectUrl: String = PROJECT_URL,
        clock: () -> Long = { nowEpochSeconds }
    ) = DriverHistorySessionController(client(projectUrl), store, clock)

    private fun sessionJson(
        access: String = ACCESS_TOKEN,
        refresh: String = REFRESH_TOKEN,
        userId: String = "user-1",
        email: String = "driver@example.com",
        expiresIn: Long = 3_600L
    ) = """
        {
          "access_token":"$access",
          "refresh_token":"$refresh",
          "token_type":"bearer",
          "expires_in":$expiresIn,
          "user":{"id":"$userId","email":"$email"}
        }
    """.trimIndent()

    /** Fails when any credential material shows up in a status, owner or error value. */
    private fun assertNoCredentials(vararg values: Any?) {
        values.forEach { value ->
            val text = value?.toString().orEmpty()
            listOf(ACCESS_TOKEN, REFRESH_TOKEN, ROTATED_ACCESS_TOKEN, ROTATED_REFRESH_TOKEN, PASSWORD)
                .forEach { secret ->
                    assertFalse("credential leaked into `$text`", text.contains(secret))
                }
        }
    }

    private fun signIn(controller: DriverHistorySessionController) = runBlocking {
        controller.signIn(EMAIL, PASSWORD)
    }

    // ---------------------------------------------------------------
    // Sign-in, registration and the capture owner snapshot
    // ---------------------------------------------------------------

    @Test
    fun `sign in persists the account and exposes its endpoint bound owner`() = runBlocking {
        transport.reply = { FakeTransport.Reply(200, sessionJson()) }
        val controller = controller()

        val state = controller.signIn(EMAIL, PASSWORD).getOrThrow()

        assertEquals(DriverHistoryOwner(PROJECT_URL, "user-1", "driver@example.com"), state.owner)
        assertTrue(state.isSignedIn)
        assertFalse(state.accessExpired)
        assertNull(state.lastFailure)
        assertEquals(ACCESS_TOKEN, store.persisted?.accessToken)
        assertEquals(REFRESH_TOKEN, store.persisted?.refreshToken)
        assertEquals(DriverHistoryOwner(PROJECT_URL, "user-1", "driver@example.com"), controller.captureOwner())
        assertNoCredentials(state, state.owner, controller.captureOwner(), store.persisted)
    }

    @Test
    fun `sign in transport failure never reports success or a capture owner`() = runBlocking {
        transport.reply = {
            FakeTransport.Reply(
                401,
                """{"error":"invalid_grant","access_token":"$ACCESS_TOKEN","refresh_token":"$REFRESH_TOKEN"}"""
            )
        }
        val controller = controller()

        val failure = controller.signIn(EMAIL, PASSWORD).exceptionOrNull()

        assertTrue(failure is IOException)
        assertNull(controller.captureOwner())
        assertFalse(controller.state().isSignedIn)
        assertNull(store.persisted)
        assertNoCredentials(failure?.message, controller.state(), controller.state().lastFailure)
    }

    @Test
    fun `persistence failure never reports a signed in session`() = runBlocking {
        transport.reply = { FakeTransport.Reply(200, sessionJson()) }
        store.saveFailure = IOException("keystore unavailable")
        val controller = controller()

        val failure = controller.signIn(EMAIL, PASSWORD).exceptionOrNull()

        assertTrue(failure is IOException)
        assertFalse(controller.state().isSignedIn)
        assertNull(controller.captureOwner())
        assertNull(store.persisted)
        assertNoCredentials(failure?.message, controller.state())
    }

    @Test
    fun `registration awaiting confirmation assigns no owner`() = runBlocking {
        transport.reply = {
            FakeTransport.Reply(
                200,
                """{"id":"user-1","email":"$EMAIL","confirmation_sent_at":"2026-12-04T09:30:00.000Z"}"""
            )
        }
        val controller = controller()

        val pending = controller.register(EMAIL, PASSWORD).getOrThrow()

        assertTrue(pending is DriverHistoryRegistration.ConfirmationPending)
        assertEquals(EMAIL, (pending as DriverHistoryRegistration.ConfirmationPending).email)
        assertNull(controller.captureOwner())
        assertFalse(controller.state().isSignedIn)
        assertEquals(0, store.saves)
        assertNull(store.persisted)
    }

    @Test
    fun `registration that signs in immediately binds the new owner`() = runBlocking {
        transport.reply = { FakeTransport.Reply(200, sessionJson()) }
        val controller = controller()

        val signedIn = controller.register(EMAIL, PASSWORD).getOrThrow()

        val session = (signedIn as DriverHistoryRegistration.SignedIn).session
        assertEquals("user-1", session.userId)
        assertEquals("user-1", controller.captureOwner()?.userId)
        assertEquals(PROJECT_URL, controller.captureOwner()?.endpoint)
        assertEquals(1, store.saves)
        assertEquals(ACCESS_TOKEN, store.persisted?.accessToken)
    }

    // ---------------------------------------------------------------
    // Offline / expiry: capture keeps the owner, uploads need a refresh
    // ---------------------------------------------------------------

    @Test
    fun `expired session keeps the capture owner while uploads fail offline`() = runBlocking {
        transport.reply = { FakeTransport.Reply(200, sessionJson(expiresIn = 60)) }
        val controller = controller()
        controller.signIn(EMAIL, PASSWORD).getOrThrow()

        nowEpochSeconds = 60_000L
        transport.reply = { throw IOException("offline") }

        val failure = controller.authenticatedSession().exceptionOrNull()

        assertTrue(failure is IOException)
        assertTrue(controller.state().accessExpired)
        assertEquals(DriverHistoryOwner(PROJECT_URL, "user-1", "driver@example.com"), controller.captureOwner())
        assertNoCredentials(failure?.message, controller.state(), controller.captureOwner())

        // The established owner must also survive a process restart.
        val restored = controller()
        restored.restore().getOrThrow()

        assertEquals(DriverHistoryOwner(PROJECT_URL, "user-1", "driver@example.com"), restored.captureOwner())
        assertTrue(restored.state().accessExpired)
    }

    @Test
    fun `fresh session is served to uploads without a refresh call`() = runBlocking {
        transport.reply = { FakeTransport.Reply(200, sessionJson(expiresIn = 3_600)) }
        val controller = controller()
        controller.signIn(EMAIL, PASSWORD).getOrThrow()
        val requestsAfterSignIn = transport.recorded.size

        val session = controller.authenticatedSession().getOrThrow()

        assertEquals(ACCESS_TOKEN, session.accessToken)
        assertEquals(PROJECT_URL, session.endpoint)
        assertEquals(requestsAfterSignIn, transport.recorded.size)
    }

    @Test
    fun `expired session is refreshed for the exact same owner`() = runBlocking {
        transport.reply = { FakeTransport.Reply(200, sessionJson(expiresIn = 60)) }
        val controller = controller()
        controller.signIn(EMAIL, PASSWORD).getOrThrow()

        nowEpochSeconds = 5_000L
        transport.reply = { record ->
            when (record.url.queryParameter("grant_type")) {
                "refresh_token" -> FakeTransport.Reply(
                    200,
                    sessionJson(
                        access = ROTATED_ACCESS_TOKEN,
                        refresh = ROTATED_REFRESH_TOKEN,
                        expiresIn = 3_600
                    )
                )

                else -> FakeTransport.Reply(400, """{"error":"unexpected_grant"}""")
            }
        }

        val refreshed = controller.authenticatedSession().getOrThrow()

        val refreshRequest = transport.recorded.last()
        assertEquals("refresh_token", refreshRequest.url.queryParameter("grant_type"))
        assertTrue(refreshRequest.body.contains(REFRESH_TOKEN))
        assertEquals(ROTATED_ACCESS_TOKEN, refreshed.accessToken)
        assertEquals(ROTATED_REFRESH_TOKEN, refreshed.refreshToken)
        assertEquals("user-1", refreshed.userId)
        assertEquals("driver@example.com", refreshed.email)
        assertEquals(PROJECT_URL, refreshed.endpoint)
        assertEquals(5_000L + 3_600L, refreshed.expiresAtEpochSeconds)
        assertEquals("user-1", controller.captureOwner()?.userId)
        assertEquals("driver@example.com", controller.captureOwner()?.email)
        assertEquals(ROTATED_ACCESS_TOKEN, store.persisted?.accessToken)
        assertEquals(ROTATED_REFRESH_TOKEN, store.persisted?.refreshToken)
        assertNoCredentials(controller.state(), controller.captureOwner())
    }

    @Test
    fun `refresh response for another account is rejected without mixing owners`() = runBlocking {
        transport.reply = { FakeTransport.Reply(200, sessionJson(expiresIn = 60)) }
        val controller = controller()
        controller.signIn(EMAIL, PASSWORD).getOrThrow()

        nowEpochSeconds = 5_000L
        transport.reply = {
            FakeTransport.Reply(
                200,
                sessionJson(
                    access = ROTATED_ACCESS_TOKEN,
                    refresh = ROTATED_REFRESH_TOKEN,
                    userId = "user-2",
                    email = "other@example.com"
                )
            )
        }

        val failure = controller.authenticatedSession().exceptionOrNull()

        assertTrue(failure is DriverHistorySessionException)
        assertEquals(
            DriverHistorySessionException.Reason.OWNER_MISMATCH,
            (failure as DriverHistorySessionException).reason
        )
        assertEquals(DriverHistoryOwner(PROJECT_URL, "user-1", "driver@example.com"), controller.captureOwner())
        assertEquals(REFRESH_TOKEN, store.persisted?.refreshToken)
        assertNotEquals(ROTATED_REFRESH_TOKEN, store.persisted?.refreshToken)
        assertNoCredentials(failure.message, controller.state(), controller.captureOwner())
    }

    // ---------------------------------------------------------------
    // Deliberate sign-out and account hand-off
    // ---------------------------------------------------------------

    @Test
    fun `sign out ends capture ownership and clears persisted credentials`() = runBlocking {
        transport.reply = { FakeTransport.Reply(200, sessionJson()) }
        val controller = controller()
        val previousOwner = controller.signIn(EMAIL, PASSWORD).getOrThrow().owner

        val signedOut = controller.signOut().getOrThrow()

        assertNull(signedOut.owner)
        assertFalse(signedOut.isSignedIn)
        assertNull(controller.captureOwner())
        assertNull(store.persisted)
        assertEquals(1, store.clears)

        // A guest session can neither capture into nor upload the old account.
        val guest = controller()
        guest.restore().getOrThrow()
        assertNull(guest.captureOwner())
        val uploadsAfterSignOut = transport.recorded.size
        assertTrue(guest.authenticatedSession().exceptionOrNull() is DriverHistorySessionException)
        assertEquals(uploadsAfterSignOut, transport.recorded.size)

        // The next account becomes the only owner; the earlier owner is never reused.
        transport.reply = {
            FakeTransport.Reply(
                200,
                sessionJson(
                    access = ROTATED_ACCESS_TOKEN,
                    refresh = ROTATED_REFRESH_TOKEN,
                    userId = "user-2",
                    email = "other@example.com"
                )
            )
        }
        val nextOwner = controller.signIn("other@example.com", PASSWORD).getOrThrow().owner

        assertEquals("user-2", nextOwner?.userId)
        assertNotEquals(previousOwner, nextOwner)
        assertEquals("user-2", controller.captureOwner()?.userId)
        assertNoCredentials(signedOut, controller.state(), controller.captureOwner())
    }

    @Test
    fun `sign out that cannot clear credentials still ends ownership and never restores it`() = runBlocking {
        transport.reply = { FakeTransport.Reply(200, sessionJson()) }
        store.clearFailure = IOException("keystore unavailable")
        val controller = controller()
        controller.signIn(EMAIL, PASSWORD).getOrThrow()

        controller.signOut().getOrThrow()

        assertNull(controller.captureOwner())
        assertFalse(controller.state().isSignedIn)
        assertTrue("cleanup was not attempted", store.clears == 1)
        assertTrue("the credential bytes are expected to survive the failed cleanup", store.persisted != null)
        assertEquals(1, store.invalidations)
        assertTrue("restore must be durably invalidated", store.invalidated)

        // The durable invalidation holds for a fresh controller, not only in this process.
        val restarted = controller()
        restarted.restore().getOrThrow()
        assertNull(restarted.captureOwner())
        assertFalse(restarted.state().isSignedIn)
        assertNoCredentials(restarted.state(), restarted.captureOwner())
    }

    @Test
    fun `sign out fails instead of claiming durability when invalidation and cleanup both fail`() = runBlocking {
        transport.reply = { FakeTransport.Reply(200, sessionJson()) }
        store.clearFailure = IOException("keystore unavailable")
        store.invalidateFailure = IOException("keystore unavailable")
        val controller = controller()
        controller.signIn(EMAIL, PASSWORD).getOrThrow()

        val failure = controller.signOut().exceptionOrNull()

        assertTrue(failure is IOException)
        assertNull(controller.captureOwner())
        assertFalse(controller.state().isSignedIn)
        assertFalse("no durability may be claimed", store.invalidated)
        assertTrue(controller.state().lastFailure.orEmpty().contains("invalidated"))
        assertNoCredentials(failure?.message, controller.state())
    }

    @Test
    fun `only the latest initiated sign in may become the account or set status`() = runBlocking {
        val gates = listOf("a", "b", "c").associateWith { CountDownLatch(1) }
        val entered = listOf("a", "b", "c").associateWith { CountDownLatch(1) }
        transport.reply = { record ->
            val tag = gates.keys.first { record.body.contains("\"email\":\"$it@example.com\"") }
            entered.getValue(tag).countDown()
            assertTrue("gate $tag was never released", gates.getValue(tag).await(10, TimeUnit.SECONDS))
            if (tag == "b") {
                FakeTransport.Reply(401, """{"error":"invalid_grant"}""")
            } else {
                FakeTransport.Reply(
                    200,
                    sessionJson(access = "access-$tag", refresh = "refresh-$tag", userId = "user-$tag", email = "$tag@example.com")
                )
            }
        }
        val controller = controller()

        withTimeout(30_000) {
            val first = async(Dispatchers.IO) { controller.signIn("a@example.com", PASSWORD) }
            assertTrue(entered.getValue("a").await(10, TimeUnit.SECONDS))
            val second = async(Dispatchers.IO) { controller.signIn("b@example.com", PASSWORD) }
            assertTrue(entered.getValue("b").await(10, TimeUnit.SECONDS))
            val latest = async(Dispatchers.IO) { controller.signIn("c@example.com", PASSWORD) }
            assertTrue(entered.getValue("c").await(10, TimeUnit.SECONDS))
            try {
                gates.getValue("c").countDown()
                assertEquals("user-c", latest.await().getOrThrow().owner?.userId)
            } finally {
                gates.values.forEach { it.countDown() }
            }

            assertTrue(second.await().exceptionOrNull() is IOException)
            val superseded = first.await()
            assertTrue(superseded.exceptionOrNull() is DriverHistorySessionException)
            assertEquals(
                DriverHistorySessionException.Reason.SUPERSEDED,
                (superseded.exceptionOrNull() as DriverHistorySessionException).reason
            )
            assertEquals("user-c", controller.captureOwner()?.userId)
            assertEquals("user-c", store.persisted?.userId)
            assertNull("an older attempt overwrote the latest status", controller.state().lastFailure)
            assertEquals(1, store.saves)
            assertNoCredentials(controller.state(), controller.captureOwner())
        }
    }

    // ---------------------------------------------------------------
    // In-flight authentication results never repopulate a signed-out state
    // ---------------------------------------------------------------

    @Test
    fun `sign in response arriving after sign out never repopulates the session`() = runBlocking {
        val requested = CountDownLatch(1)
        val release = CountDownLatch(1)
        transport.reply = {
            requested.countDown()
            assertTrue("reply was never released", release.await(10, TimeUnit.SECONDS))
            FakeTransport.Reply(200, sessionJson())
        }
        val controller = controller()

        withTimeout(30_000) {
            val pendingSignIn = async(Dispatchers.IO) { controller.signIn(EMAIL, PASSWORD) }
            assertTrue(requested.await(10, TimeUnit.SECONDS))
            val signedOut = controller.signOut().getOrThrow()
            release.countDown()
            val result = pendingSignIn.await()

            assertNull(signedOut.owner)
            assertTrue(result.exceptionOrNull() is DriverHistorySessionException)
            assertEquals(
                DriverHistorySessionException.Reason.SUPERSEDED,
                (result.exceptionOrNull() as DriverHistorySessionException).reason
            )
            assertNull(controller.captureOwner())
            assertFalse(controller.state().isSignedIn)
            assertNull(store.persisted)
            assertEquals(0, store.saves)
        }
    }

    @Test
    fun `unexpired token snapshot taken before sign out is never handed to an upload`() = runBlocking {
        transport.reply = { FakeTransport.Reply(200, sessionJson(expiresIn = 3_600)) }
        // The clock blocks exactly once, on the read authenticatedSession performs
        // after it snapshotted the still-valid session.
        val clockEntered = CountDownLatch(1)
        val releaseClock = CountDownLatch(1)
        val blockNextClockRead = AtomicBoolean(false)
        val controller = controller(
            clock = {
                if (blockNextClockRead.compareAndSet(true, false)) {
                    clockEntered.countDown()
                    assertTrue("clock was never released", releaseClock.await(10, TimeUnit.SECONDS))
                }
                nowEpochSeconds
            }
        )
        assertEquals("user-1", controller.signIn(EMAIL, PASSWORD).getOrThrow().owner?.userId)
        blockNextClockRead.set(true)

        withTimeout(30_000) {
            val pendingUpload = async(Dispatchers.IO) { controller.authenticatedSession() }
            assertTrue(clockEntered.await(10, TimeUnit.SECONDS))
            try {
                assertNull(controller.signOut().getOrThrow().owner)
            } finally {
                releaseClock.countDown()
            }
            val result = pendingUpload.await()

            assertNull("a signed-out session leaked a token to an upload", result.getOrNull())
            assertTrue(result.exceptionOrNull() is DriverHistorySessionException)
            assertEquals(
                DriverHistorySessionException.Reason.SUPERSEDED,
                (result.exceptionOrNull() as DriverHistorySessionException).reason
            )
            assertNull(controller.captureOwner())
            assertFalse(controller.state().isSignedIn)
            assertNull(store.persisted)
            assertNoCredentials(result.exceptionOrNull()?.message, controller.state(), result.getOrNull())
        }
    }

    @Test
    fun `refresh result arriving after sign out never repopulates ownership`() = runBlocking {
        transport.reply = { FakeTransport.Reply(200, sessionJson(expiresIn = 60)) }
        val controller = controller()
        controller.signIn(EMAIL, PASSWORD).getOrThrow()

        nowEpochSeconds = 60_000L
        val requested = CountDownLatch(1)
        val release = CountDownLatch(1)
        transport.reply = {
            requested.countDown()
            assertTrue("reply was never released", release.await(10, TimeUnit.SECONDS))
            FakeTransport.Reply(
                200,
                sessionJson(access = ROTATED_ACCESS_TOKEN, refresh = ROTATED_REFRESH_TOKEN)
            )
        }

        withTimeout(30_000) {
            val pendingRefresh = async(Dispatchers.IO) { controller.authenticatedSession() }
            assertTrue(requested.await(10, TimeUnit.SECONDS))
            assertNull(controller.signOut().getOrThrow().owner)
            release.countDown()
            val result = pendingRefresh.await()

            assertTrue(result.exceptionOrNull() is DriverHistorySessionException)
            assertEquals(
                DriverHistorySessionException.Reason.SUPERSEDED,
                (result.exceptionOrNull() as DriverHistorySessionException).reason
            )
            assertNull(controller.captureOwner())
            assertNull(store.persisted)
            assertNoCredentials(result.exceptionOrNull()?.message, controller.state())
        }
    }

    // ---------------------------------------------------------------
    // Fakes
    // ---------------------------------------------------------------

    private class FakeSessionStore : DriverHistorySessionStore {
        var persisted: DriverHistorySession? = null
        var invalidated = false
        var saveFailure: Exception? = null
        var clearFailure: Exception? = null
        var invalidateFailure: Exception? = null
        var loadFailure: Exception? = null
        var saves = 0
        var clears = 0
        var invalidations = 0

        override suspend fun load(): Result<DriverHistorySession?> {
            loadFailure?.let { return Result.failure(it) }
            return Result.success(if (invalidated) null else persisted)
        }

        override suspend fun save(session: DriverHistorySession): Result<Unit> {
            saves++
            saveFailure?.let { return Result.failure(it) }
            persisted = session
            invalidated = false
            return Result.success(Unit)
        }

        override suspend fun invalidate(): Result<Unit> {
            invalidations++
            invalidateFailure?.let { return Result.failure(it) }
            invalidated = true
            return Result.success(Unit)
        }

        override suspend fun clear(): Result<Unit> {
            clears++
            clearFailure?.let { return Result.failure(it) }
            persisted = null
            return Result.success(Unit)
        }
    }

    private class FakeTransport {
        class Recorded(
            val method: String,
            val url: HttpUrl,
            val headers: Map<String, String>,
            val body: String
        )

        class Reply(
            val code: Int,
            val body: String,
            val contentType: String = "application/json"
        )

        val recorded = mutableListOf<Recorded>()
        var reply: (Recorded) -> Reply = { Reply(200, "{}") }

        val interceptor = Interceptor { chain ->
            val request = chain.request()
            val requestBody = request.body?.let { body ->
                Buffer().also { body.writeTo(it) }.readUtf8()
            }.orEmpty()
            val record = Recorded(
                method = request.method,
                url = request.url,
                headers = request.headers.names().associateWith { name -> request.headers[name].orEmpty() },
                body = requestBody
            )
            recorded.add(record)

            val canned = reply(record)
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(canned.code)
                .message("fake")
                .body(canned.body.toResponseBody(canned.contentType.toMediaType()))
                .build()
        }
    }

    private companion object {
        const val PROJECT_URL = "https://demo-project.supabase.co"
        const val ANON_KEY = "anon-key"
        const val EMAIL = "driver@example.com"
        const val PASSWORD = "s3cret-password"
        const val ACCESS_TOKEN = "access-token-abc"
        const val REFRESH_TOKEN = "refresh-token-xyz"
        const val ROTATED_ACCESS_TOKEN = "access-token-rotated"
        const val ROTATED_REFRESH_TOKEN = "refresh-token-rotated"
    }
}
