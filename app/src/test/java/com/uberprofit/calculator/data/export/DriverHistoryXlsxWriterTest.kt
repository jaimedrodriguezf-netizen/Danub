package com.uberprofit.calculator.data.export

import org.junit.Assert.assertArrayEquals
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
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class DriverHistoryXlsxWriterTest {

    private val promoRichRawText = """
        UberX Ñandú
        ${'$'}12.50
        +${'$'}0.34 por inicio de viaje
        Recargo dinámico: +${'$'}1.10
        Desafío: ${'$'}31 por 60 viajes
        Bono ${'$'}2.25 + propina extra ${'$'}0.75
        Promoción especial sin monto
        Viaje: 35 min (8.2 km)
        ${'$'}1.52/km (estimado)
    """.trimIndent()

    private val expectedOfferHeaders = listOf(
        "id",
        "owner_id",
        "client_event_id",
        "local_id",
        "timestamp",
        "created_at",
        "raw_text",
        "fare",
        "pickup_distance_km",
        "pickup_duration_min",
        "trip_distance_km",
        "trip_duration_min",
        "total_distance_km",
        "total_duration_min",
        "operating_cost",
        "net_profit",
        "margin_percentage",
        "net_rate_per_km",
        "hourly_rate",
        "category",
        "is_profitable",
        "promo_ocr_mention_count",
        "promo_ocr_mentions"
    )

    private val expectedCompletedHeaders = listOf(
        "id",
        "owner_id",
        "client_event_id",
        "created_at",
        "started_at",
        "completed_at",
        "estimated_pay",
        "actual_pay",
        "estimated_distance_km",
        "estimated_duration_min",
        "actual_duration_min",
        "profit_category",
        "driver_verdict",
        "driver_notes",
        "offer_raw_text",
        "app_version",
        "device_info",
        "driver_rating",
        "rating_reason",
        "rating_comment",
        "payment_match",
        "promo_ocr_mention_count",
        "promo_ocr_mentions"
    )

    private val expectedPromoHeaders = listOf(
        "source_sheet",
        "source_row",
        "source_id",
        "promo_mention_index",
        "promo_mention_text",
        "promo_keyword",
        "promo_amount_index",
        "promo_amount_text",
        "promo_amount_estimate_usd",
        "promo_amount_is_estimate",
        "promo_amount_note"
    )

    @Test
    fun `writes a complete xlsx package with three ordered sheets`() {
        val files = workbookFiles(DriverHistoryExportData())

        requiredEntries.forEach { name ->
            assertTrue("Missing XLSX part $name", files.containsKey(name))
        }
        files.filterKeys { it.endsWith(".xml") || it.endsWith(".rels") }.forEach { (name, bytes) ->
            assertNotNull("Invalid XML in $name", parseXml(bytes))
        }

        val workbook = parseXml(files.getValue("xl/workbook.xml"))
        val sheetNames = elements(workbook, "sheet").map { it.getAttribute("name") }
        assertEquals(
            listOf(
                DriverHistoryXlsxWriter.OFFER_SHEET_NAME,
                DriverHistoryXlsxWriter.COMPLETED_TRIP_SHEET_NAME,
                DriverHistoryXlsxWriter.PROMO_SHEET_NAME
            ),
            sheetNames
        )
    }

    @Test
    fun `empty dataset emits all explicit header contracts and filter ranges`() {
        val files = workbookFiles(DriverHistoryExportData())

        assertHeaderOnlySheet(files, sheetIndex = 1, expectedHeaders = expectedOfferHeaders, expectedRef = "A1:W1")
        assertHeaderOnlySheet(files, sheetIndex = 2, expectedHeaders = expectedCompletedHeaders, expectedRef = "A1:W1")
        assertHeaderOnlySheet(files, sheetIndex = 3, expectedHeaders = expectedPromoHeaders, expectedRef = "A1:K1")
        assertEquals(expectedOfferHeaders, DriverHistoryXlsxWriter.OFFER_HEADERS)
        assertEquals(expectedCompletedHeaders, DriverHistoryXlsxWriter.COMPLETED_TRIP_HEADERS)
        assertEquals(expectedPromoHeaders, DriverHistoryXlsxWriter.PROMO_HEADERS)
    }

    @Test
    fun `offer sheet preserves every source column and derives promo summaries`() {
        val data = DriverHistoryExportData(
            offers = listOf(fullOffer(promoRichRawText))
        )

        val sheet = worksheet(files = workbookFiles(data), index = 1)
        assertEquals("A1:W2", autoFilterRef(sheet))
        val row = rowCells(elements(sheet, "row")[1])

        assertEquals("oferta-ñ-1", cellText(row["A2"]))
        assertEquals("11111111-1111-4111-8111-111111111111", cellText(row["B2"]))
        assertEquals("evento-cliente-1", cellText(row["C2"]))
        assertEquals("42", cellText(row["D2"]))
        assertEquals("1764800000000", cellText(row["E2"]))
        assertEquals("2026-12-03T18:15:00+00:00", cellText(row["F2"]))
        assertEquals(promoRichRawText, cellText(row["G2"]))
        assertEquals("12.5", cellText(row["H2"]))
        assertEquals("2.1", cellText(row["I2"]))
        assertEquals("10", cellText(row["J2"]))
        assertEquals("6.1", cellText(row["K2"]))
        assertEquals("25", cellText(row["L2"]))
        assertEquals("8.2", cellText(row["M2"]))
        assertEquals("35", cellText(row["N2"]))
        assertEquals("3.28", cellText(row["O2"]))
        assertEquals("9.22", cellText(row["P2"]))
        assertEquals("73.76", cellText(row["Q2"]))
        assertEquals("1.52", cellText(row["R2"]))
        assertEquals("15.81", cellText(row["S2"]))
        assertEquals("UberX Ñandú", cellText(row["T2"]))
        assertEquals("1", cellText(row["U2"]))
        assertEquals("b", row.getValue("U2").getAttribute("t"))
        assertEquals("5", cellText(row["V2"]))
        assertEquals(
            listOf(
                "+${'$'}0.34 por inicio de viaje",
                "Recargo dinámico: +${'$'}1.10",
                "Desafío: ${'$'}31 por 60 viajes",
                "Bono ${'$'}2.25 + propina extra ${'$'}0.75",
                "Promoción especial sin monto"
            ).joinToString("\n"),
            cellText(row["W2"])
        )
        listOf("A", "B", "C", "F", "G", "T", "W").forEach { column ->
            assertEquals("inlineStr", row.getValue("${column}2").getAttribute("t"))
        }
    }

    @Test
    fun `completed trip sheet preserves every source column and metadata`() {
        val data = DriverHistoryExportData(
            completedTrips = listOf(fullCompletedTrip())
        )

        val sheet = worksheet(workbookFiles(data), index = 2)
        assertEquals("A1:W2", autoFilterRef(sheet))
        val row = rowCells(elements(sheet, "row")[1])

        assertEquals("viaje-1", cellText(row["A2"]))
        assertEquals("22222222-2222-4222-8222-222222222222", cellText(row["B2"]))
        assertEquals("evento-viaje-1", cellText(row["C2"]))
        assertEquals("2026-12-03T18:20:00+00:00", cellText(row["D2"]))
        assertEquals("2026-12-03T18:20:00+00:00", cellText(row["E2"]))
        assertEquals("2026-12-03T18:55:00+00:00", cellText(row["F2"]))
        assertEquals("12.5", cellText(row["G2"]))
        assertEquals("13", cellText(row["H2"]))
        assertEquals("8.2", cellText(row["I2"]))
        assertEquals("35", cellText(row["J2"]))
        assertEquals("34", cellText(row["K2"]))
        assertEquals("GOOD", cellText(row["L2"]))
        assertEquals("OK", cellText(row["M2"]))
        assertEquals("Nota con ñ y\nsegunda línea", cellText(row["N2"]))
        assertEquals("Bono: ${'$'}2.50\nViaje: 35 min", cellText(row["O2"]))
        assertEquals("1.0.197", cellText(row["P2"]))
        assertEquals("Android 14 / test-device", cellText(row["Q2"]))
        assertEquals("4", cellText(row["R2"]))
        assertEquals("ZONA_SEGURA", cellText(row["S2"]))
        assertEquals("Todo bien", cellText(row["T2"]))
        assertEquals("SAME", cellText(row["U2"]))
        assertEquals("1", cellText(row["V2"]))
        assertEquals("Bono: ${'$'}2.50", cellText(row["W2"]))
        listOf("A", "B", "C", "D", "E", "F", "L", "M", "N", "O", "P", "Q", "S", "T", "U", "W").forEach { column ->
            assertEquals("inlineStr", row.getValue("${column}2").getAttribute("t"))
        }
    }

    @Test
    fun `null zero and false remain distinguishable source values`() {
        val data = DriverHistoryExportData(
            offers = listOf(
                OfferExportRow(
                    localId = 0L,
                    timestamp = 0L,
                    fare = 0.0,
                    pickupDurationMin = 0,
                    totalDistanceKm = 0.0,
                    totalDurationMin = 0,
                    netProfit = 0.0,
                    hourlyRate = 0.0,
                    isProfitable = false
                ),
                OfferExportRow(id = "solo-nulos", localId = null, isProfitable = null)
            )
        )

        val rows = elements(worksheet(workbookFiles(data), index = 1), "row")
        val zeroRow = rowCells(rows[1])
        val nullRow = rowCells(rows[2])

        listOf("D2" to "0", "E2" to "0", "H2" to "0", "J2" to "0", "M2" to "0", "N2" to "0", "P2" to "0", "S2" to "0", "V2" to "0").forEach { (ref, expected) ->
            assertEquals(expected, cellText(zeroRow[ref]))
            assertNull("$ref must be numeric", zeroRow.getValue(ref).getAttributeNode("t"))
        }
        assertEquals("0", cellText(zeroRow["U2"]))
        assertEquals("b", zeroRow.getValue("U2").getAttribute("t"))
        listOf("F2", "G2", "T2", "W2").forEach { ref -> assertNull(zeroRow[ref]) }

        listOf("D3", "E3", "H3", "J3", "M3", "N3", "P3", "S3", "U3", "W3").forEach { ref -> assertNull(nullRow[ref]) }
        assertEquals("0", cellText(nullRow["V3"]))
        assertNull(nullRow.getValue("V3").getAttributeNode("t"))
    }

    @Test
    fun `text that starts with an equals sign is never written as a formula`() {
        val data = DriverHistoryExportData(
            offers = listOf(OfferExportRow(id = "oferta-1", rawText = "=SUM(A1:A2)\n+${'$'}1.00 por inicio de viaje")),
            completedTrips = listOf(
                CompletedTripExportRow(
                    id = "viaje-1",
                    driverNotes = "=HYPERLINK(\"x\")",
                    offerRawText = "=1+1",
                    deviceInfo = "@cmd"
                )
            )
        )

        val files = workbookFiles(data)
        val offerSheet = String(files.getValue("xl/worksheets/sheet1.xml"), StandardCharsets.UTF_8)
        val completedSheet = String(files.getValue("xl/worksheets/sheet2.xml"), StandardCharsets.UTF_8)
        val promoSheet = String(files.getValue("xl/worksheets/sheet3.xml"), StandardCharsets.UTF_8)
        val offerRow = rowCells(elements(parseXml(files.getValue("xl/worksheets/sheet1.xml")), "row")[1])
        val completedRow = rowCells(elements(parseXml(files.getValue("xl/worksheets/sheet2.xml")), "row")[1])

        assertFalse(offerSheet.contains("<f"))
        assertFalse(completedSheet.contains("<f"))
        assertFalse(promoSheet.contains("<f"))
        assertEquals("inlineStr", offerRow.getValue("G2").getAttribute("t"))
        assertEquals("=SUM(A1:A2)\n+${'$'}1.00 por inicio de viaje", cellText(offerRow["G2"]))
        assertEquals("inlineStr", completedRow.getValue("N2").getAttribute("t"))
        assertEquals("=HYPERLINK(\"x\")", cellText(completedRow["N2"]))
        assertEquals("inlineStr", completedRow.getValue("O2").getAttribute("t"))
        assertEquals("=1+1", cellText(completedRow["O2"]))
        assertEquals("inlineStr", completedRow.getValue("Q2").getAttribute("t"))
        assertEquals("@cmd", cellText(completedRow["Q2"]))
    }

    @Test
    fun `finance integer timestamp and boolean cells keep their native types and formats`() {
        val data = DriverHistoryExportData(
            offers = listOf(fullOffer(promoRichRawText)),
            completedTrips = listOf(fullCompletedTrip())
        )

        val files = workbookFiles(data)
        val styles = parseXml(files.getValue("xl/styles.xml"))
        val offerRow = rowCells(elements(worksheet(files, index = 1), "row")[1])
        val completedRow = rowCells(elements(worksheet(files, index = 2), "row")[1])

        listOf("D2", "E2", "J2", "L2", "N2", "V2").forEach { ref ->
            assertNull("$ref must be numeric", offerRow.getValue(ref).getAttributeNode("t"))
            assertEquals("0", numberFormat(styles, offerRow.getValue(ref).getAttribute("s").toInt()))
        }
        listOf("H2", "I2", "K2", "M2", "O2", "P2", "Q2", "R2", "S2").forEach { ref ->
            assertNull("$ref must be numeric", offerRow.getValue(ref).getAttributeNode("t"))
            assertEquals("0.00", numberFormat(styles, offerRow.getValue(ref).getAttribute("s").toInt()))
        }
        assertEquals("b", offerRow.getValue("U2").getAttribute("t"))
        assertEquals("1", cellText(offerRow["U2"]))

        listOf("J2", "K2", "R2", "V2").forEach { ref ->
            assertNull("$ref must be numeric", completedRow.getValue(ref).getAttributeNode("t"))
            assertEquals("0", numberFormat(styles, completedRow.getValue(ref).getAttribute("s").toInt()))
        }
        listOf("G2", "H2", "I2").forEach { ref ->
            assertNull("$ref must be numeric", completedRow.getValue(ref).getAttributeNode("t"))
            assertEquals("0.00", numberFormat(styles, completedRow.getValue(ref).getAttribute("s").toInt()))
        }
    }

    @Test
    fun `promo sheet preserves every individual amount without summing or relabeling`() {
        val data = DriverHistoryExportData(
            offers = listOf(fullOffer(promoRichRawText)),
            completedTrips = listOf(fullCompletedTrip())
        )

        val files = workbookFiles(data)
        val sheet = worksheet(files, index = 3)
        val rows = elements(sheet, "row")
        assertEquals(8, rows.size)
        assertEquals("A1:K8", autoFilterRef(sheet))

        val expectedAmounts = listOf(0.34, 1.10, 31.0, 2.25, 0.75, 2.5)
        val actualAmounts = (1 until rows.size).mapNotNull { index ->
            cellText(rowCells(rows[index])["I${index + 1}"])?.toDoubleOrNull()
        }
        assertEquals(expectedAmounts, actualAmounts)
        assertFalse(String(files.getValue("xl/worksheets/sheet3.xml"), StandardCharsets.UTF_8).contains("35.44"))

        val first = rowCells(rows[1])
        assertEquals("Ofertas", cellText(first["A2"]))
        assertEquals("2", cellText(first["B2"]))
        assertEquals("oferta-ñ-1", cellText(first["C2"]))
        assertEquals("1", cellText(first["D2"]))
        assertEquals("+${'$'}0.34 por inicio de viaje", cellText(first["E2"]))
        assertEquals("inicio de viaje", cellText(first["F2"]))
        assertEquals("1", cellText(first["G2"]))
        assertEquals("+${'$'}0.34", cellText(first["H2"]))
        assertEquals("0.34", cellText(first["I2"]))
        assertEquals("b", first.getValue("J2").getAttribute("t"))
        assertEquals("1", cellText(first["J2"]))
        assertTrue(cellText(first["K2"]).orEmpty().contains("Mención OCR estimada"))

        val secondAmount = rowCells(rows[4])
        assertEquals("4", cellText(secondAmount["D5"]))
        assertEquals("1", cellText(secondAmount["G5"]))
        assertEquals("${'$'}2.25", cellText(secondAmount["H5"]))
        val thirdAmount = rowCells(rows[5])
        assertEquals("4", cellText(thirdAmount["D6"]))
        assertEquals("2", cellText(thirdAmount["G6"]))
        assertEquals("${'$'}0.75", cellText(thirdAmount["H6"]))

        val noAmount = rowCells(rows[6])
        assertEquals("Promoción especial sin monto", cellText(noAmount["E7"]))
        assertNull(noAmount["G7"])
        assertNull(noAmount["H7"])
        assertNull(noAmount["I7"])
        assertNull(noAmount["J7"])
        assertNull(noAmount["K7"])

        val completed = rowCells(rows[7])
        assertEquals("Viajes completados", cellText(completed["A8"]))
        assertEquals("2", cellText(completed["B8"]))
        assertEquals("viaje-1", cellText(completed["C8"]))
        assertEquals("Bono: ${'$'}2.50", cellText(completed["E8"]))
        assertEquals("bono", cellText(completed["F8"]))
        assertEquals("${'$'}2.50", cellText(completed["H8"]))
        assertEquals("2.5", cellText(completed["I8"]))
        assertEquals("b", completed.getValue("J8").getAttribute("t"))
        assertEquals("1", cellText(completed["J8"]))
        assertTrue(cellText(completed["K8"]).orEmpty().contains("Mención OCR estimada"))
    }

    @Test
    fun `identical input produces byte-identical workbooks`() {
        val data = DriverHistoryExportData(
            offers = listOf(fullOffer(promoRichRawText)),
            completedTrips = listOf(fullCompletedTrip())
        )

        assertArrayEquals(write(data), write(data))
    }

    private fun fullOffer(rawText: String) = OfferExportRow(
        id = "oferta-ñ-1",
        ownerId = "11111111-1111-4111-8111-111111111111",
        clientEventId = "evento-cliente-1",
        localId = 42L,
        timestamp = 1_764_800_000_000L,
        createdAt = "2026-12-03T18:15:00+00:00",
        rawText = rawText,
        fare = 12.5,
        pickupDistanceKm = 2.1,
        pickupDurationMin = 10,
        tripDistanceKm = 6.1,
        tripDurationMin = 25,
        totalDistanceKm = 8.2,
        totalDurationMin = 35,
        operatingCost = 3.28,
        netProfit = 9.22,
        marginPercentage = 73.76,
        netRatePerKm = 1.52,
        hourlyRate = 15.81,
        category = "UberX Ñandú",
        isProfitable = true
    )

    private fun fullCompletedTrip() = CompletedTripExportRow(
        id = "viaje-1",
        ownerId = "22222222-2222-4222-8222-222222222222",
        clientEventId = "evento-viaje-1",
        createdAt = "2026-12-03T18:20:00+00:00",
        startedAt = "2026-12-03T18:20:00+00:00",
        completedAt = "2026-12-03T18:55:00+00:00",
        estimatedPay = 12.5,
        actualPay = 13.0,
        estimatedDistanceKm = 8.2,
        estimatedDurationMin = 35,
        actualDurationMin = 34,
        profitCategory = "GOOD",
        driverVerdict = "OK",
        driverNotes = "Nota con ñ y\nsegunda línea",
        offerRawText = "Bono: ${'$'}2.50\nViaje: 35 min",
        appVersion = "1.0.197",
        deviceInfo = "Android 14 / test-device",
        driverRating = 4,
        ratingReason = "ZONA_SEGURA",
        ratingComment = "Todo bien",
        paymentMatch = "SAME"
    )

    private fun assertHeaderOnlySheet(
        files: Map<String, ByteArray>,
        sheetIndex: Int,
        expectedHeaders: List<String>,
        expectedRef: String
    ) {
        val sheet = worksheet(files, sheetIndex)
        val rows = elements(sheet, "row")
        assertEquals(1, rows.size)

        val cells = rowCells(rows[0])
        assertEquals(expectedHeaders.size, cells.size)
        expectedHeaders.forEachIndexed { index, header ->
            assertEquals(header, cellText(cells.getValue(columnName(index) + "1")))
        }
        assertEquals(expectedRef, autoFilterRef(sheet))
        assertEquals(expectedRef, (sheet.getElementsByTagName("dimension").item(0) as Element).getAttribute("ref"))
    }

    private fun workbookFiles(data: DriverHistoryExportData): Map<String, ByteArray> {
        val entries = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(write(data))).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                assertFalse("Duplicate XLSX part ${entry.name}", entries.containsKey(entry.name))
                entries[entry.name] = zip.readBytes()
                zip.closeEntry()
            }
        }
        return entries
    }

    private fun write(data: DriverHistoryExportData): ByteArray {
        val output = ByteArrayOutputStream()
        DriverHistoryXlsxWriter.write(output, data)
        return output.toByteArray()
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
            if (node is Element && node.tagName == "c") {
                cells[node.getAttribute("r")] = node
            }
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

    private fun autoFilterRef(sheet: Document): String =
        (sheet.getElementsByTagName("autoFilter").item(0) as Element).getAttribute("ref")

    private fun numberFormat(styles: Document, styleIndex: Int): String {
        val xfs = styles.getElementsByTagName("cellXfs").item(0) as Element
        val xf = xfs.getElementsByTagName("xf").item(styleIndex) as Element
        val numFmtId = xf.getAttribute("numFmtId")
        val custom = elements(styles, "numFmt").associate { it.getAttribute("numFmtId") to it.getAttribute("formatCode") }
        return custom[numFmtId] ?: when (numFmtId) {
            "0" -> "General"
            "1" -> "0"
            "2" -> "0.00"
            else -> numFmtId
        }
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
        val requiredEntries = listOf(
            "[Content_Types].xml",
            "_rels/.rels",
            "docProps/core.xml",
            "docProps/app.xml",
            "xl/workbook.xml",
            "xl/_rels/workbook.xml.rels",
            "xl/styles.xml",
            "xl/worksheets/sheet1.xml",
            "xl/worksheets/sheet2.xml",
            "xl/worksheets/sheet3.xml"
        )
    }
}
