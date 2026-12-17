package com.uberprofit.calculator.data.remote

import kotlinx.coroutines.runBlocking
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.UnknownHostException

/**
 * Deterministic, network-free tests for the driver-scoped Supabase transport.
 *
 * Every request is served by an in-process interceptor that records the exact
 * request and returns a canned response, so nothing ever reaches a socket.
 */
class DriverHistoryClientTest {

    private val transport = FakeTransport()

    private fun client(
        projectUrl: String = PROJECT_URL,
        anonKey: String = ANON_KEY
    ) = DriverHistoryClient(
        SupabaseConfig(supabaseUrl = projectUrl, supabaseAnonKey = anonKey),
        OkHttpClient.Builder().addInterceptor(transport.interceptor).build()
    )

    private fun session(
        endpoint: String = PROJECT_URL,
        accessToken: String = ACCESS_TOKEN,
        refreshToken: String = REFRESH_TOKEN,
        userId: String = "user-1",
        email: String? = "driver@example.com"
    ) = DriverHistorySession(
        endpoint = endpoint,
        userId = userId,
        email = email,
        accessToken = accessToken,
        refreshToken = refreshToken,
        expiresAtEpochSeconds = 9_999_999_999L
    )

    private fun offerJson(id: String, clientEventId: String = "evt-$id") = """
        {
          "id":"$id",
          "owner_id":"user-1",
          "client_event_id":"$clientEventId",
          "local_id":7,
          "timestamp":1700000000000,
          "created_at":"2026-12-04T09:30:00.000Z",
          "raw_text":"UberX 12.50",
          "fare":12.5,
          "pickup_distance_km":1.2,
          "pickup_duration_min":3,
          "trip_distance_km":8.4,
          "trip_duration_min":21,
          "total_distance_km":9.6,
          "total_duration_min":24,
          "operating_cost":4.1,
          "net_profit":8.4,
          "margin_percentage":67.2,
          "net_rate_per_km":0.86,
          "hourly_rate":21.0,
          "category":"BUENA",
          "is_profitable":true
        }
    """.trimIndent()

    private fun completedTripJson(id: String, clientEventId: String = "trip-$id") = """
        {
          "id":"$id",
          "owner_id":"user-1",
          "client_event_id":"$clientEventId",
          "created_at":"2026-12-04T09:30:00.000Z",
          "started_at":"2026-12-04T09:00:00.000Z",
          "completed_at":"2026-12-04T09:26:00.000Z",
          "estimated_pay":11.0,
          "actual_pay":12.5,
          "estimated_distance_km":9.0,
          "estimated_duration_min":22,
          "actual_duration_min":26,
          "profit_category":"BUENA",
          "driver_verdict":"OK",
          "driver_notes":"aceptado",
          "offer_raw_text":"UberX 12.50",
          "app_version":"1.0.197",
          "device_info":"test-device"
        }
    """.trimIndent()

    private fun offerWrite(clientEventId: String = "evt-1") = DriverOfferWrite(
        clientEventId = clientEventId,
        timestamp = 1_700_000_000_000L,
        fare = 12.5,
        totalDistanceKm = 9.6,
        totalDurationMin = 24,
        operatingCost = 4.1,
        netProfit = 8.4,
        marginPercentage = 67.2,
        netRatePerKm = 0.86,
        hourlyRate = 21.0,
        category = "BUENA",
        isProfitable = true,
        rawText = "UberX 12.50"
    )

    private fun completedTripWrite(clientEventId: String = "trip-1") = DriverCompletedTripWrite(
        clientEventId = clientEventId,
        estimatedPay = 11.0,
        actualPay = 12.5,
        estimatedDistanceKm = 9.0,
        estimatedDurationMin = 22,
        actualDurationMin = 26,
        profitCategory = "BUENA",
        startedAt = "2026-12-04T09:00:00.000Z",
        completedAt = "2026-12-04T09:26:00.000Z",
        appVersion = "1.0.197",
        deviceInfo = "test-device"
    )

    // ---------------------------------------------------------------
    // Email/password authentication
    // ---------------------------------------------------------------

    @Test
    fun `sign in posts password grant over https and parses the session`() = runBlocking {
        transport.reply = { FakeTransport.Reply(200, sessionJson()) }

        val result = client().signInWithPassword("driver@example.com", "s3cret", nowEpochSeconds = 1_000)

        val parsed = result.getOrThrow()
        val request = transport.recorded.single()
        assertEquals("POST", request.method)
        assertEquals("$PROJECT_URL/auth/v1/token?grant_type=password", request.url.toString())
        assertEquals(ANON_KEY, request.headers["apikey"])
        assertTrue(request.headers["Content-Type"].orEmpty().startsWith("application/json"))
        assertTrue(request.body.contains("\"email\":\"driver@example.com\""))
        assertTrue(request.body.contains("\"password\":\"s3cret\""))

        assertEquals(PROJECT_URL, parsed.endpoint)
        assertEquals("user-1", parsed.userId)
        assertEquals("driver@example.com", parsed.email)
        assertEquals(ACCESS_TOKEN, parsed.accessToken)
        assertEquals(REFRESH_TOKEN, parsed.refreshToken)
        assertEquals(1_000L + 3_600L, parsed.expiresAtEpochSeconds)
        assertFalse(parsed.isExpired(nowEpochSeconds = 1_000))
        assertTrue(parsed.isExpired(nowEpochSeconds = 4_600))
    }

    @Test
    fun `sign in rejects blank credentials without sending a request`() = runBlocking {
        val client = client()

        val blankEmail = client.signInWithPassword("   ", "s3cret").exceptionOrNull()
        val blankPassword = client.signInWithPassword("driver@example.com", "").exceptionOrNull()

        assertTrue(blankEmail is IllegalArgumentException)
        assertTrue(blankPassword is IllegalArgumentException)
        assertEquals(0, transport.recorded.size)
    }

    @Test
    fun `credential requests reject non https and ambiguous project urls`() = runBlocking {
        val insecure = client(projectUrl = "http://demo-project.supabase.co")
            .signInWithPassword("driver@example.com", "s3cret").exceptionOrNull()
        val withQuery = client(projectUrl = "$PROJECT_URL/?apikey=leak")
            .signInWithPassword("driver@example.com", "s3cret").exceptionOrNull()
        val withUserInfo = client(projectUrl = "https://user:pw@demo-project.supabase.co")
            .signInWithPassword("driver@example.com", "s3cret").exceptionOrNull()

        assertTrue(insecure is IllegalStateException)
        assertTrue(withQuery is IllegalStateException)
        assertTrue(withUserInfo is IllegalStateException)
        assertEquals(0, transport.recorded.size)
    }

    @Test
    fun `auth failures never echo tokens or passwords`() = runBlocking {
        transport.reply = {
            FakeTransport.Reply(
                400,
                """{"error":"invalid_grant","access_token":"leaky-access-token","refresh_token":"leaky-refresh"}"""
            )
        }

        val failure = client()
            .signInWithPassword("driver@example.com", "leaky-password")
            .exceptionOrNull()

        assertTrue(failure is IOException)
        val message = failure!!.message.orEmpty()
        assertTrue(message.contains("400"))
        assertFalse(message.contains("leaky-access-token"))
        assertFalse(message.contains("leaky-refresh"))
        assertFalse(message.contains("leaky-password"))
        assertFalse(message.contains(ANON_KEY))
    }

    @Test
    fun `registration reports pending confirmation when the project requires it`() = runBlocking {
        transport.reply = {
            FakeTransport.Reply(
                200,
                """{"id":"user-2","email":"new@example.com","confirmation_sent_at":"2026-12-04T09:30:00Z"}"""
            )
        }

        val outcome = client().registerAccount("new@example.com", "s3cret").getOrThrow()

        assertTrue(outcome is DriverHistoryRegistration.ConfirmationPending)
        assertEquals("new@example.com", (outcome as DriverHistoryRegistration.ConfirmationPending).email)
        val request = transport.recorded.single()
        assertEquals("$PROJECT_URL/auth/v1/signup", request.url.toString())
        assertEquals("POST", request.method)
        assertEquals(ANON_KEY, request.headers["apikey"])
        assertTrue(request.body.contains("\"email\":\"new@example.com\""))
    }

    @Test
    fun `registration returns a session when the project auto confirms`() = runBlocking {
        transport.reply = { FakeTransport.Reply(200, sessionJson(access = "fresh-access", refresh = "fresh-refresh")) }

        val outcome = client().registerAccount("new@example.com", "s3cret").getOrThrow()

        assertTrue(outcome is DriverHistoryRegistration.SignedIn)
        val signedIn = outcome as DriverHistoryRegistration.SignedIn
        assertEquals("fresh-access", signedIn.session.accessToken)
        assertEquals("fresh-refresh", signedIn.session.refreshToken)
        assertEquals(PROJECT_URL, signedIn.session.endpoint)
    }

    @Test
    fun `refresh exchanges the refresh token for a new session on the bound endpoint`() = runBlocking {
        transport.reply = {
            FakeTransport.Reply(200, sessionJson(access = "rotated-access", refresh = "rotated-refresh"))
        }

        val refreshed = client().refreshSession(session(), nowEpochSeconds = 2_000).getOrThrow()

        val request = transport.recorded.single()
        assertEquals("POST", request.method)
        assertEquals("$PROJECT_URL/auth/v1/token?grant_type=refresh_token", request.url.toString())
        assertTrue(request.body.contains("\"refresh_token\":\"$REFRESH_TOKEN\""))
        assertEquals("rotated-access", refreshed.accessToken)
        assertEquals("rotated-refresh", refreshed.refreshToken)
        assertEquals(PROJECT_URL, refreshed.endpoint)
        assertEquals("user-1", refreshed.userId)
        assertEquals(2_000L + 3_600L, refreshed.expiresAtEpochSeconds)
    }

    @Test
    fun `refresh refuses a session bound to another project`() = runBlocking {
        val failure = client()
            .refreshSession(session(endpoint = "https://other-project.supabase.co"))
            .exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertEquals(0, transport.recorded.size)
    }

    @Test
    fun `auth never follows redirects`() = runBlocking {
        transport.reply = {
            FakeTransport.Reply(302, "", location = "http://evil.example.com/steal")
        }

        val failure = client().signInWithPassword("driver@example.com", "s3cret").exceptionOrNull()

        assertTrue(failure is IOException)
        assertTrue(failure!!.message.orEmpty().contains("redirect", ignoreCase = true))
        assertEquals(1, transport.recorded.size)
        assertEquals("$PROJECT_URL/auth/v1/token?grant_type=password", transport.recorded.single().url.toString())
    }

    @Test
    fun `session text representation redacts tokens`() {
        val rendered = session().toString()

        assertFalse(rendered.contains(ACCESS_TOKEN))
        assertFalse(rendered.contains(REFRESH_TOKEN))
        assertTrue(rendered.contains("user-1"))
    }

    // ---------------------------------------------------------------
    // Private, owner-scoped reads
    // ---------------------------------------------------------------

    @Test
    fun `offer page uses authenticated keyset request and reports more rows`() = runBlocking {
        transport.reply = {
            FakeTransport.Reply(200, "[${offerJson("offer-1")},${offerJson("offer-2")},${offerJson("offer-3")}]")
        }

        val page = client().fetchOffers(session(), pageSize = 2).getOrThrow()

        val request = transport.recorded.single()
        assertEquals("GET", request.method)
        assertEquals("/rest/v1/driver_offers", request.url.encodedPath)
        assertEquals("id.asc", request.url.queryParameter("order"))
        assertEquals("3", request.url.queryParameter("limit"))
        assertTrue(request.url.queryParameter("select").orEmpty().contains("client_event_id"))
        assertEquals("Bearer $ACCESS_TOKEN", request.headers["Authorization"])
        assertEquals(ANON_KEY, request.headers["apikey"])

        assertEquals(2, page.rows.size)
        assertEquals(listOf("offer-1", "offer-2"), page.rows.map { it.id })
        assertEquals("evt-offer-1", page.rows[0].clientEventId)
        assertEquals(12.5, requireNotNull(page.rows[0].fare) { "offer fare must be present" }, 0.0001)
        assertTrue(requireNotNull(page.rows[0].isProfitable) { "offer is_profitable must be present" })
        assertEquals(8.4, requireNotNull(page.rows[0].netProfit) { "offer net_profit must be present" }, 0.0001)
        assertEquals("offer-2", page.nextCursor)
    }

    @Test
    fun `offer page reports the end of history without silent truncation`() = runBlocking {
        transport.reply = { FakeTransport.Reply(200, "[${offerJson("offer-1")},${offerJson("offer-2")}]") }

        val page = client().fetchOffers(session(), pageSize = 2).getOrThrow()

        assertEquals(2, page.rows.size)
        assertNull(page.nextCursor)
    }

    @Test
    fun `offer page combines keyset cursor with a bounded snapshot`() = runBlocking {
        transport.reply = { FakeTransport.Reply(200, "[]") }

        val page = client()
            .fetchOffers(session(), pageSize = 50, afterId = "offer-9", snapshotMaxId = "offer-42")
            .getOrThrow()

        val url: HttpUrl = transport.recorded.single().url
        assertEquals(listOf("gt.offer-9", "lte.offer-42"), url.queryParameterValues("id"))
        assertTrue(page.rows.isEmpty())
        assertNull(page.nextCursor)
    }

    @Test
    fun `pagination size is bounded instead of silently clamped`() = runBlocking {
        val client = client()

        val tooSmall = client.fetchOffers(session(), pageSize = 0).exceptionOrNull()
        val tooLarge = client.fetchCompletedTrips(session(), pageSize = 10_000).exceptionOrNull()

        assertTrue(tooSmall is IllegalArgumentException)
        assertTrue(tooLarge is IllegalArgumentException)
        assertEquals(0, transport.recorded.size)
    }

    @Test
    fun `private reads require an authenticated session bound to the configured project`() = runBlocking {
        val client = client()

        val unauthenticated = client.fetchOffers(session(accessToken = "")).exceptionOrNull()
        val foreign = client.fetchCompletedTrips(session(endpoint = "https://other-project.supabase.co"))
            .exceptionOrNull()

        assertTrue(unauthenticated is IllegalStateException)
        assertTrue(foreign is IllegalStateException)
        assertEquals(0, transport.recorded.size)
    }

    @Test
    fun `empty private history responses fail loudly rather than returning nothing`() = runBlocking {
        transport.reply = { FakeTransport.Reply(200, "") }

        val failure = client().fetchOffers(session()).exceptionOrNull()

        assertTrue(failure is IOException)
        assertTrue(failure!!.message.orEmpty().contains("driver_offers"))
    }

    @Test
    fun `rows without an id are rejected because they cannot be paginated`() = runBlocking {
        transport.reply = { FakeTransport.Reply(200, """[{"fare":12.5}]""") }

        val failure = client().fetchOffers(session()).exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertTrue(failure!!.message.orEmpty().contains("id"))
    }

    @Test
    fun `completed trip page reads the private table with all export columns`() = runBlocking {
        transport.reply = {
            FakeTransport.Reply(200, "[${completedTripJson("trip-1")},${completedTripJson("trip-2")}]")
        }

        val page = client().fetchCompletedTrips(session(), pageSize = 10).getOrThrow()

        val request = transport.recorded.single()
        assertEquals("/rest/v1/driver_completed_trips", request.url.encodedPath)
        assertEquals("11", request.url.queryParameter("limit"))
        assertTrue(request.url.queryParameter("select").orEmpty().contains("driver_verdict"))
        assertEquals("Bearer $ACCESS_TOKEN", request.headers["Authorization"])

        assertEquals(2, page.rows.size)
        assertEquals("trip-1", page.rows[0].id)
        assertEquals("user-1", page.rows[0].ownerId)
        assertEquals(12.5, requireNotNull(page.rows[0].actualPay) { "trip actual_pay must be present" }, 0.0001)
        assertEquals(26, page.rows[0].actualDurationMin)
        assertEquals("OK", page.rows[0].driverVerdict)
        assertEquals("aceptado", page.rows[0].driverNotes)
        assertNull(page.nextCursor)
    }

    @Test
    fun `recent private analytics reads use created_at desc with a bounded limit`() = runBlocking {
        transport.reply = { request ->
            if (request.url.encodedPath.endsWith("driver_offers")) {
                FakeTransport.Reply(200, "[${offerJson("offer-1")}]")
            } else {
                FakeTransport.Reply(200, "[${completedTripJson("trip-1")}]")
            }
        }

        val client = client()
        val offers = client.fetchRecentOffers(session(), limit = 25).getOrThrow()
        val trips = client.fetchRecentCompletedTrips(session(), limit = 10).getOrThrow()

        assertEquals(2, transport.recorded.size)
        val offerRequest = transport.recorded[0]
        assertEquals("/rest/v1/driver_offers", offerRequest.url.encodedPath)
        assertEquals("created_at.desc", offerRequest.url.queryParameter("order"))
        assertEquals("25", offerRequest.url.queryParameter("limit"))
        assertEquals("offer-1", offers.single().id)
        val tripRequest = transport.recorded[1]
        assertEquals("/rest/v1/driver_completed_trips", tripRequest.url.encodedPath)
        assertEquals("10", tripRequest.url.queryParameter("limit"))
        assertEquals("trip-1", trips.single().id)
    }

    @Test
    fun `recent private reads reject rows owned by another account`() = runBlocking {
        transport.reply = {
            FakeTransport.Reply(200, "[${offerJson("offer-1").replace("\"user-1\"", "\"other-user\"")}]")
        }

        val failure = client().fetchRecentOffers(session(), limit = 5).exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertTrue(failure!!.message.orEmpty().contains("another account"))
    }

    @Test
    fun `snapshot head returns the newest row id used to bound an export`() = runBlocking {
        transport.reply = { FakeTransport.Reply(200, """[{"id":"offer-42"}]""") }

        val head = client().fetchSnapshotHead(session(), DriverHistoryTable.OFFERS).getOrThrow()

        val request = transport.recorded.single()
        assertEquals("/rest/v1/driver_offers", request.url.encodedPath)
        assertEquals("id.desc", request.url.queryParameter("order"))
        assertEquals("1", request.url.queryParameter("limit"))
        assertEquals("id", request.url.queryParameter("select"))
        assertEquals("offer-42", head)
    }

    @Test
    fun `private reads never fall back to the legacy public tables`() = runBlocking {
        transport.reply = { FakeTransport.Reply(500, """{"message":"boom"}""") }

        val failure = client().fetchOffers(session()).exceptionOrNull()

        assertTrue(failure is IOException)
        assertEquals(1, transport.recorded.size)
        assertEquals("/rest/v1/driver_offers", transport.recorded.single().url.encodedPath)
    }

    // ---------------------------------------------------------------
    // Idempotent writes
    // ---------------------------------------------------------------

    @Test
    fun `offer write is idempotent by client event id and omits owner id`() = runBlocking {
        transport.reply = { FakeTransport.Reply(201, "") }

        client().recordOffer(session(), offerWrite()).getOrThrow()

        val request = transport.recorded.single()
        assertEquals("POST", request.method)
        assertEquals("/rest/v1/driver_offers", request.url.encodedPath)
        assertEquals("owner_id,client_event_id", request.url.queryParameter("on_conflict"))
        assertEquals("Bearer $ACCESS_TOKEN", request.headers["Authorization"])
        assertEquals(ANON_KEY, request.headers["apikey"])
        val prefer = request.headers["Prefer"].orEmpty()
        assertTrue(prefer.contains("resolution=ignore-duplicates"))
        assertTrue(prefer.contains("return=minimal"))
        assertTrue(request.body.contains("\"client_event_id\":\"evt-1\""))
        assertTrue(request.body.contains("\"timestamp\":1700000000000"))
        assertTrue(request.body.contains("\"is_profitable\":true"))
        assertFalse(request.body.contains("owner_id"))
    }

    @Test
    fun `repeated offer writes stay idempotent`() = runBlocking {
        transport.reply = { FakeTransport.Reply(201, "") }
        val client = client()
        val write = offerWrite(clientEventId = "evt-retry")

        client.recordOffer(session(), write).getOrThrow()
        client.recordOffer(session(), write).getOrThrow()

        assertEquals(2, transport.recorded.size)
        assertEquals(transport.recorded[0].body, transport.recorded[1].body)
        assertTrue(transport.recorded[1].body.contains("\"client_event_id\":\"evt-retry\""))
    }

    @Test
    fun `writes require a non blank client event id`() = runBlocking {
        val client = client()

        val blankOffer = client.recordOffer(session(), offerWrite(clientEventId = "  ")).exceptionOrNull()
        val blankTrip = client.recordCompletedTrip(session(), completedTripWrite(clientEventId = ""))
            .exceptionOrNull()

        assertTrue(blankOffer is IllegalArgumentException)
        assertTrue(blankTrip is IllegalArgumentException)
        assertEquals(0, transport.recorded.size)
    }

    @Test
    fun `completed trip write targets the private table without owner id`() = runBlocking {
        transport.reply = { FakeTransport.Reply(201, "") }

        client().recordCompletedTrip(session(), completedTripWrite()).getOrThrow()

        val request = transport.recorded.single()
        assertEquals("/rest/v1/driver_completed_trips", request.url.encodedPath)
        assertEquals("owner_id,client_event_id", request.url.queryParameter("on_conflict"))
        assertEquals("Bearer $ACCESS_TOKEN", request.headers["Authorization"])
        assertTrue(request.body.contains("\"client_event_id\":\"trip-1\""))
        assertTrue(request.body.contains("\"estimated_pay\":11.0"))
        assertTrue(request.body.contains("\"started_at\":\"2026-12-04T09:00:00.000Z\""))
        assertFalse(request.body.contains("owner_id"))
    }

    @Test
    fun `write failures never echo the session token`() = runBlocking {
        transport.reply = { FakeTransport.Reply(401, """{"message":"JWT expired"}""") }

        val failure = client().recordOffer(session(), offerWrite()).exceptionOrNull()

        assertTrue(failure is IOException)
        assertTrue(failure!!.message.orEmpty().contains("401"))
        assertFalse(failure.message.orEmpty().contains(ACCESS_TOKEN))
    }

    // ---------------------------------------------------------------
    // Failure classification (spec S7 / task T5)
    // ---------------------------------------------------------------

    @Test
    fun `a missing private table reports the allowlisted schema cache code`() = runBlocking {
        transport.reply = {
            FakeTransport.Reply(
                404,
                """{"code":"PGRST205","message":"Could not find the table 'public.driver_offers' in the schema cache","details":"https://demo-project.supabase.co/rest/v1/driver_offers","hint":"owner@example.com"}"""
            )
        }

        val failure = client().fetchOffers(session()).exceptionOrNull()
        val classified = failure as DriverHistoryTransportException

        assertEquals(DriverHistoryOperation.OFFERS_READ, classified.operation)
        assertEquals(DriverHistoryFailureClass.SERVER, classified.failureClass)
        assertEquals(classified.message, 404, classified.httpStatus)
        assertEquals(classified.message, DriverHistoryPostgrestCode.MISSING_TABLE_OR_SCHEMA_CACHE, classified.postgrestCode)
        assertTrue(classified.message.orEmpty().contains("PGRST205"))
        assertFalse(classified.message.orEmpty().contains("public.driver_offers"))
        assertFalse(classified.message.orEmpty().contains("demo-project.supabase.co"))
        assertFalse(classified.message.orEmpty().contains("owner@example.com"))
    }

    @Test
    fun `a permission failure reports the allowlisted forbidden code`() = runBlocking {
        transport.reply = {
            FakeTransport.Reply(
                403,
                """{"code":"42501","message":"permission denied for table driver_offers"}"""
            )
        }

        val classified = client().fetchOffers(session()).exceptionOrNull()
            as DriverHistoryTransportException

        assertEquals(classified.message, 403, classified.httpStatus)
        assertEquals(DriverHistoryPostgrestCode.PERMISSION_DENIED, classified.postgrestCode)
        assertEquals(DriverHistoryFailureClass.SERVER, classified.failureClass)
        assertFalse(classified.message.orEmpty().contains("permission denied for table"))
    }

    @Test
    fun `an unknown postgrest code is not echoed`() = runBlocking {
        transport.reply = {
            FakeTransport.Reply(
                400,
                """{"code":"XX999","message":"hostile detail driver@example.com /sdcard/Download/x.xlsx"}"""
            )
        }

        val classified = client().fetchOffers(session()).exceptionOrNull()
            as DriverHistoryTransportException

        assertEquals(classified.message, 400, classified.httpStatus)
        assertNull(classified.postgrestCode)
        assertFalse(classified.message.orEmpty().contains("XX999"))
        assertFalse(classified.message.orEmpty().contains("hostile detail"))
        assertFalse(classified.message.orEmpty().contains("/sdcard/Download"))
    }

    @Test
    fun `an offline read is classified without echoing the host`() = runBlocking {
        transport.failure = UnknownHostException(PROJECT_URL)

        val classified = client().fetchOffers(session()).exceptionOrNull()
            as DriverHistoryTransportException

        assertEquals(DriverHistoryOperation.OFFERS_READ, classified.operation)
        assertEquals(DriverHistoryFailureClass.OFFLINE, classified.failureClass)
        assertNull(classified.httpStatus)
        assertNull(classified.postgrestCode)
        assertFalse(classified.message.orEmpty().contains("demo-project.supabase.co"))
        assertFalse(classified.message.orEmpty().contains(ACCESS_TOKEN))
    }

    @Test
    fun `a rejected access token is classified as a session failure`() = runBlocking {
        transport.reply = { FakeTransport.Reply(401, """{"message":"JWT expired"}""") }

        val classified = client().fetchOffers(session()).exceptionOrNull()
            as DriverHistoryTransportException

        assertEquals(classified.message, 401, classified.httpStatus)
        assertEquals(DriverHistoryFailureClass.AUTH, classified.failureClass)
        assertFalse(classified.message.orEmpty().contains("JWT expired"))
    }

    // ---------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------

    private fun sessionJson(
        access: String = ACCESS_TOKEN,
        refresh: String = REFRESH_TOKEN,
        userId: String = "user-1"
    ) = """
        {
          "access_token":"$access",
          "refresh_token":"$refresh",
          "token_type":"bearer",
          "expires_in":3600,
          "user":{"id":"$userId","email":"driver@example.com"}
        }
    """.trimIndent()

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
            val contentType: String = "application/json",
            val location: String? = null
        )

        val recorded = mutableListOf<Recorded>()
        var reply: (Recorded) -> Reply = { Reply(200, "{}") }

        /** Simulated transport breakage (offline, timeout), thrown instead of a response. */
        var failure: IOException? = null

        val interceptor = Interceptor { chain ->
            val request = chain.request()
            val requestBody = request.body?.let { body ->
                Buffer().also { body.writeTo(it) }.readUtf8()
            }.orEmpty()
            val url = request.url
            val record = Recorded(
                method = request.method,
                url = url,
                headers = request.headers.names().associateWith { name -> request.headers[name].orEmpty() },
                body = requestBody
            )
            recorded.add(record)

            failure?.let { throw it }

            val canned = reply(record)
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(canned.code)
                .message("fake")
                .apply { canned.location?.let { addHeader("Location", it) } }
                .body(canned.body.toResponseBody(canned.contentType.toMediaType()))
                .build()
        }
    }

    private companion object {
        const val PROJECT_URL = "https://demo-project.supabase.co"
        const val ANON_KEY = "anon-key"
        const val ACCESS_TOKEN = "access-token-abc"
        const val REFRESH_TOKEN = "refresh-token-xyz"
    }

    @Test
    fun `driver shift upsert is authenticated owner scoped and merge duplicates`() = runBlocking {
        transport.reply = { FakeTransport.Reply(201, "") }
        val write = DriverShiftWrite(
            date = "2026-12-17",
            initialOdometerKm = 123456.0,
            fuelExpenseCash = 5.0,
            notes = "Turno iniciado desde Danub",
            appVersion = "v1.0.227 (228)",
            deviceInfo = "test-device"
        )

        client().upsertDriverShift(session(), write).getOrThrow()

        val request = transport.recorded.single()
        assertEquals("POST", request.method)
        assertEquals("/rest/v1/driver_shifts", request.url.encodedPath)
        assertEquals("owner_id,date", request.url.queryParameter("on_conflict"))
        assertEquals("Bearer $ACCESS_TOKEN", request.headers["Authorization"])
        assertEquals(ANON_KEY, request.headers["apikey"])
        val prefer = request.headers["Prefer"].orEmpty()
        assertTrue(prefer.contains("resolution=merge-duplicates"))
        assertTrue(prefer.contains("return=minimal"))
        assertTrue(request.body.contains("\"owner_id\":\"user-1\""))
        assertTrue(request.body.contains("\"date\":\"2026-12-17\""))
        assertTrue(request.body.contains("\"initial_odometer_km\":123456.0"))
        assertTrue(request.body.contains("\"fuel_expense_cash\":5.0"))
    }
}
