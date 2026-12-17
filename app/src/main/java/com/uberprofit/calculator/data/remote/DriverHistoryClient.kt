package com.uberprofit.calculator.data.remote

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Nearest-to-the-failure classification of a private transport problem (spec S7, task T5).
 *
 * The copyable in-app diagnostic only ever shows one of these allowlisted values, never the text
 * of the underlying throwable, so a hostile or verbose server answer cannot leak into the driver's
 * clipboard.
 */
enum class DriverHistoryFailureClass {
    /** The device could not reach the project host at all. */
    OFFLINE,

    /** The connection broke, stalled or timed out. */
    NETWORK,

    /** The request reached the server but the session was rejected (HTTP 401). */
    AUTH,

    /** The server answered with an error status or an unusable body. */
    SERVER,

    /** Nothing left the device: local configuration, workbook file or destination problem. */
    LOCAL,

    /** Anything the app cannot classify without guessing. */
    UNKNOWN
}

/**
 * Allowlisted PostgREST/Postgres failures the app can tell apart without echoing server text.
 *
 * Only the wire codes listed here are ever retained, so an arbitrary code (and the message that
 * usually travels with it) can never reach the diagnostic.
 */
enum class DriverHistoryPostgrestCode(val label: String, val wireCodes: List<String>) {
    MISSING_TABLE_OR_SCHEMA_CACHE(
        "tabla o caché de esquema",
        listOf("PGRST205", "PGRST204", "PGRST202", "42P01")
    ),
    PERMISSION_DENIED("permiso denegado", listOf("42501"));

    /** The allowlisted wire code that matched [raw], or `null` when it is not recognised. */
    fun wireCodeOf(raw: String?): String? = raw?.takeIf { candidate -> wireCodes.contains(candidate) }

    companion object {
        /** Semantic classification of an allowlisted wire code; `null` for anything else. */
        fun fromWireCode(raw: String?): DriverHistoryPostgrestCode? =
            values().firstOrNull { code -> code.wireCodeOf(raw) != null }
    }
}

/** One private transport call, so a failure can name the stage it broke at. */
enum class DriverHistoryOperation(val wireLabel: String, val label: String) {
    SIGN_IN("auth sign-in", "ingreso de sesión"),
    SIGN_UP("auth sign-up", "registro de cuenta"),
    TOKEN_REFRESH("auth refresh", "renovación de sesión"),
    OFFERS_HEAD("driver_offers head", "cabecera de driver_offers"),
    TRIPS_HEAD("driver_completed_trips head", "cabecera de driver_completed_trips"),
    OFFERS_READ("driver_offers read", "lectura de driver_offers"),
    TRIPS_READ("driver_completed_trips read", "lectura de driver_completed_trips"),
    OFFERS_WRITE("driver_offers write", "subida a driver_offers"),
    TRIPS_WRITE("driver_completed_trips write", "subida a driver_completed_trips"),
    SHIFT_WRITE("driver_shifts write", "guardado de turno")
}

/**
 * Structured, allowlisted transport failure.
 *
 * It is thrown as close as possible to the real failure (connect, status, body parse) and carried
 * unchanged through the export wrappers, so the diagnostics can name the failing operation, the
 * failure class, the HTTP status and an allowlisted PostgREST code without copying any server
 * text: the [message] is built only from app-owned constants plus the status and allowlisted code.
 */
class DriverHistoryTransportException(
    val operation: DriverHistoryOperation,
    val failureClass: DriverHistoryFailureClass,
    val httpStatus: Int? = null,
    val postgrestCode: DriverHistoryPostgrestCode? = null,
    val postgrestWireCode: String? = null,
    message: String
) : IOException(message)

/**
 * Driver-owned Supabase Auth + private history transport (spec S3-S5).
 *
 * This client is the only path that may touch the private `driver_offers` and
 * `driver_completed_trips` tables. It is deliberately separate from the legacy
 * [SupabaseClient] so that the old APK cutover stays a separate change.
 *
 * Safety properties:
 *  * Credentials and bearer tokens are only ever sent over HTTPS to the exact
 *    project endpoint that issued the session; redirects are never followed and
 *    the base URL is never rewritten implicitly.
 *  * A [DriverHistorySession] is bound to the endpoint that issued it, so a
 *    session can never be replayed against a different (or reconfigured) host.
 *  * Every private call requires a session; unauthenticated access is a local
 *    error and produces no request at all.
 *  * Reads are keyset paginated by `id` (optionally bounded by a snapshot max id)
 *    and report `nextCursor`, so history is never silently truncated.
 *  * Writes are idempotent per `(owner_id, client_event_id)` and never send
 *    `owner_id`; the server assigns the owner from the authenticated session.
 *  * No tokens, passwords or response payloads are logged or echoed in errors.
 */
class DriverHistoryClient(
    private val config: SupabaseConfig,
    httpClient: OkHttpClient = defaultHttpClient(),
    private val gson: Gson = Gson()
) {

    /**
     * Derived call factory: redirects stay disabled even if the injected client
     * would follow them, because a redirect on an authenticated call would leak
     * the bearer token to another host.
     */
    private val callFactory: Call.Factory = httpClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    // ------------------------------------------------------------------
    // Authentication
    // ------------------------------------------------------------------

    suspend fun signInWithPassword(
        email: String,
        password: String,
        nowEpochSeconds: Long = currentEpochSeconds()
    ): Result<DriverHistorySession> = withContext(Dispatchers.IO) {
        resultOf {
            val baseUrl = requireBaseUrl()
            requireCredentials(email, password)
            val request = jsonPost(
                url = "$baseUrl/auth/v1/token?grant_type=password",
                body = mapOf("email" to email.trim(), "password" to password)
            )
            val body = execute(request, DriverHistoryOperation.SIGN_IN)
            parseSession(body, baseUrl, nowEpochSeconds)
                ?: throw IllegalStateException("Supabase sign-in response did not contain a session")
        }
    }

    /**
     * Registers a driver account. Projects with e-mail confirmation enabled do
     * not return a session, which is reported as
     * [DriverHistoryRegistration.ConfirmationPending] instead of a success.
     */
    suspend fun registerAccount(
        email: String,
        password: String,
        nowEpochSeconds: Long = currentEpochSeconds()
    ): Result<DriverHistoryRegistration> = withContext(Dispatchers.IO) {
        resultOf {
            val baseUrl = requireBaseUrl()
            requireCredentials(email, password)
            val request = jsonPost(
                url = "$baseUrl/auth/v1/signup",
                body = mapOf("email" to email.trim(), "password" to password)
            )
            val body = execute(request, DriverHistoryOperation.SIGN_UP)
            registrationFrom(body, baseUrl, nowEpochSeconds, fallbackEmail = email.trim())
        }
    }

    /** Explicit refresh: the caller decides when to rotate an expiring session. */
    suspend fun refreshSession(
        session: DriverHistorySession,
        nowEpochSeconds: Long = currentEpochSeconds()
    ): Result<DriverHistorySession> = withContext(Dispatchers.IO) {
        resultOf {
            val baseUrl = requireBoundEndpoint(session)
            require(session.refreshToken.isNotBlank()) { "Supabase session has no refresh token" }
            val request = jsonPost(
                url = "$baseUrl/auth/v1/token?grant_type=refresh_token",
                body = mapOf("refresh_token" to session.refreshToken)
            )
            val body = execute(request, DriverHistoryOperation.TOKEN_REFRESH)
            parseSession(
                body = body,
                endpoint = baseUrl,
                nowEpochSeconds = nowEpochSeconds,
                fallbackUserId = session.userId,
                fallbackEmail = session.email
            ) ?: throw IllegalStateException("Supabase token refresh response did not contain a session")
        }
    }

    // ------------------------------------------------------------------
    // Private, owner-scoped reads
    // ------------------------------------------------------------------

    suspend fun fetchOffers(
        session: DriverHistorySession,
        pageSize: Int = DEFAULT_PAGE_SIZE,
        afterId: String? = null,
        snapshotMaxId: String? = null
    ): Result<DriverHistoryPage<DriverOfferRow>> = withContext(Dispatchers.IO) {
        resultOf {
            fetchPage(
                session = session,
                table = DriverHistoryTable.OFFERS,
                pageSize = pageSize,
                afterId = afterId,
                snapshotMaxId = snapshotMaxId,
                parse = { body -> parseRows<DriverOfferRow>(body) },
                idOf = { row -> row.id }
            )
        }
    }

    suspend fun fetchCompletedTrips(
        session: DriverHistorySession,
        pageSize: Int = DEFAULT_PAGE_SIZE,
        afterId: String? = null,
        snapshotMaxId: String? = null
    ): Result<DriverHistoryPage<DriverCompletedTripRow>> = withContext(Dispatchers.IO) {
        resultOf {
            fetchPage(
                session = session,
                table = DriverHistoryTable.COMPLETED_TRIPS,
                pageSize = pageSize,
                afterId = afterId,
                snapshotMaxId = snapshotMaxId,
                parse = { body -> parseRows<DriverCompletedTripRow>(body) },
                idOf = { row -> row.id }
            )
        }
    }

    /** Most recent private offers for the signed-in owner, newest first, bounded by [limit]. */
    suspend fun fetchRecentOffers(
        session: DriverHistorySession,
        limit: Int
    ): Result<List<DriverOfferRow>> = withContext(Dispatchers.IO) {
        resultOf {
            fetchRecentRows(session, DriverHistoryTable.OFFERS, limit, DriverOfferRow::ownerId) { body ->
                parseRows<DriverOfferRow>(body)
            }
        }
    }

    /** Most recent private completed trips for the signed-in owner, newest first, bounded by [limit]. */
    suspend fun fetchRecentCompletedTrips(
        session: DriverHistorySession,
        limit: Int
    ): Result<List<DriverCompletedTripRow>> = withContext(Dispatchers.IO) {
        resultOf {
            fetchRecentRows(session, DriverHistoryTable.COMPLETED_TRIPS, limit, DriverCompletedTripRow::ownerId) { body ->
                parseRows<DriverCompletedTripRow>(body)
            }
        }
    }

    private fun <T> fetchRecentRows(
        session: DriverHistorySession,
        table: DriverHistoryTable,
        limit: Int,
        ownerOf: (T) -> String?,
        parse: (String) -> List<T>
    ): List<T> {
        require(limit in 1..MAX_PAGE_SIZE) { "limit must be between 1 and $MAX_PAGE_SIZE" }
        val baseUrl = requireAuthenticatedEndpoint(session)
        val url = restUrl(baseUrl, table).newBuilder()
            .addQueryParameter("select", table.selectColumns)
            .addQueryParameter("order", "created_at.desc")
            .addQueryParameter("limit", limit.toString())
            .build()
        val body = execute(authenticatedGet(url, session.accessToken), readOperation(table))
        val rows = parse(body)
        if (rows.any { ownerOf(it) != session.userId }) {
            throw IllegalStateException("Supabase ${table.restPath} returned a row owned by another account")
        }
        return rows
    }

    /**
     * Newest row id in [table], used to pin a bounded snapshot before paging an
     * export so rows written during the export cannot shift the pages.
     */
    suspend fun fetchSnapshotHead(
        session: DriverHistorySession,
        table: DriverHistoryTable
    ): Result<String?> = withContext(Dispatchers.IO) {
        resultOf {
            val baseUrl = requireAuthenticatedEndpoint(session)
            val url = restUrl(baseUrl, table).newBuilder()
                .addQueryParameter("select", "id")
                .addQueryParameter("order", "id.desc")
                .addQueryParameter("limit", "1")
                .build()
            val operation = headOperation(table)
            val body = execute(authenticatedGet(url, session.accessToken), operation)
            val rows: List<SnapshotHeadRow> = try {
                parseRows<SnapshotHeadRow>(body)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (malformed: Exception) {
                throw malformedFailure(operation)
            }
            rows.firstOrNull()?.id?.takeIf { it.isNotBlank() }
        }
    }

    // ------------------------------------------------------------------
    // Idempotent private writes
    // ------------------------------------------------------------------

    suspend fun recordOffer(
        session: DriverHistorySession,
        write: DriverOfferWrite
    ): Result<Unit> = withContext(Dispatchers.IO) {
        resultOf {
            require(write.clientEventId.isNotBlank()) {
                "clientEventId must not be blank for idempotent driver history writes"
            }
            insertRow(session, DriverHistoryTable.OFFERS, write)
        }
    }

    suspend fun recordCompletedTrip(
        session: DriverHistorySession,
        write: DriverCompletedTripWrite
    ): Result<Unit> = withContext(Dispatchers.IO) {
        resultOf {
            require(write.clientEventId.isNotBlank()) {
                "clientEventId must not be blank for idempotent driver history writes"
            }
            insertRow(session, DriverHistoryTable.COMPLETED_TRIPS, write)
        }
    }

    suspend fun upsertDriverShift(
        session: DriverHistorySession,
        write: DriverShiftWrite
    ): Result<Unit> = withContext(Dispatchers.IO) {
        resultOf {
            val baseUrl = requireAuthenticatedEndpoint(session)
            val url = "$baseUrl/rest/v1/driver_shifts".toHttpUrlOrNull()
                ?: throw IllegalStateException("Supabase project URL cannot be combined with the REST path")
            val target = url.newBuilder()
                .addQueryParameter("on_conflict", "owner_id,date")
                .build()
            val payload = linkedMapOf<String, Any?>(
                "owner_id" to session.userId,
                "date" to write.date,
                "initial_odometer_km" to write.initialOdometerKm,
                "fuel_expense_cash" to write.fuelExpenseCash,
                "notes" to write.notes,
                "app_version" to write.appVersion,
                "device_info" to write.deviceInfo,
                "updated_at" to java.time.Instant.now().toString()
            )
            val request = Request.Builder()
                .url(target)
                .addHeader("apikey", config.supabaseAnonKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .addHeader("Content-Type", "application/json")
                .addHeader("Prefer", "resolution=merge-duplicates,return=minimal")
                .post(gson.toJson(payload).toRequestBody(jsonMediaType))
                .build()
            executeWithoutBody(request, DriverHistoryOperation.SHIFT_WRITE)
        }
    }

    suspend fun rateCompletedTrip(
        session: DriverHistorySession,
        startedAtIso: String,
        completedAtIso: String,
        rating: Int,
        reason: String?,
        comment: String?,
        paymentMatch: String,
        actualPay: Double? = null
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        resultOf {
            require(rating in 1..5) { "rating must be between 1 and 5" }
            require(startedAtIso.isNotBlank() && completedAtIso.isNotBlank()) {
                "completed trip timestamps must not be blank"
            }
            val baseUrl = requireAuthenticatedEndpoint(session)
            val url = restUrl(baseUrl, DriverHistoryTable.COMPLETED_TRIPS).newBuilder()
                .addQueryParameter("started_at", "eq.$startedAtIso")
                .addQueryParameter("completed_at", "eq.$completedAtIso")
                .addQueryParameter("select", "id")
                .build()
            val payload = mutableMapOf<String, Any?>(
                "driver_rating" to rating,
                "rating_reason" to reason,
                "rating_comment" to comment,
                "payment_match" to paymentMatch
            ).apply {
                if (actualPay != null) put("actual_pay", actualPay)
            }
            val request = Request.Builder()
                .url(url)
                .addHeader("apikey", config.supabaseAnonKey)
                .addHeader("Authorization", "Bearer ${session.accessToken}")
                .addHeader("Content-Type", "application/json")
                .addHeader("Prefer", "return=representation")
                .patch(gson.toJson(payload).toRequestBody(jsonMediaType))
                .build()
            val body = execute(request, DriverHistoryOperation.TRIPS_WRITE)
            parseRows<SnapshotHeadRow>(body).isNotEmpty()
        }
    }

    // ------------------------------------------------------------------
    // Request plumbing
    // ------------------------------------------------------------------

    /**
     * Normalised, validated project endpoint. Rejects anything that could send
     * credentials somewhere unexpected: non-HTTPS, embedded user info, or a
     * query/fragment that could silently rewrite the target.
     */
    private fun requireBaseUrl(): String {
        if (!config.isConfigured) throw IllegalStateException("Supabase URL or Anon Key is missing")
        val parsed = config.supabaseUrl.trim().toHttpUrlOrNull()
            ?: throw IllegalStateException("Supabase project URL is not a valid http(s) URL")
        if (!parsed.isHttps) throw IllegalStateException("Supabase project URL must use https")
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
            throw IllegalStateException("Supabase project URL must not embed credentials")
        }
        if (parsed.encodedQuery != null || parsed.encodedFragment != null) {
            throw IllegalStateException("Supabase project URL must not contain a query or fragment")
        }
        return parsed.toString().trimEnd('/')
    }

    private fun requireBoundEndpoint(session: DriverHistorySession): String {
        val configured = requireBaseUrl()
        if (session.endpoint.isBlank()) throw IllegalStateException("Supabase session has no bound endpoint")
        if (session.endpoint != configured) {
            throw IllegalStateException(
                "Supabase session belongs to ${session.endpoint} but the configured project is $configured"
            )
        }
        return session.endpoint
    }

    private fun requireAuthenticatedEndpoint(session: DriverHistorySession): String {
        val endpoint = requireBoundEndpoint(session)
        if (session.accessToken.isBlank()) {
            throw IllegalStateException("Supabase session is not authenticated")
        }
        return endpoint
    }

    private fun requireCredentials(email: String, password: String) {
        require(email.isNotBlank()) { "email must not be blank" }
        require(password.isNotBlank()) { "password must not be blank" }
    }

    private fun jsonPost(url: String, body: Any): Request {
        val target = url.toHttpUrlOrNull()
            ?: throw IllegalStateException("Supabase auth endpoint is not a valid URL")
        return Request.Builder()
            .url(target)
            .addHeader("apikey", config.supabaseAnonKey)
            .addHeader("Content-Type", "application/json")
            .post(gson.toJson(body).toRequestBody(jsonMediaType))
            .build()
    }

    private fun authenticatedGet(url: HttpUrl, accessToken: String): Request =
        Request.Builder()
            .url(url)
            .addHeader("apikey", config.supabaseAnonKey)
            .addHeader("Authorization", "Bearer $accessToken")
            .get()
            .build()

    private fun restUrl(baseUrl: String, table: DriverHistoryTable): HttpUrl =
        "$baseUrl/rest/v1/${table.restPath}".toHttpUrlOrNull()
            ?: throw IllegalStateException("Supabase project URL cannot be combined with the REST path")

    private fun <T> fetchPage(
        session: DriverHistorySession,
        table: DriverHistoryTable,
        pageSize: Int,
        afterId: String?,
        snapshotMaxId: String?,
        parse: (String) -> List<T>,
        idOf: (T) -> String
    ): DriverHistoryPage<T> {
        require(pageSize in 1..MAX_PAGE_SIZE) { "pageSize must be between 1 and $MAX_PAGE_SIZE" }
        require(afterId == null || afterId.isNotBlank()) { "afterId must not be blank" }
        require(snapshotMaxId == null || snapshotMaxId.isNotBlank()) { "snapshotMaxId must not be blank" }

        val baseUrl = requireAuthenticatedEndpoint(session)
        val url = restUrl(baseUrl, table).newBuilder()
            .addQueryParameter("select", table.selectColumns)
            .addQueryParameter("order", "id.asc")
            .addQueryParameter("limit", (pageSize + 1).toString())
            .apply {
                afterId?.let { addQueryParameter("id", "gt.$it") }
                snapshotMaxId?.let { addQueryParameter("id", "lte.$it") }
            }
            .build()

        val operation = readOperation(table)
        val body = execute(authenticatedGet(url, session.accessToken), operation)
        val rows = try {
            parse(body)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (malformed: Exception) {
            throw malformedFailure(operation)
        }
        val hasMore = rows.size > pageSize
        val pageRows = if (hasMore) rows.subList(0, pageSize) else rows
        pageRows.forEach { row ->
            if (idOf(row).isBlank()) {
                throw IllegalStateException("Supabase ${table.restPath} row is missing its id")
            }
        }
        val nextCursor = if (hasMore) idOf(pageRows.last()) else null
        return DriverHistoryPage(rows = pageRows.toList(), nextCursor = nextCursor)
    }

    private fun insertRow(session: DriverHistorySession, table: DriverHistoryTable, write: Any) {
        val baseUrl = requireAuthenticatedEndpoint(session)
        val url = restUrl(baseUrl, table).newBuilder()
            .addQueryParameter("on_conflict", "owner_id,client_event_id")
            .build()
        val request = Request.Builder()
            .url(url)
            .addHeader("apikey", config.supabaseAnonKey)
            .addHeader("Authorization", "Bearer ${session.accessToken}")
            .addHeader("Content-Type", "application/json")
            // The migration grants INSERT only (no UPDATE), so idempotency must
            // be a duplicate-ignoring insert rather than an upsert.
            .addHeader("Prefer", "resolution=ignore-duplicates,return=minimal")
            .post(gson.toJson(write).toRequestBody(jsonMediaType))
            .build()
        executeWithoutBody(request, writeOperation(table))
    }

    private fun readOperation(table: DriverHistoryTable): DriverHistoryOperation = when (table) {
        DriverHistoryTable.OFFERS -> DriverHistoryOperation.OFFERS_READ
        DriverHistoryTable.COMPLETED_TRIPS -> DriverHistoryOperation.TRIPS_READ
    }

    private fun headOperation(table: DriverHistoryTable): DriverHistoryOperation = when (table) {
        DriverHistoryTable.OFFERS -> DriverHistoryOperation.OFFERS_HEAD
        DriverHistoryTable.COMPLETED_TRIPS -> DriverHistoryOperation.TRIPS_HEAD
    }

    private fun writeOperation(table: DriverHistoryTable): DriverHistoryOperation = when (table) {
        DriverHistoryTable.OFFERS -> DriverHistoryOperation.OFFERS_WRITE
        DriverHistoryTable.COMPLETED_TRIPS -> DriverHistoryOperation.TRIPS_WRITE
    }

    private fun execute(request: Request, operation: DriverHistoryOperation): String {
        val response = try {
            callFactory.newCall(request).execute()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (broken: IOException) {
            throw networkFailure(operation, broken)
        }
        response.use { answered ->
            requireHealthy(answered, operation)
            val body = answered.body?.string().orEmpty()
            if (body.isBlank()) throw serializationFailure(operation, "empty response body")
            return body
        }
    }

    private fun executeWithoutBody(request: Request, operation: DriverHistoryOperation) {
        val response = try {
            callFactory.newCall(request).execute()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (broken: IOException) {
            throw networkFailure(operation, broken)
        }
        response.use { answered -> requireHealthy(answered, operation) }
    }

    private fun requireHealthy(response: okhttp3.Response, operation: DriverHistoryOperation) {
        if (response.isRedirect || response.code in 300..399) {
            throw DriverHistoryTransportException(
                operation = operation,
                failureClass = DriverHistoryFailureClass.SERVER,
                httpStatus = response.code,
                message = "${operation.wireLabel} failed: redirects are not allowed (HTTP ${response.code})"
            )
        }
        if (response.isSuccessful) return
        val rawCode = errorCode(response)
        val postgrestCode = DriverHistoryPostgrestCode.fromWireCode(rawCode)
        val wireCode = postgrestCode?.wireCodeOf(rawCode)
        val failureClass = if (response.code == 401) {
            DriverHistoryFailureClass.AUTH
        } else {
            DriverHistoryFailureClass.SERVER
        }
        throw DriverHistoryTransportException(
            operation = operation,
            failureClass = failureClass,
            httpStatus = response.code,
            postgrestCode = postgrestCode,
            postgrestWireCode = wireCode,
            message = "${operation.wireLabel} failed: HTTP ${response.code}" +
                (wireCode?.let { " ($it)" }.orEmpty())
        )
    }

    /**
     * Allowlist candidate error code from a bounded peek at the error body. The body is never
     * retained, logged or copied: only a code that matches [DriverHistoryPostgrestCode] survives.
     */
    private fun errorCode(response: okhttp3.Response): String? {
        val body = runCatching { response.peekBody(MAX_ERROR_BODY_BYTES).string() }.getOrNull()
            ?: return null
        if (body.isBlank()) return null
        val payload = runCatching { gson.fromJson(body, JsonObject::class.java) }.getOrNull()
            ?: return null
        return runCatching {
            payload.get("code")?.takeIf { it.isJsonPrimitive }?.asString
        }.getOrNull()
    }

    private fun networkFailure(
        operation: DriverHistoryOperation,
        cause: IOException
    ): DriverHistoryTransportException {
        val failureClass = when (cause) {
            is UnknownHostException, is ConnectException, is NoRouteToHostException ->
                DriverHistoryFailureClass.OFFLINE
            is SocketTimeoutException, is InterruptedIOException ->
                DriverHistoryFailureClass.NETWORK
            else -> DriverHistoryFailureClass.NETWORK
        }
        val detail = when (failureClass) {
            DriverHistoryFailureClass.OFFLINE -> "host unreachable"
            else -> "network error"
        }
        return DriverHistoryTransportException(
            operation = operation,
            failureClass = failureClass,
            message = "${operation.wireLabel} failed: $detail"
        )
    }

    private fun serializationFailure(
        operation: DriverHistoryOperation,
        detail: String
    ): DriverHistoryTransportException = DriverHistoryTransportException(
        operation = operation,
        failureClass = DriverHistoryFailureClass.SERVER,
        message = "${operation.wireLabel} failed: $detail"
    )

    private fun malformedFailure(operation: DriverHistoryOperation) =
        serializationFailure(operation, "malformed response")

    // ------------------------------------------------------------------
    // Response parsing (never echoes payload contents in errors)
    // ------------------------------------------------------------------

    private inline fun <reified T> parseRows(body: String): List<T> =
        gson.fromJson<List<T>>(body, object : TypeToken<List<T>>() {}.type).orEmpty()

    private fun parseSession(
        body: String,
        endpoint: String,
        nowEpochSeconds: Long,
        fallbackUserId: String? = null,
        fallbackEmail: String? = null
    ): DriverHistorySession? {
        val payload = runCatching { gson.fromJson(body, JsonObject::class.java) }.getOrNull() ?: return null
        val accessToken = payload.stringOrNull("access_token") ?: return null
        val refreshToken = payload.stringOrNull("refresh_token") ?: return null
        val user = payload.objectOrNull("user")
        val userId = payload.stringOrNull("id") ?: user?.stringOrNull("id") ?: fallbackUserId ?: return null
        val email = user?.stringOrNull("email") ?: payload.stringOrNull("email") ?: fallbackEmail
        val expiresIn = payload.longOrNull("expires_in")?.takeIf { it > 0 } ?: DEFAULT_EXPIRES_IN_SECONDS
        return DriverHistorySession(
            endpoint = endpoint,
            userId = userId,
            email = email,
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresAtEpochSeconds = nowEpochSeconds + expiresIn
        )
    }

    private fun registrationFrom(
        body: String,
        endpoint: String,
        nowEpochSeconds: Long,
        fallbackEmail: String
    ): DriverHistoryRegistration {
        val payload = runCatching { gson.fromJson(body, JsonObject::class.java) }.getOrNull()
            ?: throw IllegalStateException("Supabase sign-up response was not a JSON object")
        parseSession(
            body = body,
            endpoint = endpoint,
            nowEpochSeconds = nowEpochSeconds,
            fallbackEmail = fallbackEmail
        )?.let { return DriverHistoryRegistration.SignedIn(it) }

        val user = payload.objectOrNull("user")
        val email = user?.stringOrNull("email") ?: payload.stringOrNull("email") ?: fallbackEmail
        val confirmationPending = payload.stringOrNull("id") != null ||
            user?.stringOrNull("id") != null ||
            payload.has("confirmation_sent_at") ||
            user?.has("confirmation_sent_at") == true
        if (!confirmationPending) {
            throw IllegalStateException("Supabase sign-up response did not confirm or sign in the account")
        }
        return DriverHistoryRegistration.ConfirmationPending(email)
    }

    private inline fun <T> resultOf(block: () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }

    private data class SnapshotHeadRow(val id: String = "")

    companion object {
        const val DEFAULT_PAGE_SIZE = 200
        const val MAX_PAGE_SIZE = 1_000

        /** Hard bound for the error-body peek that looks for an allowlisted PostgREST code. */
        private const val MAX_ERROR_BODY_BYTES = 4_096L

        private val sharedHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()
        }

        fun defaultHttpClient(): OkHttpClient = sharedHttpClient
    }
}

/** Snapshot of a signed-in Supabase driver account, bound to the project that issued it. */
data class DriverHistorySession(
    val endpoint: String,
    val userId: String,
    val email: String?,
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochSeconds: Long
) {
    fun isExpired(nowEpochSeconds: Long = currentEpochSeconds()): Boolean =
        nowEpochSeconds >= expiresAtEpochSeconds

    /** Redacted on purpose: sessions must never leak tokens through logs or crashes. */
    override fun toString(): String =
        "DriverHistorySession(endpoint=$endpoint, userId=$userId, email=$email, " +
            "accessToken=***, refreshToken=***, expiresAtEpochSeconds=$expiresAtEpochSeconds)"
}

/** Result of registering an account: either a live session or a pending e-mail confirmation. */
sealed interface DriverHistoryRegistration {
    data class SignedIn(val session: DriverHistorySession) : DriverHistoryRegistration
    data class ConfirmationPending(val email: String) : DriverHistoryRegistration
}

/** One page of private driver history. `nextCursor` is null only when the history is complete. */
data class DriverHistoryPage<T>(
    val rows: List<T>,
    val nextCursor: String?
)

/** Private, owner-scoped tables that replace legacy public history for signed-in drivers. */
enum class DriverHistoryTable(val restPath: String, internal val selectColumns: String) {
    OFFERS(
        restPath = "driver_offers",
        selectColumns = "id,owner_id,client_event_id,local_id,timestamp,created_at,raw_text,fare," +
            "pickup_distance_km,pickup_duration_min,trip_distance_km,trip_duration_min," +
            "total_distance_km,total_duration_min,operating_cost,net_profit,margin_percentage," +
            "net_rate_per_km,hourly_rate,category,is_profitable"
    ),
    COMPLETED_TRIPS(
        restPath = "driver_completed_trips",
        selectColumns = "id,owner_id,client_event_id,created_at,started_at,completed_at," +
            "estimated_pay,actual_pay,estimated_distance_km,estimated_duration_min," +
            "actual_duration_min,profit_category,driver_verdict,driver_notes," +
            "offer_raw_text,app_version,device_info," +
            "driver_rating,rating_reason,rating_comment,payment_match"
    )
}

data class DriverOfferRow(
    val id: String = "",
    @SerializedName("owner_id") val ownerId: String? = null,
    @SerializedName("client_event_id") val clientEventId: String? = null,
    @SerializedName("local_id") val localId: Long? = null,
    @SerializedName("timestamp") val timestamp: Long? = null,
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("raw_text") val rawText: String? = null,
    val fare: Double? = null,
    @SerializedName("pickup_distance_km") val pickupDistanceKm: Double? = null,
    @SerializedName("pickup_duration_min") val pickupDurationMin: Int? = null,
    @SerializedName("trip_distance_km") val tripDistanceKm: Double? = null,
    @SerializedName("trip_duration_min") val tripDurationMin: Int? = null,
    @SerializedName("total_distance_km") val totalDistanceKm: Double? = null,
    @SerializedName("total_duration_min") val totalDurationMin: Int? = null,
    @SerializedName("operating_cost") val operatingCost: Double? = null,
    @SerializedName("net_profit") val netProfit: Double? = null,
    @SerializedName("margin_percentage") val marginPercentage: Double? = null,
    @SerializedName("net_rate_per_km") val netRatePerKm: Double? = null,
    @SerializedName("hourly_rate") val hourlyRate: Double? = null,
    val category: String = "",
    @SerializedName("is_profitable") val isProfitable: Boolean? = null
)

data class DriverCompletedTripRow(
    val id: String = "",
    @SerializedName("owner_id") val ownerId: String? = null,
    @SerializedName("client_event_id") val clientEventId: String? = null,
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("started_at") val startedAt: String? = null,
    @SerializedName("completed_at") val completedAt: String? = null,
    @SerializedName("estimated_pay") val estimatedPay: Double? = null,
    @SerializedName("actual_pay") val actualPay: Double? = null,
    @SerializedName("estimated_distance_km") val estimatedDistanceKm: Double? = null,
    @SerializedName("estimated_duration_min") val estimatedDurationMin: Int? = null,
    @SerializedName("actual_duration_min") val actualDurationMin: Int? = null,
    @SerializedName("profit_category") val profitCategory: String = "",
    @SerializedName("driver_verdict") val driverVerdict: String? = null,
    @SerializedName("driver_notes") val driverNotes: String? = null,
    @SerializedName("offer_raw_text") val offerRawText: String? = null,
    @SerializedName("app_version") val appVersion: String? = null,
    @SerializedName("device_info") val deviceInfo: String? = null,
    @SerializedName("driver_rating") val driverRating: Int? = null,
    @SerializedName("rating_reason") val ratingReason: String? = null,
    @SerializedName("rating_comment") val ratingComment: String? = null,
    @SerializedName("payment_match") val paymentMatch: String? = null
)

/** Owner-scoped driver shift write. `owner_id` is supplied by the authenticated session. */
data class DriverShiftWrite(
    @SerializedName("date") val date: String,
    @SerializedName("initial_odometer_km") val initialOdometerKm: Double? = null,
    @SerializedName("fuel_expense_cash") val fuelExpenseCash: Double? = null,
    @SerializedName("notes") val notes: String? = null,
    @SerializedName("app_version") val appVersion: String? = null,
    @SerializedName("device_info") val deviceInfo: String? = null
)

/** Offer row to insert. `owner_id` is deliberately absent: the server assigns it from the session. */
data class DriverOfferWrite(
    @SerializedName("client_event_id") val clientEventId: String,
    @SerializedName("timestamp") val timestamp: Long,
    @SerializedName("fare") val fare: Double,
    @SerializedName("total_distance_km") val totalDistanceKm: Double,
    @SerializedName("total_duration_min") val totalDurationMin: Int,
    @SerializedName("operating_cost") val operatingCost: Double,
    @SerializedName("net_profit") val netProfit: Double,
    @SerializedName("margin_percentage") val marginPercentage: Double,
    @SerializedName("net_rate_per_km") val netRatePerKm: Double,
    @SerializedName("hourly_rate") val hourlyRate: Double,
    @SerializedName("category") val category: String,
    @SerializedName("is_profitable") val isProfitable: Boolean,
    @SerializedName("pickup_distance_km") val pickupDistanceKm: Double? = null,
    @SerializedName("pickup_duration_min") val pickupDurationMin: Int? = null,
    @SerializedName("trip_distance_km") val tripDistanceKm: Double? = null,
    @SerializedName("trip_duration_min") val tripDurationMin: Int? = null,
    @SerializedName("raw_text") val rawText: String? = null,
    @SerializedName("local_id") val localId: Long? = null,
    @SerializedName("created_at") val createdAt: String? = null
)

/** Completed-trip row to insert. `owner_id` is deliberately absent: the server assigns it. */
data class DriverCompletedTripWrite(
    @SerializedName("client_event_id") val clientEventId: String,
    @SerializedName("estimated_pay") val estimatedPay: Double,
    @SerializedName("actual_pay") val actualPay: Double,
    @SerializedName("estimated_distance_km") val estimatedDistanceKm: Double,
    @SerializedName("estimated_duration_min") val estimatedDurationMin: Int,
    @SerializedName("actual_duration_min") val actualDurationMin: Int,
    @SerializedName("profit_category") val profitCategory: String,
    @SerializedName("started_at") val startedAt: String? = null,
    @SerializedName("completed_at") val completedAt: String? = null,
    @SerializedName("driver_verdict") val driverVerdict: String? = null,
    @SerializedName("driver_notes") val driverNotes: String? = null,
    @SerializedName("offer_raw_text") val offerRawText: String? = null,
    @SerializedName("app_version") val appVersion: String? = null,
    @SerializedName("device_info") val deviceInfo: String? = null
)

private const val DEFAULT_EXPIRES_IN_SECONDS = 3_600L

private fun currentEpochSeconds(): Long = System.currentTimeMillis() / 1_000L

private fun JsonObject.stringOrNull(name: String): String? =
    get(name)
        ?.takeIf { it.isJsonPrimitive }
        ?.let { primitive -> runCatching { primitive.asString }.getOrNull() }
        ?.takeIf { it.isNotBlank() }

private fun JsonObject.longOrNull(name: String): Long? =
    get(name)
        ?.takeIf { it.isJsonPrimitive }
        ?.let { primitive -> runCatching { primitive.asLong }.getOrNull() }

private fun JsonObject.objectOrNull(name: String): JsonObject? =
    get(name)?.takeIf { it.isJsonObject }?.asJsonObject
