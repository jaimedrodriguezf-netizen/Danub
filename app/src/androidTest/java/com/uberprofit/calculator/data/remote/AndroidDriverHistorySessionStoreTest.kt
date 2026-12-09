package com.uberprofit.calculator.data.remote

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.security.KeyStore

/**
 * Instrumentation tests for the Android [DriverHistorySessionStore] adapter
 * (S2/S5, T2) against the real AndroidKeyStore and the real app-private
 * no-backup directory.
 *
 * They own a test-only file name and key alias, so the app singleton's state is
 * never touched. Each test uses a fresh store instance for reads, which is what a
 * process restart does.
 */
@RunWith(AndroidJUnit4::class)
class AndroidDriverHistorySessionStoreTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var stateFile: File

    @Before
    fun setUp() {
        stateFile = File(context.noBackupFilesDir, TEST_FILE_NAME)
        stateFile.delete()
        deleteKey()
    }

    @After
    fun tearDown() {
        stateFile.delete()
        deleteKey()
    }

    @Test
    fun `saved credentials are encrypted at rest and reload after a restart`() = runBlocking {
        val session = session()

        assertTrue(store().save(session).isSuccess)

        assertEquals(session, store().load().getOrThrow())
        assertTrue(stateFile.exists())
        val atRest = String(stateFile.readBytes(), Charsets.ISO_8859_1)
        assertFalse("access token must not be stored in plaintext", atRest.contains(ACCESS_TOKEN))
        assertFalse("refresh token must not be stored in plaintext", atRest.contains(REFRESH_TOKEN))
        assertFalse("owner e-mail must not be stored in plaintext", atRest.contains(EMAIL))
        assertFalse("owner id must not be stored in plaintext", atRest.contains(USER_ID))
    }

    @Test
    fun `invalidation survives a restart and a later save replaces the tombstone`() = runBlocking {
        store().save(session()).getOrThrow()

        assertTrue(store().invalidate().isSuccess)
        assertNull(store().load().getOrThrow())

        val replacement = session(accessToken = "access-2", refreshToken = "refresh-2")
        assertTrue(store().save(replacement).isSuccess)
        assertEquals(replacement, store().load().getOrThrow())
    }

    @Test
    fun `clear removes the stored session across a reopen`() = runBlocking {
        store().save(session()).getOrThrow()

        assertTrue(store().clear().isSuccess)

        assertNull(store().load().getOrThrow())
        assertFalse("clear should remove the state file", stateFile.exists())
    }

    @Test
    fun `a session for another project endpoint is never restored`() = runBlocking {
        store(endpoint = ENDPOINT).save(session()).getOrThrow()

        val foreign = store(endpoint = OTHER_ENDPOINT).load()

        assertTrue(foreign.exceptionOrNull() is IOException)
        assertNull(foreign.getOrNull())
        assertEquals(session(), store(endpoint = ENDPOINT).load().getOrThrow())
    }

    @Test
    fun `credentials that cannot be decrypted are reported as a failure`() = runBlocking {
        store().save(session()).getOrThrow()
        // Simulates a keep-nothing restore: the file survived, its keystore key did not.
        deleteKey()

        val failed = store().load()

        assertTrue(failed.isFailure)
        assertTrue(failed.exceptionOrNull() is IOException)
        assertNull(failed.getOrNull())

        // A new sign-in re-creates the key and recovers from the unreadable state.
        val replacement = session(accessToken = "access-3", refreshToken = "refresh-3")
        assertTrue(store().save(replacement).isSuccess)
        assertEquals(replacement, store().load().getOrThrow())
    }

    private fun store(endpoint: String = ENDPOINT): AndroidDriverHistorySessionStore =
        AndroidDriverHistorySessionStore(context, endpoint, TEST_FILE_NAME, TEST_KEY_ALIAS)

    private fun session(
        accessToken: String = ACCESS_TOKEN,
        refreshToken: String = REFRESH_TOKEN
    ) = DriverHistorySession(
        endpoint = ENDPOINT,
        userId = USER_ID,
        email = EMAIL,
        accessToken = accessToken,
        refreshToken = refreshToken,
        expiresAtEpochSeconds = 1_700_000_000L
    )

    private fun deleteKey() {
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }.deleteEntry(TEST_KEY_ALIAS)
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TEST_FILE_NAME = "driver_history_session_test.bin"
        const val TEST_KEY_ALIAS = "danub_driver_history_session_test_v1"
        const val ENDPOINT = "https://project-ref.supabase.co"
        const val OTHER_ENDPOINT = "https://other-ref.supabase.co"
        const val USER_ID = "8f14e45f-ceea-467f-a8e7-2f0c9d1b7c63"
        const val EMAIL = "driver@example.com"
        const val ACCESS_TOKEN = "access-token-instrumentation-42"
        const val REFRESH_TOKEN = "refresh-token-instrumentation-42"
    }
}
