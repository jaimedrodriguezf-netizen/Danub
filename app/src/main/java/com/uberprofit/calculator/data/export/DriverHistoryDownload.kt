package com.uberprofit.calculator.data.export

import com.uberprofit.calculator.data.remote.DriverHistoryClient
import com.uberprofit.calculator.data.remote.DriverHistoryDrainResult
import com.uberprofit.calculator.data.remote.DriverHistoryFailureClass
import com.uberprofit.calculator.data.remote.DriverHistorySessionController
import com.uberprofit.calculator.data.remote.DriverHistorySessionException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

/** Why the in-app download refused or failed. Stable for the caller's copy mapping. */
class DriverHistoryDownloadException(
    val reason: Reason,
    message: String,
    cause: Throwable? = null
) : Exception(message, cause) {

    enum class Reason {
        /** Nobody is signed in, so there is no private history to export. */
        NOT_SIGNED_IN,

        /** Another download is still generating or saving its workbook. */
        BUSY,

        /** The signed-in account changed (or signed out) after the workbook was generated. */
        OWNER_CHANGED,

        /** The account session could not be used for this export. */
        SESSION_UNAVAILABLE,

        /** The private snapshot could not be read or written faithfully. */
        EXPORT_FAILED,

        /** The user-picked destination could not be written. */
        DESTINATION_FAILED
    }
}

/**
 * One finished workbook waiting for the driver to pick its destination.
 *
 * [file] is private to the app (cache, excluded from backup). It is deleted after a successful
 * save, a refused save, an explicit [DriverHistoryDownload.discard] or a cache cleanup, and it is
 * never handed to another account: [DriverHistoryDownload.deliver] re-checks the account first.
 */
data class PreparedDriverHistoryDownload(
    val ownerId: String,
    val endpoint: String,
    val suggestedFileName: String,
    val file: File,
    val summary: DriverHistoryExportSummary,
    /**
     * Private captures still queued for this account when the workbook was generated.
     * `0` means the flush confirmed everything was uploaded; `null` means the flush could not
     * confirm it, so the workbook may not contain every event.
     */
    val pendingUploads: Int?
)

/**
 * In-app XLSX download for the signed-in driver (spec S1-S4, task T3).
 *
 * The flow is deliberately split in two so the system document picker never sits in front of a
 * failing read:
 *
 *  1. [prepare] flushes pending private captures, reads the owner-scoped snapshot through the
 *     existing private transport and writes one complete workbook into a private cache file. A
 *     failed or partial read deletes the file and reports [DriverHistoryDownloadException.Reason.EXPORT_FAILED],
 *     so no stale or partial document is ever offered to the destination picker.
 *  2. The caller launches the document picker with [PreparedDriverHistoryDownload.suggestedFileName].
 *  3. [deliver] re-checks that the account that prepared the workbook is still the signed-in
 *     account before writing it to the picked destination, so an account switch or a sign-out can
 *     never hand the previous account's workbook to someone else.
 *
 * Properties:
 *  * Only one download runs at a time; an overlapping call is refused with
 *    [DriverHistoryDownloadException.Reason.BUSY] instead of starting a second export.
 *  * Every step runs on [ioContext], never on the caller's (main) thread.
 *  * The workbook is generated before the picker, so a cancelled picker costs nothing beyond
 *    deleting the private file.
 *  * Destination failures are reported honestly as [DriverHistoryDownloadException.Reason.DESTINATION_FAILED];
 *    the caller never sees a success summary for a document that was not written.
 *  * Whether the local queue was fully uploaded is reported as
 *    [PreparedDriverHistoryDownload.pendingUploads]; the caller must never claim a complete
 *    local + cloud file when events are still queued.
 *  * Nothing here logs, returns or embeds a password, a token, a destination URI or workbook
 *    content.
 *  * A failed attempt leaves a bounded [DriverHistoryExportDiagnostic] in memory for the
 *    "Copiar diagnóstico" action (spec S7): the app version/build, the failing stage, an
 *    allowlisted failure class, a safe HTTP status and an allowlisted PostgREST code. It is
 *    dropped when the next attempt starts, when the driver signs out and after a successful save;
 *    no raw throwable message or server text ever reaches it.
 */
class DriverHistoryDownload(
    private val sessions: DriverHistorySessionController,
    private val client: DriverHistoryClient,
    /** One flush pass, normally `DriverHistoryRuntime::drainNow`, so queued events precede the export. */
    private val drain: suspend () -> Result<DriverHistoryDrainResult>,
    /** App-private directory for the workbook that is waiting for a destination. */
    private val cacheDir: File,
    private val ioContext: CoroutineDispatcher = Dispatchers.IO,
    private val nowEpochMillis: () -> Long = { System.currentTimeMillis() },
    private val reportFailure: (String) -> Unit = {}
) {

    /** Single-operation coordination for the whole prepare -> pick -> deliver sequence. */
    private val operation = Mutex()

    /** Latest failed attempt, memory only: never persisted, logcat-copied or shared. */
    private val latestDiagnosticRef = AtomicReference<DriverHistoryExportDiagnostic?>(null)

    /**
     * Diagnostic of the latest failed attempt, or `null` when the last attempt succeeded, was
     * cleared or nothing ran yet.
     */
    fun latestDiagnostic(): DriverHistoryExportDiagnostic? = latestDiagnosticRef.get()

    /**
     * Forgets the remembered attempt (sign-out, fresh screen). Returns `true` when there was one.
     */
    fun clearDiagnostic(): Boolean = latestDiagnosticRef.getAndSet(null) != null

    /**
     * Generates one complete workbook for the signed-in driver, off the main thread.
     *
     * The private snapshot is written to [cacheDir] and only reported as a success once the whole
     * workbook exists. Any failure deletes the private file first.
     */
    suspend fun prepare(): Result<PreparedDriverHistoryDownload> = withContext(ioContext) {
        if (!operation.tryLock()) return@withContext Result.failure(busyFailure())
        try {
            prepareLocked()
        } finally {
            operation.unlock()
        }
    }

    /**
     * Copies the prepared workbook into the destination the driver picked.
     *
     * [write] performs the actual copy (for example `ContentResolver.openOutputStream(uri)`), so
     * the ownership gate and the cache cleanup stay testable on the JVM. The workbook is only
     * handed to [write] while the account that prepared it is still signed in.
     */
    suspend fun deliver(
        prepared: PreparedDriverHistoryDownload,
        write: suspend (File) -> Result<Unit>
    ): Result<DriverHistoryExportSummary> = withContext(ioContext) {
        if (!operation.tryLock()) {
            return@withContext Result.failure(busyFailure())
        }
        try {
            deliverLocked(prepared, write)
        } finally {
            operation.unlock()
        }
    }

    /** Deletes the prepared workbook (cancelled picker, lifecycle end). Returns `true` if it existed. */
    fun discard(prepared: PreparedDriverHistoryDownload): Boolean = prepared.file.delete()

    /**
     * Deletes workbooks left behind by an interrupted attempt or a previous process, so the private
     * cache never keeps an old account's workbook. Returns the number of removed files.
     */
    fun cleanCache(): Int {
        val files = cacheDir.listFiles() ?: return 0
        var removed = 0
        files.forEach { file ->
            if (file.isFile && file.name.startsWith(FILE_PREFIX) && file.delete()) removed++
        }
        return removed
    }

    private suspend fun prepareLocked(): Result<PreparedDriverHistoryDownload> {
        // Every attempt starts clean: a diagnostic can only describe the attempt that produced it.
        latestDiagnosticRef.set(null)
        val owner = sessions.captureOwner() ?: return Result.failure(notSignedIn())
        // A leftover workbook from an earlier run can only be stale, and it may belong to a
        // different account, so the private cache starts empty for every download.
        cleanCache()

        val pendingUploads = flushPendingCaptures()

        val session = sessions.authenticatedSession().getOrElse { failure ->
            return Result.failure(sessionFailure(failure))
        }
        // Hostile or simply racing state: never read another account's partition.
        val stillSignedIn = sessions.captureOwner()
            ?: return Result.failure(notSignedIn())
        if (stillSignedIn.endpoint != owner.endpoint || stillSignedIn.userId != owner.userId ||
            session.endpoint != owner.endpoint || session.userId != owner.userId
        ) {
            return Result.failure(
                ownerChanged("The driver account changed while the export was being prepared")
            )
        }

        val target = createPrivateTarget().getOrElse { failure ->
            return Result.failure(failure)
        }

        val written = try {
            FileOutputStream(target).use { stream ->
                DriverHistoryExport.export(client, session, stream)
            }
        } catch (cancelled: CancellationException) {
            target.delete()
            throw cancelled
        } catch (error: Exception) {
            target.delete()
            return Result.failure(exportFailure(error))
        }
        val summary = written.getOrElse { failure ->
            target.delete()
            return Result.failure(exportFailure(failure))
        }

        // The workbook belongs to the account that prepared it. If that account disappeared while
        // the rows were being written, the file must never reach a destination.
        val current = sessions.captureOwner()
        if (current == null) {
            target.delete()
            return Result.failure(notSignedIn())
        }
        if (current.endpoint != owner.endpoint || current.userId != owner.userId) {
            target.delete()
            return Result.failure(
                ownerChanged("The driver account changed while the workbook was being generated")
            )
        }

        return Result.success(
            PreparedDriverHistoryDownload(
                ownerId = owner.userId,
                endpoint = owner.endpoint,
                suggestedFileName = suggestedFileName(),
                file = target,
                summary = summary,
                pendingUploads = pendingUploads
            )
        )
    }

    private suspend fun deliverLocked(
        prepared: PreparedDriverHistoryDownload,
        write: suspend (File) -> Result<Unit>
    ): Result<DriverHistoryExportSummary> {
        latestDiagnosticRef.set(null)
        val current = sessions.captureOwner()
        if (current == null) {
            prepared.file.delete()
            return Result.failure(notSignedIn())
        }
        if (current.endpoint != prepared.endpoint || current.userId != prepared.ownerId) {
            prepared.file.delete()
            return Result.failure(
                ownerChanged("The workbook was prepared for another driver account")
            )
        }
        if (!prepared.file.isFile || prepared.file.length() <= 0L) {
            prepared.file.delete()
            return Result.failure(
                DriverHistoryDownloadException(
                    DriverHistoryDownloadException.Reason.EXPORT_FAILED,
                    "The prepared workbook is missing"
                )
            )
        }

        val written = try {
            write(prepared.file)
        } catch (cancelled: CancellationException) {
            prepared.file.delete()
            throw cancelled
        } catch (error: Exception) {
            prepared.file.delete()
            return Result.failure(destinationFailure(error))
        }

        if (written.isFailure) {
            prepared.file.delete()
            return Result.failure(destinationFailure(written.exceptionOrNull()))
        }

        prepared.file.delete()
        return Result.success(prepared.summary)
    }

    /**
     * One drain pass before the export. A confirmed zero means every queued capture is already in
     * the private tables; anything else is reported so the caller cannot promise a complete file.
     */
    private suspend fun flushPendingCaptures(): Int? {
        val flushed = try {
            drain()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            reportFailure("driver history flush failed")
            return null
        }
        return when (val outcome = flushed.getOrNull()) {
            is DriverHistoryDrainResult.Completed -> outcome.pending
            else -> null
        }
    }

    private fun createPrivateTarget(): Result<File> = try {
        if (!cacheDir.isDirectory && !cacheDir.mkdirs()) {
            throw IOException("The private export cache is not available")
        }
        val target = File.createTempFile(FILE_PREFIX, FILE_SUFFIX, cacheDir)
        if (target.length() != 0L) {
            target.delete()
            throw IOException("The private export cache returned a used file")
        }
        Result.success(target)
    } catch (error: Exception) {
        recordFailure(
            DriverHistoryExportDiagnostic.Stage.CACHE_FILE,
            error,
            DriverHistoryFailureClass.LOCAL
        )
        Result.failure(
            DriverHistoryDownloadException(
                DriverHistoryDownloadException.Reason.EXPORT_FAILED,
                "The private export file could not be created",
                error
            )
        )
    }

    private fun suggestedFileName(): String =
        "Danub-Historial-" +
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowEpochMillis())) +
            FILE_SUFFIX

    private fun notSignedIn() = DriverHistoryDownloadException(
        DriverHistoryDownloadException.Reason.NOT_SIGNED_IN,
        "No driver account is signed in; there is no private history to export"
    )

    private fun ownerChanged(message: String) = DriverHistoryDownloadException(
        DriverHistoryDownloadException.Reason.OWNER_CHANGED,
        message
    )

    private fun busyFailure() = DriverHistoryDownloadException(
        DriverHistoryDownloadException.Reason.BUSY,
        "A driver history download is already in progress"
    )

    /**
     * Generic export failure: the raw cause is kept for the stack trace only, never for the copy.
     */
    private fun exportFailure(error: Throwable) = DriverHistoryDownloadException(
        DriverHistoryDownloadException.Reason.EXPORT_FAILED,
        "The driver history workbook could not be generated",
        error
    ).also { recordFailure(DriverHistoryExportDiagnostic.Stage.EXPORT, error, DriverHistoryFailureClass.UNKNOWN) }

    private fun destinationFailure(error: Throwable?) = DriverHistoryDownloadException(
        DriverHistoryDownloadException.Reason.DESTINATION_FAILED,
        "The workbook could not be written to the chosen destination",
        error
    ).also {
        recordFailure(
            DriverHistoryExportDiagnostic.Stage.DESTINATION,
            error,
            DriverHistoryFailureClass.LOCAL
        )
    }

    private fun sessionFailure(error: Throwable) = when (error) {
        is DriverHistorySessionException -> when (error.reason) {
            DriverHistorySessionException.Reason.NOT_SIGNED_IN -> notSignedIn()
            DriverHistorySessionException.Reason.SUPERSEDED,
            DriverHistorySessionException.Reason.OWNER_MISMATCH ->
                ownerChanged("The driver session changed before the export could start")
        }
        else -> DriverHistoryDownloadException(
            DriverHistoryDownloadException.Reason.SESSION_UNAVAILABLE,
            "The driver session could not be used for this export",
            error
        ).also {
            recordFailure(
                DriverHistoryExportDiagnostic.Stage.SESSION,
                error,
                DriverHistoryFailureClass.UNKNOWN
            )
        }
    }

    /** Keeps the bounded diagnostic of the latest attempt; replaces any previous one. */
    private fun recordFailure(
        stage: DriverHistoryExportDiagnostic.Stage,
        error: Throwable?,
        fallbackClass: DriverHistoryFailureClass
    ): DriverHistoryExportDiagnostic {
        val diagnostic = DriverHistoryExportDiagnostic.fromFailure(stage, error, fallbackClass)
        latestDiagnosticRef.set(diagnostic)
        return diagnostic
    }

    companion object {
        /** Prefix of every private workbook this seam creates, so cleanup can recognise its own files. */
        const val FILE_PREFIX = "danub-historial-"

        /** Workbook extension the destination picker filters on. */
        const val FILE_SUFFIX = ".xlsx"

        /** MIME type passed to the system `CreateDocument` picker. */
        const val XLSX_MIME_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    }
}
