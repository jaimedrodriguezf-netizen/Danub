package com.uberprofit.calculator.data.remote

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android implementation of [DriverHistorySessionStore] for the driver account
 * session (spec S2/S5, task T2).
 *
 * Storage shape and safety properties:
 *  * One single app-private file ([Context.getNoBackupFilesDir]) holds exactly one
 *    state: absent, cleared, invalidated (tombstone) or the sealed session. It is
 *    excluded from Android auto backup, so a restored device can never inherit a
 *    credential file without its keystore key.
 *  * The credential is sealed with a dedicated, non-exportable AES-256/GCM key in
 *    the AndroidKeyStore (own alias, fresh random IV per write, authenticated
 *    ciphertext). Only the sealed blob ever reaches the file: no access token,
 *    refresh token, password or account e-mail is written or logged in
 *    plaintext.
 *  * Every transition is one atomic file replacement (stage + fsync + atomic
 *    rename), so [save] persists the session and drops an older tombstone in the
 *    same step, [invalidate] durably seals restore, and a crash can never leave a
 *    half-written state. Staged files from an interrupted write are swept by the
 *    next transition and are never read as state.
 *  * [clear] overwrites the state with the cleared record before it attempts the
 *    file removal, so an interrupted or failing delete can never revive the
 *    previous ciphertext.
 *  * A stored session is only handed out while it belongs to the configured
 *    endpoint; a session for another project is rejected instead of becoming the
 *    capture owner, and [save] refuses to write one.
 *  * File and keystore work runs on [Dispatchers.IO] (never on the caller's
 *    context, where the controller holds its state mutex) and cancellation is
 *    propagated, never converted into a failed result. Failures are reported as
 *    failed [Result]s, never as a signed-in state.
 *
 * The app keeps one instance per process:
 * `AndroidDriverHistorySessionStore(appContext, configuredEndpoint)`.
 */
class AndroidDriverHistorySessionStore internal constructor(
    private val stateFile: File,
    configuredEndpoint: String,
    private val sealer: SessionSealer
) : DriverHistorySessionStore {

    /**
     * Stable constructor for the app singleton. [fileName] and [keystoreAlias]
     * exist so instrumentation tests can use their own state file and key.
     */
    constructor(
        context: Context,
        configuredEndpoint: String,
        fileName: String = DEFAULT_FILE_NAME,
        keystoreAlias: String = DEFAULT_KEYSTORE_ALIAS
    ) : this(
        stateFile = File(sessionDirectory(context), fileName),
        configuredEndpoint = configuredEndpoint,
        sealer = AndroidKeyStoreSessionSealer(keystoreAlias)
    )

    private val expectedEndpoint: String = configuredEndpoint.trim().trimEnd('/')

    init {
        require(expectedEndpoint.isNotBlank()) {
            "a configured driver history endpoint is required to bind the driver session"
        }
    }

    /** Serialises transitions so two callers can never interleave staging and renaming. */
    private val transitionLock = Any()

    override suspend fun load(): Result<DriverHistorySession?> = offCallerContext {
        val state = synchronized(transitionLock) { readState() }
        when (state) {
            StoredState.Absent, StoredState.Cleared, StoredState.Invalidated -> null
            is StoredState.Sealed -> {
                val session = openSession(state)
                if (!belongsToConfiguredEndpoint(session.endpoint)) {
                    throw IOException(
                        "Stored driver session belongs to a different project endpoint"
                    )
                }
                session
            }
        }
    }

    override suspend fun save(session: DriverHistorySession): Result<Unit> = offCallerContext {
        if (!belongsToConfiguredEndpoint(session.endpoint)) {
            throw IllegalArgumentException(
                "Driver session does not belong to the configured project endpoint"
            )
        }
        synchronized(transitionLock) { writeState(sealRecord(session)) }
        Unit
    }

    override suspend fun invalidate(): Result<Unit> = offCallerContext {
        // A tombstone, not a best-effort delete: it survives a restart and keeps
        // load() reporting "signed out" even if the previous bytes were unreadable.
        synchronized(transitionLock) { writeState(byteArrayOf(TAG_INVALIDATED)) }
        Unit
    }

    override suspend fun clear(): Result<Unit> = offCallerContext {
        synchronized(transitionLock) {
            // Overwrite first so an interrupted or failing removal can never
            // resurrect the ciphertext that was there before. Writing the cleared
            // record also sweeps any staging file of an interrupted save.
            writeState(byteArrayOf(TAG_CLEARED))
            // Best effort on top of the cleared record: if the file cannot be
            // unlinked it no longer carries a credential, so the session is gone.
            stateFile.delete()
        }
        Unit
    }

    // ------------------------------------------------------------------
    // Session encoding
    // ------------------------------------------------------------------

    private fun sealRecord(session: DriverHistorySession): ByteArray {
        val plaintext = encodeSession(session)
        val sealed = try {
            sealer.seal(plaintext)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            throw IOException("Driver session could not be encrypted", error)
        } finally {
            plaintext.fill(0)
        }
        return byteArrayOf(TAG_SEALED) + sealed
    }

    private fun openSession(state: StoredState.Sealed): DriverHistorySession {
        val plaintext = try {
            sealer.open(state.blob)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            throw IOException("Driver session credentials could not be decrypted", error)
        }
        return try {
            decodeSession(plaintext)
        } finally {
            plaintext.fill(0)
        }
    }

    private fun encodeSession(session: DriverHistorySession): ByteArray {
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { out ->
            out.writeByte(PAYLOAD_VERSION.toInt())
            out.writeField(session.endpoint)
            out.writeField(session.userId)
            out.writeField(session.email)
            out.writeField(session.accessToken)
            out.writeField(session.refreshToken)
            out.writeLong(session.expiresAtEpochSeconds)
        }
        return buffer.toByteArray()
    }

    private fun decodeSession(plaintext: ByteArray): DriverHistorySession {
        val input = DataInputStream(ByteArrayInputStream(plaintext))
        val version = input.readUnsignedByte()
        if (version != PAYLOAD_VERSION.toInt()) {
            throw IOException("Driver session payload version $version is not supported")
        }
        val endpoint = input.readField("endpoint")
            ?.takeIf { it.isNotBlank() }
            ?: throw IOException("Stored driver session has no endpoint")
        val userId = input.readField("owner")
            ?.takeIf { it.isNotBlank() }
            ?: throw IOException("Stored driver session has no owner")
        val email = input.readField("email")
        val accessToken = input.readField("credential")
            ?.takeIf { it.isNotBlank() }
            ?: throw IOException("Stored driver session has no credential")
        val refreshToken = input.readField("credential")
            ?.takeIf { it.isNotBlank() }
            ?: throw IOException("Stored driver session has no credential")
        val expiresAt = input.readLong()
        if (input.available() != 0) {
            throw IOException("Stored driver session has trailing data")
        }
        return DriverHistorySession(
            endpoint = endpoint,
            userId = userId,
            email = email,
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresAtEpochSeconds = expiresAt
        )
    }

    private fun DataOutputStream.writeField(value: String?) {
        if (value == null) {
            writeInt(FIELD_NULL)
            return
        }
        val bytes = value.toByteArray(Charsets.UTF_8)
        writeInt(bytes.size)
        write(bytes)
    }

    private fun DataInputStream.readField(label: String): String? {
        val length = readInt()
        if (length == FIELD_NULL) return null
        if (length < 0 || length > available()) {
            throw IOException("Stored driver session $label is corrupt")
        }
        val bytes = ByteArray(length)
        readFully(bytes)
        return try {
            String(bytes, Charsets.UTF_8)
        } finally {
            bytes.fill(0)
        }
    }

    // ------------------------------------------------------------------
    // Single-state file
    // ------------------------------------------------------------------

    private fun readState(): StoredState {
        if (!stateFile.exists()) return StoredState.Absent
        if (!stateFile.isFile) throw IOException("Driver session state is not a file")
        val bytes = try {
            stateFile.readBytes()
        } catch (error: IOException) {
            throw IOException("Driver session state is unreadable", error)
        }
        if (bytes.isEmpty()) return StoredState.Cleared
        val tag = bytes[0]
        val body = bytes.copyOfRange(1, bytes.size)
        return when (tag) {
            TAG_CLEARED -> StoredState.Cleared.takeIf { body.isEmpty() }
                ?: throw IOException("Driver session state is corrupt")
            TAG_INVALIDATED -> StoredState.Invalidated.takeIf { body.isEmpty() }
                ?: throw IOException("Driver session state is corrupt")
            TAG_SEALED -> StoredState.Sealed(body.takeIf { it.isNotEmpty() }
                ?: throw IOException("Driver session state is corrupt"))
            else -> throw IOException("Driver session state is corrupt")
        }
    }

    /** Durably replaces the whole state in one atomic step. */
    private fun writeState(record: ByteArray) {
        val directory = stateDirectory()
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Driver session directory could not be created")
        }
        val staged = File(directory, stateFile.name + STAGE_SUFFIX)
        try {
            FileOutputStream(staged).use { out ->
                out.write(record)
                out.flush()
                out.fd.sync()
            }
            Files.move(staged.toPath(), stateFile.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally {
            // Never mask the original failure with a staging-cleanup failure, and
            // never let a staged record be mistaken for state.
            if (staged.exists()) staged.delete()
        }
    }

    private fun stateDirectory(): File = stateFile.absoluteFile.parentFile
        ?: throw IOException("Driver session state has no directory")

    private fun belongsToConfiguredEndpoint(endpoint: String): Boolean =
        endpoint.trim().trimEnd('/') == expectedEndpoint

    /** Runs blocking file/keystore work off the caller's context; cancellation is preserved. */
    private suspend fun <T> offCallerContext(block: () -> T): Result<T> =
        withContext(Dispatchers.IO) {
            try {
                Result.success(block())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
        }

    private sealed interface StoredState {
        object Absent : StoredState
        object Cleared : StoredState
        object Invalidated : StoredState
        class Sealed(val blob: ByteArray) : StoredState
    }

    companion object {
        /** App-private, auto-backup excluded session file name. */
        const val DEFAULT_FILE_NAME = "driver_history_session.bin"

        /** Dedicated AndroidKeyStore alias for the driver session credential. */
        const val DEFAULT_KEYSTORE_ALIAS = "danub_driver_history_session_v1"

        internal const val STAGE_SUFFIX = ".stage"

        private const val TAG_CLEARED: Byte = 0x00
        private const val TAG_INVALIDATED: Byte = 0x01
        private const val TAG_SEALED: Byte = 0x02
        private const val PAYLOAD_VERSION: Byte = 0x01
        private const val FIELD_NULL = -1

        private fun sessionDirectory(context: Context): File {
            val app = context.applicationContext ?: context
            return app.noBackupFilesDir
        }
    }
}

/** Seals and opens the session payload; the Android implementation uses the keystore. */
internal interface SessionSealer {
    /** Encrypts and authenticates [plaintext] with a fresh random IV. */
    fun seal(plaintext: ByteArray): ByteArray

    /** Reverses [seal]; throws when the blob was tampered with or the key is gone. */
    fun open(sealed: ByteArray): ByteArray
}

/**
 * Dedicated, non-exportable AES-256/GCM key inside the AndroidKeyStore.
 *
 * The key never leaves the keystore, is generated on first use and is not
 * reusable for anything else (own alias). Sealing uses a fresh random IV per
 * call, so two saves of the same session never produce the same bytes.
 */
internal class AndroidKeyStoreSessionSealer(
    private val alias: String = AndroidDriverHistorySessionStore.DEFAULT_KEYSTORE_ALIAS
) : SessionSealer {

    private val lock = Any()

    @Volatile
    private var cachedKey: SecretKey? = null

    override fun seal(plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        if (iv.isEmpty() || iv.size > MAX_IV_SIZE) {
            throw IOException("Driver session credential used an unusable IV")
        }
        val sealed = cipher.doFinal(plaintext)
        return byteArrayOf(iv.size.toByte()) + iv + sealed
    }

    override fun open(sealed: ByteArray): ByteArray {
        if (sealed.isEmpty()) throw IOException("Driver session credential is empty")
        val ivSize = sealed[0].toInt() and 0xFF
        if (ivSize == 0 || 1 + ivSize >= sealed.size) {
            throw IOException("Driver session credential is corrupt")
        }
        val iv = sealed.copyOfRange(1, 1 + ivSize)
        val ciphertext = sealed.copyOfRange(1 + ivSize, sealed.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    private fun secretKey(): SecretKey = cachedKey ?: synchronized(lock) {
        cachedKey ?: loadOrCreateKey().also { cachedKey = it }
    }

    private fun loadOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_SIZE_BITS)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_SIZE_BITS = 256
        const val TAG_BITS = 128
        const val MAX_IV_SIZE = 255
    }
}
