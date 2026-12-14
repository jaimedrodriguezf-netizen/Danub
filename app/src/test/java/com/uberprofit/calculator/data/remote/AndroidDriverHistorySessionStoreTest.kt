package com.uberprofit.calculator.data.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Behaviour tests for the Android [DriverHistorySessionStore] adapter (S2/S5, T2).
 *
 * The app-facing constructor needs a real `Context` and the AndroidKeyStore, so
 * these tests drive the same public store API on top of the internal
 * constructor: one app-private file inside a scratch directory outside the
 * worktree and an AES/GCM sealer of its own. Encryption itself is covered by the
 * instrumentation test; here the durable single-state file machine is covered:
 * reopen, tombstone across restart, save after invalidation, clear, endpoint
 * binding, corruption and cancellation.
 */
class AndroidDriverHistorySessionStoreTest {

    private lateinit var directory: File
    private lateinit var stateFile: File
    private val sealer = JvmSealer()

    @Before
    fun setUp() {
        directory = Files.createTempDirectory("driver-history-session").toFile()
        stateFile = File(directory, STATE_FILE_NAME)
    }

    @After
    fun tearDown() {
        directory.deleteRecursively()
    }

    // ------------------------------------------------------------------
    // Durable session round trip
    // ------------------------------------------------------------------

    @Test
    fun `save persists the session across a reopen without plaintext tokens`() = runBlocking {
        val session = session()

        assertTrue(store().save(session).isSuccess)

        // A fresh instance is a process restart: nothing is cached in memory.
        assertEquals(session, store().load().getOrThrow())
        assertTrue("state file should exist after a save", stateFile.exists())
        val atRest = String(stateFile.readBytes(), Charsets.ISO_8859_1)
        assertFalse(atRest.contains(ACCESS_TOKEN))
        assertFalse(atRest.contains(REFRESH_TOKEN))
        assertFalse(atRest.contains("driver@example.com"))
    }

    @Test
    fun `nothing stored loads as signed out`() = runBlocking {
        assertNull(store().load().getOrThrow())
        assertFalse(stateFile.exists())
    }

    @Test
    fun `invalidation survives a restart and hides the stored session`() = runBlocking {
        store().save(session()).getOrThrow()

        assertTrue(store().invalidate().isSuccess)

        assertNull(store().load().getOrThrow())
        val atRest = String(stateFile.readBytes(), Charsets.ISO_8859_1)
        assertFalse(atRest.contains(ACCESS_TOKEN))
        assertFalse(atRest.contains(REFRESH_TOKEN))
    }

    @Test
    fun `save after invalidation restores exactly the new session`() = runBlocking {
        store().save(session()).getOrThrow()
        store().invalidate().getOrThrow()
        assertNull(store().load().getOrThrow())

        val replacement = session(access = "access-2", refresh = "refresh-2", userId = "user-2")

        assertTrue(store().save(replacement).isSuccess)

        // The tombstone is dropped by the very same save, and only one session remains.
        assertEquals(replacement, store().load().getOrThrow())
    }

    @Test
    fun `clear removes the stored session and leaves no ciphertext behind`() = runBlocking {
        store().save(session()).getOrThrow()

        assertTrue(store().clear().isSuccess)

        assertNull(store().load().getOrThrow())
        assertFalse("clear should remove the state file", stateFile.exists())
    }

    @Test
    fun `a leftover stage file from an interrupted write is swept and never restored`() = runBlocking {
        val first = session()
        store().save(first).getOrThrow()
        // A crash between "stage" and "rename" leaves a complete-looking stage file.
        val leftover = File(
            directory,
            stateFile.name + AndroidDriverHistorySessionStore.STAGE_SUFFIX
        )
        leftover.writeBytes(stateFile.readBytes())

        // Staged bytes are never promoted to state, so the surviving record still wins.
        assertEquals(first, store().load().getOrThrow())

        val replacement = session(access = "access-3", refresh = "refresh-3")
        store().save(replacement).getOrThrow()

        assertFalse("the next write sweeps the interrupted stage file", leftover.exists())
        assertEquals(replacement, store().load().getOrThrow())
    }

    // ------------------------------------------------------------------
    // Endpoint binding
    // ------------------------------------------------------------------

    @Test
    fun `sessions stored for another configured endpoint are rejected on load`() = runBlocking {
        store(endpoint = ENDPOINT).save(session()).getOrThrow()

        val foreign = store(endpoint = OTHER_ENDPOINT).load()

        assertTrue(foreign.exceptionOrNull() is IOException)
        assertNull(foreign.getOrNull())
        assertNoCredentials(foreign.exceptionOrNull()?.message)
        // The bytes are untouched: the owner of the original project still loads them.
        assertEquals(session(), store(endpoint = ENDPOINT).load().getOrThrow())
    }

    @Test
    fun `saving a session for another endpoint is refused and keeps the stored session`() = runBlocking {
        store(endpoint = ENDPOINT).save(session()).getOrThrow()

        val refused = store(endpoint = OTHER_ENDPOINT).save(session())

        assertTrue(refused.isFailure)
        assertNull(refused.getOrNull())
        assertNoCredentials(refused.exceptionOrNull()?.message)
        assertEquals(session(), store(endpoint = ENDPOINT).load().getOrThrow())
    }

    @Test
    fun `an endpoint that only shares a prefix of the configured endpoint is rejected`() = runBlocking {
        val prefixOnly = "$ENDPOINT.evil.test"
        val refusals: List<Result<Unit>> = listOf(prefixOnly, "$ENDPOINT/rest/v1").map { candidate ->
            store(endpoint = ENDPOINT).save(session(endpoint = candidate))
        }

        refusals.forEach { refused ->
            assertTrue(refused.isFailure)
            assertNull(refused.getOrNull())
        }
        assertNull(store(endpoint = ENDPOINT).load().getOrThrow())
    }

    // ------------------------------------------------------------------
    // Corruption and cancellation
    // ------------------------------------------------------------------

    @Test
    fun `corrupt state is reported as a failure and a later save recovers`() = runBlocking {
        stateFile.writeBytes(byteArrayOf(0x7F, 0x00, 0x11, 0x22))

        val failed = store().load()

        assertTrue(failed.exceptionOrNull() is IOException)
        assertNull(failed.getOrNull())
        assertNoCredentials(failed.exceptionOrNull()?.message)

        // A broken file must not block the next sign-in from persisting.
        assertTrue(store().save(session()).isSuccess)
        assertEquals(session(), store().load().getOrThrow())
    }

    @Test
    fun `tampered credentials are reported as a failure rather than a session`() = runBlocking {
        store().save(session()).getOrThrow()
        val bytes = stateFile.readBytes()
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 0x01).toByte()
        stateFile.writeBytes(bytes)

        val failed = store().load()

        assertTrue(failed.exceptionOrNull() is IOException)
        assertNull(failed.getOrNull())
        assertNoCredentials(failed.exceptionOrNull()?.message)
    }

    @Test
    fun `file work happens off the caller's context`() = runBlocking {
        val caller = Thread.currentThread()

        store().save(session()).getOrThrow()

        val worker = sealer.sealedOn
        assertNotNull(worker)
        assertNotSame(caller, worker)
    }

    @Test
    fun `a cancellation observed during file work is not reported as a failed result`() = runBlocking {
        store().save(session()).getOrThrow()
        sealer.openFailure = CancellationException("cancelled while decrypting")

        val outcome = try {
            store().load()
        } catch (cancelled: CancellationException) {
            cancelled
        }

        assertTrue(outcome is CancellationException)
        assertNoCredentials((outcome as CancellationException).message)
    }

    // ------------------------------------------------------------------
    // Fixtures
    // ------------------------------------------------------------------

    private fun store(endpoint: String = ENDPOINT): AndroidDriverHistorySessionStore =
        AndroidDriverHistorySessionStore(stateFile, endpoint, sealer)

    private fun session(
        endpoint: String = ENDPOINT,
        userId: String = "user-1",
        email: String? = "driver@example.com",
        access: String = ACCESS_TOKEN,
        refresh: String = REFRESH_TOKEN
    ) = DriverHistorySession(
        endpoint = endpoint,
        userId = userId,
        email = email,
        accessToken = access,
        refreshToken = refresh,
        expiresAtEpochSeconds = 1_700_000_000L
    )

    private fun assertNoCredentials(text: String?) {
        val message = text.orEmpty()
        assertFalse(message.contains(ACCESS_TOKEN))
        assertFalse(message.contains(REFRESH_TOKEN))
    }

    /** Stand-in for the AndroidKeyStore sealer: real AES/GCM with a process-local key. */
    private class JvmSealer : SessionSealer {
        private val key: SecretKey = KeyGenerator.getInstance(KEY_ALGORITHM).apply { init(128) }.generateKey()

        @Volatile
        var sealedOn: Thread? = null

        @Volatile
        var openFailure: Exception? = null

        override fun seal(plaintext: ByteArray): ByteArray {
            sealedOn = Thread.currentThread()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            return cipher.iv + cipher.doFinal(plaintext)
        }

        override fun open(sealed: ByteArray): ByteArray {
            openFailure?.let { throw it }
            val iv = sealed.copyOfRange(0, IV_SIZE)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            return cipher.doFinal(sealed.copyOfRange(IV_SIZE, sealed.size))
        }

        private companion object {
            const val KEY_ALGORITHM = "AES"
            const val TRANSFORMATION = "AES/GCM/NoPadding"
            const val IV_SIZE = 12
            const val TAG_BITS = 128
        }
    }

    private companion object {
        const val STATE_FILE_NAME = "driver_history_session_test.bin"
        const val ENDPOINT = "https://project-ref.supabase.co"
        const val OTHER_ENDPOINT = "https://other-ref.supabase.co"
        const val ACCESS_TOKEN = "access-token-42"
        const val REFRESH_TOKEN = "refresh-token-42"
    }
}
