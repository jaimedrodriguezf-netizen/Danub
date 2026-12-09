package com.uberprofit.calculator.data.remote

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.annotations.SerializedName
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Kind of private driver-history event captured while offline. */
enum class DriverHistoryCaptureKind(val partition: String) {
    OFFER("offers"),
    COMPLETED_TRIP("completed_trips")
}

/** A write DTO that must be retained until the private history upload succeeds. */
sealed interface DriverHistoryCaptureEvent {
    val kind: DriverHistoryCaptureKind
    val clientEventId: String

    data class Offer(val write: DriverOfferWrite) : DriverHistoryCaptureEvent {
        override val kind: DriverHistoryCaptureKind get() = DriverHistoryCaptureKind.OFFER
        override val clientEventId: String get() = write.clientEventId
    }

    data class CompletedTrip(val write: DriverCompletedTripWrite) : DriverHistoryCaptureEvent {
        override val kind: DriverHistoryCaptureKind get() = DriverHistoryCaptureKind.COMPLETED_TRIP
        override val clientEventId: String get() = write.clientEventId
    }
}

/**
 * One durably queued capture. [endpoint] and [ownerId] are the immutable
 * partition the record was written into; they are never reassigned, so a record
 * can only ever be read or acknowledged by the account and project that
 * captured it.
 */
data class DriverHistoryCaptureRecord(
    val endpoint: String,
    val ownerId: String,
    val queuedAtEpochMillis: Long,
    val event: DriverHistoryCaptureEvent
) {
    val kind: DriverHistoryCaptureKind get() = event.kind
    val clientEventId: String get() = event.clientEventId
}

/**
 * Durable, owner- and endpoint-partitioned queue for private driver history
 * (spec S2/S5, T1 foundation for the T2 drain).
 *
 * Safety properties:
 *  * Both capture kinds ([DriverHistoryCaptureKind.OFFER],
 *    [DriverHistoryCaptureKind.COMPLETED_TRIP]) are persisted as one small JSON
 *    record each, so a process death or crash cannot lose a capture.
 *  * Every record lives under an immutable `endpoint` / `ownerId` / kind
 *    partition. Reads and acknowledgements are computed from the caller's exact
 *    partition, so one account or project can never see, upload or delete
 *    another's queue.
 *  * The `clientEventId` is the caller's stable event identity and also the
 *    durable record identity: re-enqueueing the same event is idempotent and
 *    never rewrites the persisted payload.
 *  * Records are only removed by an explicit [acknowledge] after the transport
 *    confirmed the upload (including its idempotent duplicate-ignore success).
 *    There is no expiry, eviction or "sent then delete" path here.
 *  * Writes are per-record, atomic (temp file + atomic rename) and fsynced, so
 *    a torn write never replaces a readable record.
 *  * Failures are explicit: I/O errors and corrupted records are reported as
 *    `IOException` results, never as an empty queue, so the drain cannot
 *    mistake a broken store for "nothing to upload".
 *  * No credentials: this queue only ever stores the owner id, endpoint and the
 *    write DTO. It never receives or persists access/refresh tokens.
 *
 * All methods do blocking file I/O; call them off the main thread.
 */
class DriverHistoryCaptureQueue(val rootDir: File) {

    private val gson = Gson()
    private val lock = Any()

    /** Retains an offer capture until it is explicitly acknowledged. */
    fun enqueueOffer(
        endpoint: String,
        ownerId: String,
        write: DriverOfferWrite,
        queuedAtEpochMillis: Long = System.currentTimeMillis()
    ): Result<DriverHistoryCaptureRecord> =
        enqueue(endpoint, ownerId, DriverHistoryCaptureEvent.Offer(write), queuedAtEpochMillis)

    /** Retains a completed-trip capture until it is explicitly acknowledged. */
    fun enqueueCompletedTrip(
        endpoint: String,
        ownerId: String,
        write: DriverCompletedTripWrite,
        queuedAtEpochMillis: Long = System.currentTimeMillis()
    ): Result<DriverHistoryCaptureRecord> =
        enqueue(endpoint, ownerId, DriverHistoryCaptureEvent.CompletedTrip(write), queuedAtEpochMillis)

    /**
     * Persists [event] in the `(endpoint, ownerId, kind)` partition.
     *
     * Enqueueing an already queued `clientEventId` is an idempotent no-op: the
     * first persisted payload is returned unchanged, so a retry loop cannot
     * duplicate or mutate a capture.
     */
    fun enqueue(
        endpoint: String,
        ownerId: String,
        event: DriverHistoryCaptureEvent,
        queuedAtEpochMillis: Long = System.currentTimeMillis()
    ): Result<DriverHistoryCaptureRecord> = resultOf {
        val partition = Partition(
            endpoint = requireEndpoint(endpoint),
            ownerId = requireOwner(ownerId),
            kind = event.kind
        )
        val clientEventId = requireClientEventId(event.clientEventId)

        synchronized(lock) {
            val target = recordFile(partition, clientEventId)
            if (target.exists()) return@synchronized readRecord(target, partition, clientEventId)

            writeRecord(target, partition, clientEventId, queuedAtEpochMillis, event)
            DriverHistoryCaptureRecord(
                endpoint = partition.endpoint,
                ownerId = partition.ownerId,
                queuedAtEpochMillis = queuedAtEpochMillis,
                event = event
            )
        }
    }

    /**
     * Pending captures for exactly one `(endpoint, ownerId, kind)` partition,
     * oldest first. A missing partition is an empty queue; an unreadable or
     * corrupted record is an explicit failure.
     */
    fun pending(
        endpoint: String,
        ownerId: String,
        kind: DriverHistoryCaptureKind
    ): Result<List<DriverHistoryCaptureRecord>> = resultOf {
        val partition = Partition(
            endpoint = requireEndpoint(endpoint),
            ownerId = requireOwner(ownerId),
            kind = kind
        )

        synchronized(lock) {
            val dir = partitionDir(partition)
            if (!dir.exists()) return@synchronized emptyList()
            if (!dir.isDirectory) {
                throw IOException("Driver history capture partition $dir is not a directory")
            }
            val files = dir.listFiles()
                ?: throw IOException("Driver history capture partition $dir cannot be listed")
            files
                .filter { it.isFile && it.name.endsWith(RECORD_SUFFIX) }
                .map { file ->
                    readRecord(file, partition, decodeClientEventId(file.name) ?: "")
                }
                .sortedWith(compareBy({ it.queuedAtEpochMillis }, { it.clientEventId }))
        }
    }

    /**
     * Removes the record identified by `(endpoint, ownerId, kind, clientEventId)`.
     *
     * Returns `true` when a pending capture was removed and `false` when nothing
     * matched, which makes a retried acknowledgement idempotent. Scoping is
     * enforced by the partition: another account, project or kind can never
     * remove this record.
     */
    fun acknowledge(
        endpoint: String,
        ownerId: String,
        kind: DriverHistoryCaptureKind,
        clientEventId: String
    ): Result<Boolean> = resultOf {
        val partition = Partition(
            endpoint = requireEndpoint(endpoint),
            ownerId = requireOwner(ownerId),
            kind = kind
        )
        val id = requireClientEventId(clientEventId)

        synchronized(lock) {
            val target = recordFile(partition, id)
            if (!target.exists()) return@synchronized false
            if (!target.delete()) {
                throw IOException("Driver history capture $target could not be acknowledged")
            }
            true
        }
    }

    /** Acknowledges exactly the partition and kind carried by [record]. */
    fun acknowledge(record: DriverHistoryCaptureRecord): Result<Boolean> =
        acknowledge(record.endpoint, record.ownerId, record.kind, record.clientEventId)

    // ------------------------------------------------------------------
    // Storage layout
    // ------------------------------------------------------------------

    private fun partitionDir(partition: Partition): File =
        File(
            File(File(rootDir, "endpoint-${encodeSegment(partition.endpoint)}"), "owner-${encodeSegment(partition.ownerId)}"),
            partition.kind.partition
        )

    private fun recordFile(partition: Partition, clientEventId: String): File =
        File(partitionDir(partition), "${encodeSegment(clientEventId)}$RECORD_SUFFIX")

    private fun writeRecord(
        target: File,
        partition: Partition,
        clientEventId: String,
        queuedAtEpochMillis: Long,
        event: DriverHistoryCaptureEvent
    ) {
        val dir = target.parentFile
            ?: throw IOException("Driver history capture ${target.name} has no partition directory")
        if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) {
            throw IOException("Driver history capture directory $dir cannot be created")
        }

        val payload = gson.toJsonTree(payloadOf(event))
        if (!payload.isJsonObject) {
            throw IOException("Driver history capture ${target.name} cannot be serialised")
        }
        val envelope = JsonObject().apply {
            addProperty(FIELD_VERSION, RECORD_VERSION)
            addProperty(FIELD_KIND, partition.kind.name)
            addProperty(FIELD_ENDPOINT, partition.endpoint)
            addProperty(FIELD_OWNER_ID, partition.ownerId)
            addProperty(FIELD_CLIENT_EVENT_ID, clientEventId)
            addProperty(FIELD_QUEUED_AT, queuedAtEpochMillis)
            add(FIELD_PAYLOAD, payload)
            addProperty(FIELD_PAYLOAD_SHA256, sha256Hex(gson.toJson(payload)))
        }
        val bytes = gson.toJson(envelope).toByteArray(Charsets.UTF_8)

        // One small file per record: stage it, fsync it, then atomically rename
        // so a crash can never leave a half-written record in place.
        val temp = File.createTempFile("record-", TEMP_SUFFIX, dir)
        try {
            FileOutputStream(temp).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally {
            if (temp.exists()) {
                temp.delete()
            }
        }
    }

    private fun readRecord(
        file: File,
        partition: Partition,
        clientEventId: String
    ): DriverHistoryCaptureRecord {
        val text = try {
            file.readText(Charsets.UTF_8)
        } catch (error: IOException) {
            throw IOException("Driver history capture $file is unreadable", error)
        }
        val envelope = try {
            gson.fromJson(text, StoredEnvelope::class.java)
        } catch (error: Exception) {
            null
        } ?: throw corrupt(file, "the capture envelope is not readable JSON")

        if (envelope.version != RECORD_VERSION) {
            throw corrupt(file, "unsupported capture version ${envelope.version}")
        }
        val storedKind = DriverHistoryCaptureKind.values().firstOrNull { it.name == envelope.kind }
            ?: throw corrupt(file, "unknown capture kind ${envelope.kind}")
        if (storedKind != partition.kind) {
            throw corrupt(file, "record kind $storedKind does not belong to the ${partition.kind} partition")
        }
        if (envelope.endpoint != partition.endpoint) {
            throw corrupt(file, "record endpoint does not belong to the ${partition.endpoint} partition")
        }
        if (envelope.ownerId != partition.ownerId) {
            throw corrupt(file, "record owner does not belong to its owner partition")
        }
        if (clientEventId.isBlank()) {
            throw corrupt(file, "record name does not identify a client event")
        }
        if (envelope.clientEventId != clientEventId) {
            throw corrupt(file, "record identity does not match its file name")
        }
        val queuedAt = envelope.queuedAtEpochMillis
            ?: throw corrupt(file, "record is missing its queue timestamp")
        val payload = envelope.payload ?: throw corrupt(file, "record is missing its payload")
        val storedDigest = envelope.payloadSha256?.takeIf { it.isNotBlank() }
            ?: throw corrupt(file, "record is missing its payload digest")
        if (storedDigest != sha256Hex(gson.toJson(payload))) {
            throw corrupt(file, "record payload does not match its digest")
        }

        val event = try {
            when (storedKind) {
                DriverHistoryCaptureKind.OFFER -> DriverHistoryCaptureEvent.Offer(
                    gson.fromJson(payload, DriverOfferWrite::class.java)
                )
                DriverHistoryCaptureKind.COMPLETED_TRIP -> DriverHistoryCaptureEvent.CompletedTrip(
                    gson.fromJson(payload, DriverCompletedTripWrite::class.java)
                )
            }
        } catch (error: Exception) {
            throw corrupt(file, "record payload cannot be decoded")
        }
        val decodedClientEventId: String? = event.clientEventId
        if (decodedClientEventId != clientEventId) {
            throw corrupt(file, "record payload does not carry its client event id")
        }

        return DriverHistoryCaptureRecord(
            endpoint = partition.endpoint,
            ownerId = partition.ownerId,
            queuedAtEpochMillis = queuedAt,
            event = event
        )
    }

    private fun payloadOf(event: DriverHistoryCaptureEvent): Any = when (event) {
        is DriverHistoryCaptureEvent.Offer -> event.write
        is DriverHistoryCaptureEvent.CompletedTrip -> event.write
    }

    // ------------------------------------------------------------------
    // Validation helpers
    // ------------------------------------------------------------------

    private fun requireEndpoint(endpoint: String): String {
        val normalized = endpoint.trim().trimEnd('/')
        require(normalized.isNotBlank()) { "endpoint must not be blank for a driver history capture" }
        return normalized
    }

    private fun requireOwner(ownerId: String): String {
        val normalized = ownerId.trim()
        require(normalized.isNotBlank()) { "ownerId must not be blank for a driver history capture" }
        return normalized
    }

    private fun requireClientEventId(clientEventId: String): String {
        require(clientEventId.isNotBlank()) { "clientEventId must not be blank for a driver history capture" }
        require(clientEventId == clientEventId.trim()) {
            "clientEventId must not have surrounding whitespace for a driver history capture"
        }
        return clientEventId
    }

    private inline fun <T> resultOf(block: () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (error: Exception) {
            Result.failure(error)
        }

    /** One immutable `(endpoint, owner, kind)` partition inside the store. */
    private data class Partition(
        val endpoint: String,
        val ownerId: String,
        val kind: DriverHistoryCaptureKind
    )

    /** On-disk record shape. Field names are part of the persisted contract. */
    private class StoredEnvelope(
        @SerializedName(FIELD_VERSION) val version: Int = 0,
        @SerializedName(FIELD_KIND) val kind: String? = null,
        @SerializedName(FIELD_ENDPOINT) val endpoint: String? = null,
        @SerializedName(FIELD_OWNER_ID) val ownerId: String? = null,
        @SerializedName(FIELD_CLIENT_EVENT_ID) val clientEventId: String? = null,
        @SerializedName(FIELD_QUEUED_AT) val queuedAtEpochMillis: Long? = null,
        @SerializedName(FIELD_PAYLOAD) val payload: JsonObject? = null,
        @SerializedName(FIELD_PAYLOAD_SHA256) val payloadSha256: String? = null
    )

    private companion object {
        const val RECORD_VERSION = 1
        const val RECORD_SUFFIX = ".json"
        const val TEMP_SUFFIX = ".tmp"

        const val FIELD_VERSION = "version"
        const val FIELD_KIND = "kind"
        const val FIELD_ENDPOINT = "endpoint"
        const val FIELD_OWNER_ID = "owner_id"
        const val FIELD_CLIENT_EVENT_ID = "client_event_id"
        const val FIELD_QUEUED_AT = "queued_at_epoch_millis"
        const val FIELD_PAYLOAD = "payload"
        const val FIELD_PAYLOAD_SHA256 = "payload_sha256"

        const val HEX_DIGITS = "0123456789abcdef"

        /**
         * Filesystem-safe, reversible encoding of a partition or record segment.
         * Encoding keeps hostile ids (slashes, dots, unicode) inside the store.
         */
        fun encodeSegment(value: String): String {
            val bytes = value.toByteArray(Charsets.UTF_8)
            val encoded = StringBuilder(bytes.size * 2)
            bytes.forEach { byte ->
                val unsigned = byte.toInt() and 0xFF
                encoded.append(HEX_DIGITS[unsigned ushr 4])
                encoded.append(HEX_DIGITS[unsigned and 0x0F])
            }
            return encoded.toString()
        }

        fun decodeClientEventId(fileName: String): String? {
            if (!fileName.endsWith(RECORD_SUFFIX)) return null
            val encoded = fileName.removeSuffix(RECORD_SUFFIX)
            if (encoded.isEmpty() || encoded.length % 2 != 0) return null
            val bytes = ByteArray(encoded.length / 2)
            for (index in bytes.indices) {
                val high = hexValue(encoded[index * 2])
                val low = hexValue(encoded[index * 2 + 1])
                if (high < 0 || low < 0) return null
                bytes[index] = ((high shl 4) or low).toByte()
            }
            return String(bytes, Charsets.UTF_8)
        }

        fun hexValue(char: Char): Int = when (char) {
            in '0'..'9' -> char - '0'
            in 'a'..'f' -> char - 'a' + 10
            else -> -1
        }

        fun sha256Hex(value: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            val hex = StringBuilder(digest.size * 2)
            digest.forEach { byte ->
                val unsigned = byte.toInt() and 0xFF
                hex.append(HEX_DIGITS[unsigned ushr 4])
                hex.append(HEX_DIGITS[unsigned and 0x0F])
            }
            return hex.toString()
        }

        fun corrupt(file: File, reason: String): IOException =
            IOException("Driver history capture record $file is corrupt: $reason")
    }
}
