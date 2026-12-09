package com.uberprofit.calculator.data.export

import com.uberprofit.calculator.data.remote.DriverHistoryClient
import com.uberprofit.calculator.data.remote.DriverHistorySession
import com.uberprofit.calculator.data.remote.SupabaseConfig
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Deterministic, network-free tests for the transport -> XLSX export foundation.
 *
 * Every Supabase request is served by an in-process interceptor that behaves like the
 * owner-scoped REST endpoint (snapshot head + keyset pages), so nothing reaches a socket and
 * no production data is ever involved.
 */
class DriverHistoryExportTest {

    private val server = FakeRestServer()

    private fun client() = DriverHistoryClient(
        SupabaseConfig(supabaseUrl = PROJECT_URL, supabaseAnonKey = ANON_KEY),
        OkHttpClient.Builder().addInterceptor(server.interceptor).build()
    )

    private val session = DriverHistorySession(
        endpoint = PROJECT_URL,
        userId = "user-1",
        email = "driver@example.com",
        accessToken = ACCESS_TOKEN,
        refreshToken = REFRESH_TOKEN,
        expiresAtEpochSeconds = 9_999_999_999L
    )

    @Test
    fun `exports every bounded page of both private tables into one real xlsx workbook`() = runBlocking {
        server.offerRows += (1..5).map { index -> offerJson(id = "o-0$index") }
        server.offerRows += offerJson(id = "o-06", rawText = "UberX \$12.50\nBono \$2.25")
        server.completedRows += (1..3).map { index -> completedTripJson(id = "c-0$index") }

        val output = ByteArrayOutputStream()
        val result = DriverHistoryExport.export(client(), session, output, pageSize = 2)

        assertNull(result.exceptionOrNull()?.stackTraceToString(), result.exceptionOrNull())
        assertEquals(DriverHistoryExportSummary(offerCount = 6, completedTripCount = 3), result.getOrThrow())
        assertTrue(output.size() > 0)

        val files = workbookFiles(output.toByteArray())
        files.filterKeys { it.endsWith(".xml") || it.endsWith(".rels") }.forEach { (name, bytes) ->
            assertNotNull("Invalid XML in $name", parseXml(bytes))
        }
        assertEquals(
            listOf("Ofertas", "Viajes completados", "Promociones OCR"),
            elements(parseXml(files.getValue("xl/workbook.xml")), "sheet").map { it.getAttribute("name") }
        )

        val offerRows = elements(worksheet(files, 1), "row")
        assertEquals(7, offerRows.size)
        assertEquals(
            (1..6).map { "o-0$it" },
            offerRows.drop(1).map { cellFor(it, DriverHistoryXlsxWriter.OFFER_HEADERS, "id") }
        )

        val firstOffer = rowCells(offerRows[1])
        assertEquals("user-1", cellFor(offerRows[1], DriverHistoryXlsxWriter.OFFER_HEADERS, "owner_id"))
        assertEquals("evt-o-01", cellFor(offerRows[1], DriverHistoryXlsxWriter.OFFER_HEADERS, "client_event_id"))
        assertEquals("42", cellFor(offerRows[1], DriverHistoryXlsxWriter.OFFER_HEADERS, "local_id"))
        assertEquals("1764800000000", cellFor(offerRows[1], DriverHistoryXlsxWriter.OFFER_HEADERS, "timestamp"))
        assertEquals(
            "2026-12-04T09:30:00.000Z",
            cellFor(offerRows[1], DriverHistoryXlsxWriter.OFFER_HEADERS, "created_at")
        )
        assertEquals("UberX 12.50", cellFor(offerRows[1], DriverHistoryXlsxWriter.OFFER_HEADERS, "raw_text"))
        assertEquals("12.5", cellFor(offerRows[1], DriverHistoryXlsxWriter.OFFER_HEADERS, "fare"))
        assertEquals("1.2", cellFor(offerRows[1], DriverHistoryXlsxWriter.OFFER_HEADERS, "pickup_distance_km"))
        assertEquals("3", cellFor(offerRows[1], DriverHistoryXlsxWriter.OFFER_HEADERS, "pickup_duration_min"))
        assertEquals("8.4", cellFor(offerRows[1], DriverHistoryXlsxWriter.OFFER_HEADERS, "trip_distance_km"))
        assertEquals("21", cellFor(offerRows[1], DriverHistoryXlsxWriter.OFFER_HEADERS, "trip_duration_min"))
        assertEquals("9.6", cellFor(offerRows[1], DriverHistoryXlsxWriter.OFFER_HEADERS, "total_distance_km"))
        assertEquals("24", cellFor(offerRows[1], DriverHistoryXlsxWriter.OFFER_HEADERS, "total_duration_min"))
        assertEquals("4.1", cellFor(offerRows[1], DriverHistoryXlsxWriter.OFFER_HEADERS, "operating_cost"))
        assertEquals("8.4", cellFor(offerRows[1], DriverHistoryXlsxWriter.OFFER_HEADERS, "net_profit"))
        assertEquals("67.2", cellFor(offerRows[1], DriverHistoryXlsxWriter.OFFER_HEADERS, "margin_percentage"))
        assertEquals("0.86", cellFor(offerRows[1], DriverHistoryXlsxWriter.OFFER_HEADERS, "net_rate_per_km"))
        assertEquals("21", cellFor(offerRows[1], DriverHistoryXlsxWriter.OFFER_HEADERS, "hourly_rate"))
        assertEquals("BUENA", cellFor(offerRows[1], DriverHistoryXlsxWriter.OFFER_HEADERS, "category"))
        assertEquals("1", cellFor(offerRows[1], DriverHistoryXlsxWriter.OFFER_HEADERS, "is_profitable"))
        assertEquals("b", firstOffer.getValue(columnName(20) + "2").getAttribute("t"))

        val completedRows = elements(worksheet(files, 2), "row")
        assertEquals(4, completedRows.size)
        assertEquals("c-01", cellFor(completedRows[1], DriverHistoryXlsxWriter.COMPLETED_TRIP_HEADERS, "id"))
        assertEquals(
            "user-1",
            cellFor(completedRows[1], DriverHistoryXlsxWriter.COMPLETED_TRIP_HEADERS, "owner_id")
        )
        assertEquals(
            "trip-c-01",
            cellFor(completedRows[1], DriverHistoryXlsxWriter.COMPLETED_TRIP_HEADERS, "client_event_id")
        )
        assertEquals(
            "2026-12-04T09:00:00.000Z",
            cellFor(completedRows[1], DriverHistoryXlsxWriter.COMPLETED_TRIP_HEADERS, "started_at")
        )
        assertEquals(
            "2026-12-04T09:26:00.000Z",
            cellFor(completedRows[1], DriverHistoryXlsxWriter.COMPLETED_TRIP_HEADERS, "completed_at")
        )
        assertEquals("11", cellFor(completedRows[1], DriverHistoryXlsxWriter.COMPLETED_TRIP_HEADERS, "estimated_pay"))
        assertEquals("12.5", cellFor(completedRows[1], DriverHistoryXlsxWriter.COMPLETED_TRIP_HEADERS, "actual_pay"))
        assertEquals("22", cellFor(completedRows[1], DriverHistoryXlsxWriter.COMPLETED_TRIP_HEADERS, "estimated_duration_min"))
        assertEquals("26", cellFor(completedRows[1], DriverHistoryXlsxWriter.COMPLETED_TRIP_HEADERS, "actual_duration_min"))
        assertEquals(
            "BUENA",
            cellFor(completedRows[1], DriverHistoryXlsxWriter.COMPLETED_TRIP_HEADERS, "profit_category")
        )
        assertEquals("OK", cellFor(completedRows[1], DriverHistoryXlsxWriter.COMPLETED_TRIP_HEADERS, "driver_verdict"))
        assertEquals("aceptado", cellFor(completedRows[1], DriverHistoryXlsxWriter.COMPLETED_TRIP_HEADERS, "driver_notes"))
        assertEquals("1.0.197", cellFor(completedRows[1], DriverHistoryXlsxWriter.COMPLETED_TRIP_HEADERS, "app_version"))
        assertEquals("test-device", cellFor(completedRows[1], DriverHistoryXlsxWriter.COMPLETED_TRIP_HEADERS, "device_info"))
        assertEquals("c-03", cellFor(completedRows[3], DriverHistoryXlsxWriter.COMPLETED_TRIP_HEADERS, "id"))

        // Offer OCR/bonus text reaches the derived promo sheet through the export seam.
        val promoRows = elements(worksheet(files, 3), "row")
        assertEquals(2, promoRows.size)
        assertEquals("Ofertas", cellFor(promoRows[1], DriverHistoryXlsxWriter.PROMO_HEADERS, "source_sheet"))
        assertEquals("7", cellFor(promoRows[1], DriverHistoryXlsxWriter.PROMO_HEADERS, "source_row"))
        assertEquals("o-06", cellFor(promoRows[1], DriverHistoryXlsxWriter.PROMO_HEADERS, "source_id"))
        assertEquals("bono", cellFor(promoRows[1], DriverHistoryXlsxWriter.PROMO_HEADERS, "promo_keyword"))
        assertEquals(
            "2.25",
            cellFor(promoRows[1], DriverHistoryXlsxWriter.PROMO_HEADERS, "promo_amount_estimate_usd")
        )

        // The export only ever reads the two private, owner-scoped tables.
        assertTrue(
            server.requests.all { url ->
                url.encodedPath.endsWith("/driver_offers") || url.encodedPath.endsWith("/driver_completed_trips")
            }
        )
        assertEquals(
            listOf(
                "driver_offers head",
                "driver_offers page[lte=o-06]",
                "driver_offers page[gt=o-02,lte=o-06]",
                "driver_offers page[gt=o-04,lte=o-06]",
                "driver_completed_trips head",
                "driver_completed_trips page[lte=c-03]",
                "driver_completed_trips page[gt=c-02,lte=c-03]"
            ),
            server.requestLog()
        )
        server.requests.filter { it.queryParameter("select") != "id" }.forEach { url ->
            assertEquals("id.asc", url.queryParameter("order"))
        }
        server.requests.filter { it.queryParameter("select") == "id" }.forEach { url ->
            assertEquals("id.desc", url.queryParameter("order"))
            assertEquals("1", url.queryParameter("limit"))
        }
    }

    @Test
    fun `null numbers stay blank and are distinct from real zeros on both sheets`() = runBlocking {
        server.offerRows += offerJson(id = "o-01", localId = null, fare = null)
        server.offerRows += offerJson(id = "o-02", localId = 0, fare = 0.0)
        server.completedRows += completedTripJson(id = "c-01", actualPay = null)
        server.completedRows += completedTripJson(id = "c-02", actualPay = 0.0)
        val out = ByteArrayOutputStream()

        DriverHistoryExport.export(client(), session, out).getOrThrow()

        val files = workbookFiles(out.toByteArray())
        val offers = elements(worksheet(files, 1), "row")
        val trips = elements(worksheet(files, 2), "row")
        assertNull(cellFor(offers[1], DriverHistoryXlsxWriter.OFFER_HEADERS, "local_id"))
        assertNull(cellFor(offers[1], DriverHistoryXlsxWriter.OFFER_HEADERS, "fare"))
        assertEquals("0", cellFor(offers[2], DriverHistoryXlsxWriter.OFFER_HEADERS, "local_id"))
        assertEquals("0", cellFor(offers[2], DriverHistoryXlsxWriter.OFFER_HEADERS, "fare"))
        assertNull(cellFor(trips[1], DriverHistoryXlsxWriter.COMPLETED_TRIP_HEADERS, "actual_pay"))
        assertEquals("0", cellFor(trips[2], DriverHistoryXlsxWriter.COMPLETED_TRIP_HEADERS, "actual_pay"))
    }

    @Test
    fun `zero stays a real value and missing optional server data stays blank`() = runBlocking {
        server.offerRows += offerJson(id = "o-01", fare = 0.0, rawText = null, profitable = false)
        server.completedRows += completedTripJson(id = "c-01", notes = null, startedAt = null)

        val output = ByteArrayOutputStream()
        val result = DriverHistoryExport.export(client(), session, output)

        assertNull(result.exceptionOrNull()?.stackTraceToString(), result.exceptionOrNull())
        val files = workbookFiles(output.toByteArray())
        val offerRow = elements(worksheet(files, 1), "row")[1]
        val completedRow = elements(worksheet(files, 2), "row")[1]

        assertEquals("0", cellFor(offerRow, DriverHistoryXlsxWriter.OFFER_HEADERS, "fare"))
        assertEquals("0", cellFor(offerRow, DriverHistoryXlsxWriter.OFFER_HEADERS, "is_profitable"))
        assertNull(cellFor(offerRow, DriverHistoryXlsxWriter.OFFER_HEADERS, "raw_text"))
        assertNull(cellFor(offerRow, DriverHistoryXlsxWriter.OFFER_HEADERS, "promo_ocr_mentions"))
        assertEquals("0", cellFor(offerRow, DriverHistoryXlsxWriter.OFFER_HEADERS, "promo_ocr_mention_count"))

        assertNull(cellFor(completedRow, DriverHistoryXlsxWriter.COMPLETED_TRIP_HEADERS, "driver_notes"))
        assertNull(cellFor(completedRow, DriverHistoryXlsxWriter.COMPLETED_TRIP_HEADERS, "started_at"))
        assertEquals("12.5", cellFor(completedRow, DriverHistoryXlsxWriter.COMPLETED_TRIP_HEADERS, "actual_pay"))
    }

    @Test
    fun `fails instead of exporting nothing when the snapshot head is empty but rows exist`() = runBlocking {
        server.offerRows += offerJson(id = "o-01")
        server.headOffersEmptyDespiteRows = true

        val output = ByteArrayOutputStream()
        val result = DriverHistoryExport.export(client(), session, output)

        val error = result.exceptionOrNull()
        assertTrue(error is DriverHistoryExportException)
        assertTrue(error!!.message.orEmpty().contains("snapshot head"))
        assertEquals(0, output.size())
    }

    @Test
    fun `fails instead of truncating when the page bound is exceeded`() = runBlocking {
        server.offerRows += (1..5).map { index -> offerJson(id = "o-0$index") }
        server.completedRows += completedTripJson(id = "c-01")

        val output = ByteArrayOutputStream()
        val result = DriverHistoryExport.export(client(), session, output, pageSize = 2, maxPagesPerTable = 1)

        val error = result.exceptionOrNull()
        assertTrue(error is DriverHistoryExportException)
        assertTrue(error!!.message.orEmpty().contains("pages"))
        assertEquals(0, output.size())
    }

    @Test
    fun `fails instead of truncating when the row bound is exceeded`() = runBlocking {
        server.offerRows += (1..5).map { index -> offerJson(id = "o-0$index") }
        server.completedRows += completedTripJson(id = "c-01")

        val output = ByteArrayOutputStream()
        val result = DriverHistoryExport.export(client(), session, output, pageSize = 2, maxRowsPerTable = 3)

        val error = result.exceptionOrNull()
        assertTrue(error is DriverHistoryExportException)
        assertTrue(error!!.message.orEmpty().contains("rows"))
        assertEquals(0, output.size())
    }

    @Test
    fun `fails when a page does not advance the cursor in ascending order`() = runBlocking {
        server.offerRows += (1..5).map { index -> offerJson(id = "o-0$index") }
        server.offersPageOrderDescending = true

        val output = ByteArrayOutputStream()
        val result = DriverHistoryExport.export(client(), session, output, pageSize = 2)

        val error = result.exceptionOrNull()
        assertTrue(error is DriverHistoryExportException)
        assertTrue(error!!.message.orEmpty().contains("cursor"))
        assertEquals(0, output.size())
    }

    @Test
    fun `fails when a page repeats an already exported row`() = runBlocking {
        server.offerRows += (1..5).map { index -> offerJson(id = "o-0$index") }
        server.offersEchoBoundaryRow = true
        val output = ByteArrayOutputStream()
        val result = DriverHistoryExport.export(client(), session, output, pageSize = 2)

        val error = result.exceptionOrNull()
        assertTrue(error is DriverHistoryExportException)
        assertTrue(error!!.message.orEmpty().contains("repeated"))
        assertEquals(0, output.size())
    }

    @Test
    fun `fails without writing a workbook when a page request fails`() = runBlocking {
        server.offerRows += (1..5).map { index -> offerJson(id = "o-0$index") }
        server.completedRows += completedTripJson(id = "c-01")
        server.failOffersPageAt = 2

        val output = ByteArrayOutputStream()
        val result = DriverHistoryExport.export(client(), session, output, pageSize = 2)

        val error = result.exceptionOrNull()
        assertTrue(error is DriverHistoryExportException)
        assertTrue(error!!.message.orEmpty().contains("HTTP 500"))
        assertEquals(0, output.size())
    }

    @Test
    fun `fails instead of exporting a row owned by another driver`() = runBlocking {
        server.offerRows += offerJson(id = "o-01", ownerId = "user-2")

        val output = ByteArrayOutputStream()
        val result = DriverHistoryExport.export(client(), session, output)

        val error = result.exceptionOrNull()
        assertTrue(error is DriverHistoryExportException)
        assertTrue(error!!.message.orEmpty().contains("owned by the signed-in driver"))
        assertEquals(0, output.size())
    }

    @Test
    fun `empty private history exports a header-only workbook with zero counts`() = runBlocking {
        val output = ByteArrayOutputStream()
        val result = DriverHistoryExport.export(client(), session, output)

        assertNull(result.exceptionOrNull()?.stackTraceToString(), result.exceptionOrNull())
        assertEquals(DriverHistoryExportSummary(offerCount = 0, completedTripCount = 0), result.getOrThrow())
        val files = workbookFiles(output.toByteArray())
        assertEquals(1, elements(worksheet(files, 1), "row").size)
        assertEquals(1, elements(worksheet(files, 2), "row").size)
        assertEquals(
            DriverHistoryXlsxWriter.OFFER_HEADERS.size,
            rowCells(elements(worksheet(files, 1), "row")[0]).size
        )
        assertEquals(
            listOf(
                "driver_offers head",
                "driver_offers page[]",
                "driver_completed_trips head",
                "driver_completed_trips page[]"
            ),
            server.requestLog()
        )
    }

    // ------------------------------------------------------------------
    // Fake owner-scoped REST endpoint
    // ------------------------------------------------------------------

    private class FakeRestServer {
        val offerRows = mutableListOf<String>()
        val completedRows = mutableListOf<String>()
        val requests = mutableListOf<HttpUrl>()

        var failOffersPageAt: Int? = null
        var offersIgnoreAfterCursor = false
        var offersEchoBoundaryRow = false
        var offersPageOrderDescending = false
        var headOffersEmptyDespiteRows = false

        private var offerPageCalls = 0

        val interceptor = Interceptor { chain ->
            val request = chain.request()
            val url = request.url
            requests += url
            when (url.encodedPath.substringAfterLast('/')) {
                "driver_offers" -> {
                    if (url.queryParameter("select") == "id") {
                        if (headOffersEmptyDespiteRows) jsonResponse(request, "[]")
                        else jsonResponse(request, headJson(offerRows))
                    } else {
                        offerPageCalls += 1
                        if (offerPageCalls == failOffersPageAt) {
                            jsonResponse(request, "{\"message\":\"boom\"}", code = 500)
                        } else {
                            jsonResponse(
                                request,
                                pageJson(
                                    url = url,
                                    rows = offerRows,
                                    ignoreAfterCursor = offersIgnoreAfterCursor,
                                    echoBoundaryRow = offersEchoBoundaryRow,
                                    descending = offersPageOrderDescending
                                )
                            )
                        }
                    }
                }
                "driver_completed_trips" -> {
                    if (url.queryParameter("select") == "id") jsonResponse(request, headJson(completedRows))
                    else jsonResponse(request, pageJson(url, completedRows))
                }
                else -> jsonResponse(request, "{\"message\":\"unexpected table\"}", code = 404)
            }
        }

        fun requestLog(): List<String> = requests.map { url ->
            val path = url.encodedPath.substringAfterLast('/')
            val suffix = if (url.queryParameter("select") == "id") {
                "head"
            } else {
                val bounds = url.queryParameterValues("id").orEmpty().filterNotNull()
                    .map { it.substringBefore('.') + "=" + it.substringAfter('.') }
                "page[${bounds.joinToString(",")}]"
            }
            "$path $suffix"
        }

        private fun headJson(rows: List<String>): String {
            val head = rows.map { idOf(it) }.maxOrNull() ?: return "[]"
            return "[{\"id\":\"$head\"}]"
        }

        private fun pageJson(
            url: HttpUrl,
            rows: List<String>,
            ignoreAfterCursor: Boolean = false,
            echoBoundaryRow: Boolean = false,
            descending: Boolean = false
        ): String {
            val pairs = rows.map { idOf(it) to it }.sortedBy { it.first }
            val bounds = url.queryParameterValues("id").orEmpty().filterNotNull()
            val after = bounds.firstOrNull { it.startsWith("gt.") }?.removePrefix("gt.")
            val max = bounds.firstOrNull { it.startsWith("lte.") }?.removePrefix("lte.")
            val limit = url.queryParameter("limit")!!.toInt()

            var filtered = pairs
                .filter { max == null || it.first <= max }
                .filter { ignoreAfterCursor || after == null || it.first > after }
            if (descending) filtered = filtered.reversed()
            if (echoBoundaryRow && after != null && filtered.none { it.first == after }) {
                pairs.firstOrNull { it.first == after }?.let { boundary ->
                    filtered = listOf(boundary) + filtered
                }
            }
            return filtered.take(limit).joinToString(prefix = "[", postfix = "]", separator = ",") { it.second }
        }

        private fun jsonResponse(request: Request, body: String, code: Int = 200): Response =
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code == 200) "OK" else "Server Error")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
    }

    // ------------------------------------------------------------------
    // Workbook helpers
    // ------------------------------------------------------------------

    private fun workbookFiles(bytes: ByteArray): Map<String, ByteArray> {
        val entries = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                assertFalse("Duplicate XLSX part ${entry.name}", entries.containsKey(entry.name))
                entries[entry.name] = zip.readBytes()
                zip.closeEntry()
            }
        }
        return entries
    }

    private fun worksheet(files: Map<String, ByteArray>, index: Int): Document =
        parseXml(files.getValue("xl/worksheets/sheet$index.xml"))

    private fun parseXml(bytes: ByteArray): Document {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
    }

    private fun elements(document: Document, tag: String): List<Element> {
        val nodes = document.getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun rowCells(row: Element): Map<String, Element> {
        val nodes = row.childNodes
        val cells = linkedMapOf<String, Element>()
        for (index in 0 until nodes.length) {
            val node = nodes.item(index)
            if (node is Element && node.tagName == "c") cells[node.getAttribute("r")] = node
        }
        return cells
    }

    private fun cellText(cell: Element?): String? {
        if (cell == null) return null
        val inline = cell.getElementsByTagName("is").item(0) as? Element
        val value = if (inline != null) {
            inline.getElementsByTagName("t").item(0) as? Element
        } else {
            cell.getElementsByTagName("v").item(0) as? Element
        }
        return value?.textContent
    }

    private fun cellFor(row: Element, headers: List<String>, header: String): String? {
        val index = headers.indexOf(header)
        require(index >= 0) { "Unknown header $header" }
        val rowNumber = row.getAttribute("r")
        return cellText(rowCells(row)[columnName(index) + rowNumber])
    }

    private fun columnName(index: Int): String {
        var remaining = index
        val name = StringBuilder()
        while (remaining >= 0) {
            name.append(('A'.code + remaining % 26).toChar())
            remaining = remaining / 26 - 1
        }
        return name.reverse().toString()
    }

    private companion object {
        const val PROJECT_URL = "https://project.supabase.co"
        const val ANON_KEY = "anon-key"
        const val ACCESS_TOKEN = "access-token"
        const val REFRESH_TOKEN = "refresh-token"

        val ID_PATTERN = Regex("\"id\"\\s*:\\s*\"([^\"]+)\"")

        fun idOf(rowJson: String): String =
            ID_PATTERN.find(rowJson)?.groupValues?.get(1)
                ?: throw IllegalStateException("Fake row is missing an id")

        fun jsonText(value: String?): String {
            if (value == null) return "null"
            val escaped = buildString {
                value.forEach { character ->
                    when (character) {
                        '\\' -> append("\\\\")
                        '"' -> append("\\\"")
                        '\n' -> append("\\n")
                        '\r' -> append("\\r")
                        '\t' -> append("\\t")
                        else -> append(character)
                    }
                }
            }
            return "\"$escaped\""
        }

        fun offerJson(
            id: String,
            ownerId: String = "user-1",
            fare: Double? = 12.5,
            rawText: String? = "UberX 12.50",
            profitable: Boolean = true,
            localId: Long? = 42
        ): String = """
            {
              "id":${jsonText(id)},
              "owner_id":${jsonText(ownerId)},
              "client_event_id":${jsonText("evt-$id")},
              "local_id":$localId,
              "timestamp":1764800000000,
              "created_at":"2026-12-04T09:30:00.000Z",
              "raw_text":${jsonText(rawText)},
              "fare":$fare,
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
              "hourly_rate":21,
              "category":"BUENA",
              "is_profitable":$profitable
            }
        """.trimIndent()

        fun completedTripJson(
            id: String,
            notes: String? = "aceptado",
            startedAt: String? = "2026-12-04T09:00:00.000Z",
            actualPay: Double? = 12.5
        ): String = """
            {
              "id":${jsonText(id)},
              "owner_id":"user-1",
              "client_event_id":${jsonText("trip-$id")},
              "created_at":"2026-12-04T09:30:00.000Z",
              "started_at":${jsonText(startedAt)},
              "completed_at":"2026-12-04T09:26:00.000Z",
              "estimated_pay":11,
              "actual_pay":$actualPay,
              "estimated_distance_km":9,
              "estimated_duration_min":22,
              "actual_duration_min":26,
              "profit_category":"BUENA",
              "driver_verdict":"OK",
              "driver_notes":${jsonText(notes)},
              "offer_raw_text":"UberX 12.50",
              "app_version":"1.0.197",
              "device_info":"test-device"
            }
        """.trimIndent()
    }
}
