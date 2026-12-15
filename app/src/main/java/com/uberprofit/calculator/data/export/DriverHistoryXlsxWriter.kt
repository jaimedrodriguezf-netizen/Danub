package com.uberprofit.calculator.data.export

import java.io.OutputStream
import java.math.BigDecimal
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Input for a driver history workbook.
 *
 * Every value is supplied by the caller. The writer does not query storage, compute analytics,
 * or read/write any file other than the provided [OutputStream]. Promo OCR columns are the only
 * derived values: they come directly from [OfferExportRow.rawText] or
 * [CompletedTripExportRow.offerRawText] and are never summed.
 */
data class DriverHistoryExportData(
    val offers: List<OfferExportRow> = emptyList(),
    val completedTrips: List<CompletedTripExportRow> = emptyList()
)

/**
 * One row of the `Ofertas` sheet.
 *
 * Field names mirror the legacy `public.trips` columns and the draft `public.driver_offers`
 * storage columns. [id] is text so it can carry either a legacy bigint id or a UUID. Null means
 * "not available"; zero is a real numeric value.
 */
data class OfferExportRow(
    val id: String? = null,
    val ownerId: String? = null,
    val clientEventId: String? = null,
    val localId: Long? = null,
    val timestamp: Long? = null,
    val createdAt: String? = null,
    val rawText: String? = null,
    val fare: Double? = null,
    val pickupDistanceKm: Double? = null,
    val pickupDurationMin: Int? = null,
    val tripDistanceKm: Double? = null,
    val tripDurationMin: Int? = null,
    val totalDistanceKm: Double? = null,
    val totalDurationMin: Int? = null,
    val operatingCost: Double? = null,
    val netProfit: Double? = null,
    val marginPercentage: Double? = null,
    val netRatePerKm: Double? = null,
    val hourlyRate: Double? = null,
    val category: String? = null,
    val isProfitable: Boolean? = null
)

/**
 * One row of the `Viajes completados` sheet.
 *
 * Field names mirror the legacy `public.completed_trips` columns and the draft
 * `public.driver_completed_trips` storage columns. Null means "not available"; zero is a real
 * numeric value.
 */
data class CompletedTripExportRow(
    val id: String? = null,
    val ownerId: String? = null,
    val clientEventId: String? = null,
    val createdAt: String? = null,
    val startedAt: String? = null,
    val completedAt: String? = null,
    val estimatedPay: Double? = null,
    val actualPay: Double? = null,
    val estimatedDistanceKm: Double? = null,
    val estimatedDurationMin: Int? = null,
    val actualDurationMin: Int? = null,
    val profitCategory: String? = null,
    val driverVerdict: String? = null,
    val driverNotes: String? = null,
    val offerRawText: String? = null,
    val appVersion: String? = null,
    val deviceInfo: String? = null,
    val driverRating: Int? = null,
    val ratingReason: String? = null,
    val ratingComment: String? = null,
    val paymentMatch: String? = null
)

/** Pure Kotlin OOXML/XLSX writer for the driver-scoped history export. */
object DriverHistoryXlsxWriter {

    const val OFFER_SHEET_NAME = "Ofertas"
    const val COMPLETED_TRIP_SHEET_NAME = "Viajes completados"
    const val PROMO_SHEET_NAME = "Promociones OCR"

    /** Explicit source-column contract for the `Ofertas` sheet, also emitted for an empty dataset. */
    val OFFER_HEADERS: List<String> = listOf(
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

    /** Explicit source-column contract for the `Viajes completados` sheet, also emitted for an empty dataset. */
    val COMPLETED_TRIP_HEADERS: List<String> = listOf(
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

    /** Explicit contract for the derived `Promociones OCR` sheet, also emitted for an empty dataset. */
    val PROMO_HEADERS: List<String> = listOf(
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

    private const val PROMO_AMOUNT_NOTE = "Mención OCR estimada; no verificada ni sumada como total"

    private const val XML_DECLARATION = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
    private const val SPREADSHEET_NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private const val RELATIONSHIPS_NS = "http://schemas.openxmlformats.org/package/2006/relationships"
    private const val DOCUMENT_REL_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val CONTENT_TYPES_NS = "http://schemas.openxmlformats.org/package/2006/content-types"

    private const val STYLE_HEADER = 1
    private const val STYLE_TEXT = 2
    private const val STYLE_DECIMAL = 3
    private const val STYLE_INTEGER = 4

    private val OFFER_WIDTHS = intArrayOf(20, 20, 20, 12, 16, 22, 60, 12, 18, 18, 18, 18, 18, 18, 16, 16, 18, 18, 16, 18, 14, 14, 60)
    private val COMPLETED_TRIP_WIDTHS = intArrayOf(20, 20, 20, 22, 22, 22, 12, 12, 18, 18, 18, 18, 14, 50, 60, 16, 30, 14, 60)
    private val PROMO_WIDTHS = intArrayOf(20, 12, 20, 18, 60, 18, 18, 20, 22, 20, 50)

    /**
     * Writes a complete XLSX workbook to [output]. The stream is flushed but not closed.
     *
     * An empty [DriverHistoryExportData] still produces every sheet with its full header row,
     * so callers and consumers can rely on a stable column contract.
     */
    fun write(output: OutputStream, data: DriverHistoryExportData) {
        val offerMentions = data.offers.map { PromoOcrExtractor.extract(it.rawText) }
        val completedMentions = data.completedTrips.map { PromoOcrExtractor.extract(it.offerRawText) }

        val entries = linkedMapOf(
            "[Content_Types].xml" to contentTypesXml(),
            "_rels/.rels" to rootRelationshipsXml(),
            "docProps/core.xml" to corePropertiesXml(),
            "docProps/app.xml" to appPropertiesXml(),
            "xl/workbook.xml" to workbookXml(),
            "xl/_rels/workbook.xml.rels" to workbookRelationshipsXml(),
            "xl/styles.xml" to stylesXml(),
            "xl/worksheets/sheet1.xml" to worksheetXml(
                headers = OFFER_HEADERS,
                widths = OFFER_WIDTHS,
                rows = data.offers.mapIndexed { index, row -> offerCells(row, offerMentions[index]) }
            ),
            "xl/worksheets/sheet2.xml" to worksheetXml(
                headers = COMPLETED_TRIP_HEADERS,
                widths = COMPLETED_TRIP_WIDTHS,
                rows = data.completedTrips.mapIndexed { index, row ->
                    completedTripCells(row, completedMentions[index])
                }
            ),
            "xl/worksheets/sheet3.xml" to worksheetXml(
                headers = PROMO_HEADERS,
                widths = PROMO_WIDTHS,
                rows = promoRows(data, offerMentions, completedMentions)
            )
        )

        val zip = ZipOutputStream(output)
        entries.forEach { (name, xml) ->
            val entry = ZipEntry(name)
            // Fixed DOS timestamp keeps the workbook bytes reproducible across runs.
            entry.time = 0L
            zip.putNextEntry(entry)
            zip.write(xml.toByteArray(StandardCharsets.UTF_8))
            zip.closeEntry()
        }
        zip.finish()
        zip.flush()
    }

    private fun offerCells(row: OfferExportRow, mentions: List<PromoOcrMention>): List<CellValue> = listOf(
        text(row.id),
        text(row.ownerId),
        text(row.clientEventId),
        long(row.localId),
        long(row.timestamp),
        text(row.createdAt),
        text(row.rawText),
        decimal(row.fare),
        decimal(row.pickupDistanceKm),
        integer(row.pickupDurationMin),
        decimal(row.tripDistanceKm),
        integer(row.tripDurationMin),
        decimal(row.totalDistanceKm),
        integer(row.totalDurationMin),
        decimal(row.operatingCost),
        decimal(row.netProfit),
        decimal(row.marginPercentage),
        decimal(row.netRatePerKm),
        decimal(row.hourlyRate),
        text(row.category),
        boolean(row.isProfitable),
        integer(mentions.size),
        multiline(mentions.map { it.rawLine })
    )

    private fun completedTripCells(
        row: CompletedTripExportRow,
        mentions: List<PromoOcrMention>
    ): List<CellValue> = listOf(
        text(row.id),
        text(row.ownerId),
        text(row.clientEventId),
        text(row.createdAt),
        text(row.startedAt),
        text(row.completedAt),
        decimal(row.estimatedPay),
        decimal(row.actualPay),
        decimal(row.estimatedDistanceKm),
        integer(row.estimatedDurationMin),
        integer(row.actualDurationMin),
        text(row.profitCategory),
        text(row.driverVerdict),
        text(row.driverNotes),
        text(row.offerRawText),
        text(row.appVersion),
        text(row.deviceInfo),
        integer(row.driverRating),
        text(row.ratingReason),
        text(row.ratingComment),
        text(row.paymentMatch),
        integer(mentions.size),
        multiline(mentions.map { it.rawLine })
    )

    private fun promoRows(
        data: DriverHistoryExportData,
        offerMentions: List<List<PromoOcrMention>>,
        completedMentions: List<List<PromoOcrMention>>
    ): List<List<CellValue>> {
        val rows = mutableListOf<List<CellValue>>()
        data.offers.forEachIndexed { index, offer ->
            appendPromoRows(rows, OFFER_SHEET_NAME, index + 2, offer.id, offerMentions[index])
        }
        data.completedTrips.forEachIndexed { index, trip ->
            appendPromoRows(rows, COMPLETED_TRIP_SHEET_NAME, index + 2, trip.id, completedMentions[index])
        }
        return rows
    }

    private fun appendPromoRows(
        target: MutableList<List<CellValue>>,
        sourceSheet: String,
        sourceRow: Int,
        sourceId: String?,
        mentions: List<PromoOcrMention>
    ) {
        mentions.forEachIndexed { mentionIndex, mention ->
            if (mention.amounts.isEmpty()) {
                target += promoRow(sourceSheet, sourceRow, sourceId, mentionIndex + 1, mention, null)
            } else {
                mention.amounts.forEachIndexed { amountIndex, amount ->
                    target += promoRow(
                        sourceSheet,
                        sourceRow,
                        sourceId,
                        mentionIndex + 1,
                        mention,
                        amountIndex + 1 to amount
                    )
                }
            }
        }
    }

    private fun promoRow(
        sourceSheet: String,
        sourceRow: Int,
        sourceId: String?,
        mentionIndex: Int,
        mention: PromoOcrMention,
        amountEntry: Pair<Int, PromoOcrAmount>?
    ): List<CellValue> {
        val amount = amountEntry?.second
        return listOf(
            text(sourceSheet),
            integer(sourceRow),
            text(sourceId),
            integer(mentionIndex),
            text(mention.rawLine),
            text(mention.keyword),
            amountEntry?.let { integer(it.first) } ?: CellValue.Blank,
            amount?.let { text(it.rawText) } ?: CellValue.Blank,
            amount?.let { decimal(it.estimatedValue) } ?: CellValue.Blank,
            amount?.let { boolean(it.isEstimate) } ?: CellValue.Blank,
            amount?.let { text(PROMO_AMOUNT_NOTE) } ?: CellValue.Blank
        )
    }

    private fun worksheetXml(headers: List<String>, widths: IntArray, rows: List<List<CellValue>>): String {
        val lastColumn = columnName(headers.lastIndex)
        val lastRow = rows.size + 1
        val range = "A1:$lastColumn$lastRow"
        return buildString {
            append(XML_DECLARATION)
            append("<worksheet xmlns=\"").append(SPREADSHEET_NS).append("\">")
            append("<dimension ref=\"").append(range).append("\"/>")
            append("<sheetViews><sheetView workbookViewId=\"0\">")
            append("<pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/>")
            append("<selection pane=\"bottomLeft\" activeCell=\"A2\" sqref=\"A2\"/>")
            append("</sheetView></sheetViews>")
            append("<sheetFormatPr defaultRowHeight=\"15\"/>")
            append("<cols>")
            widths.forEachIndexed { index, width ->
                append("<col min=\"").append(index + 1)
                    .append("\" max=\"").append(index + 1)
                    .append("\" width=\"").append(width)
                    .append("\" customWidth=\"1\"/>")
            }
            append("</cols>")
            append("<sheetData>")
            append(rowXml(1, headers.map { CellValue.Text(it, STYLE_HEADER) }))
            rows.forEachIndexed { index, cells ->
                append(rowXml(index + 2, cells))
            }
            append("</sheetData>")
            append("<autoFilter ref=\"").append(range).append("\"/>")
            append("</worksheet>")
        }
    }

    private fun rowXml(rowNumber: Int, cells: List<CellValue>): String = buildString {
        append("<row r=\"").append(rowNumber).append("\">")
        cells.forEachIndexed { index, cell ->
            if (cell !is CellValue.Blank) {
                append(cellXml(columnName(index) + rowNumber, cell))
            }
        }
        append("</row>")
    }

    private fun cellXml(reference: String, cell: CellValue): String = when (cell) {
        is CellValue.Text ->
            "<c r=\"$reference\" s=\"${cell.style}\" t=\"inlineStr\"><is><t xml:space=\"preserve\">" +
                escapeXml(cell.value) + "</t></is></c>"
        is CellValue.Decimal ->
            "<c r=\"$reference\" s=\"$STYLE_DECIMAL\"><v>${decimalString(cell.value)}</v></c>"
        is CellValue.Integer ->
            "<c r=\"$reference\" s=\"$STYLE_INTEGER\"><v>${cell.value}</v></c>"
        is CellValue.BooleanValue ->
            "<c r=\"$reference\" t=\"b\"><v>${if (cell.value) 1 else 0}</v></c>"
        CellValue.Blank -> ""
    }

    private fun text(value: String?): CellValue =
        if (value == null) CellValue.Blank else CellValue.Text(value, STYLE_TEXT)

    private fun multiline(lines: List<String>): CellValue =
        if (lines.isEmpty()) CellValue.Blank else CellValue.Text(lines.joinToString("\n"), STYLE_TEXT)

    private fun decimal(value: Double?): CellValue =
        if (value == null) CellValue.Blank else CellValue.Decimal(value)

    private fun integer(value: Int?): CellValue =
        if (value == null) CellValue.Blank else CellValue.Integer(value.toLong())

    private fun long(value: Long?): CellValue =
        if (value == null) CellValue.Blank else CellValue.Integer(value)

    private fun boolean(value: Boolean?): CellValue =
        if (value == null) CellValue.Blank else CellValue.BooleanValue(value)

    private fun decimalString(value: Double): String {
        require(value.isFinite()) { "Numeric cell value must be finite: $value" }
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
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

    private fun escapeXml(value: String): String = buildString(value.length) {
        value.forEach { character ->
            when (character) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                '\t', '\n', '\r' -> append(character)
                else -> if (character >= ' ') append(character)
            }
        }
    }

    private fun contentTypesXml(): String =
        XML_DECLARATION +
            "<Types xmlns=\"$CONTENT_TYPES_NS\">" +
            "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
            "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
            "<Override PartName=\"/xl/workbook.xml\" " +
            "ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
            "<Override PartName=\"/xl/worksheets/sheet1.xml\" " +
            "ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
            "<Override PartName=\"/xl/worksheets/sheet2.xml\" " +
            "ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
            "<Override PartName=\"/xl/worksheets/sheet3.xml\" " +
            "ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
            "<Override PartName=\"/xl/styles.xml\" " +
            "ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>" +
            "<Override PartName=\"/docProps/core.xml\" " +
            "ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>" +
            "<Override PartName=\"/docProps/app.xml\" " +
            "ContentType=\"application/vnd.openxmlformats-officedocument.extended-properties+xml\"/>" +
            "</Types>"

    private fun rootRelationshipsXml(): String =
        XML_DECLARATION +
            "<Relationships xmlns=\"$RELATIONSHIPS_NS\">" +
            "<Relationship Id=\"rId1\" Type=\"$DOCUMENT_REL_NS/officeDocument\" Target=\"xl/workbook.xml\"/>" +
            "<Relationship Id=\"rId2\" " +
            "Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" " +
            "Target=\"docProps/core.xml\"/>" +
            "<Relationship Id=\"rId3\" Type=\"$DOCUMENT_REL_NS/extended-properties\" Target=\"docProps/app.xml\"/>" +
            "</Relationships>"

    private fun workbookRelationshipsXml(): String =
        XML_DECLARATION +
            "<Relationships xmlns=\"$RELATIONSHIPS_NS\">" +
            "<Relationship Id=\"rId1\" Type=\"$DOCUMENT_REL_NS/worksheet\" " +
            "Target=\"worksheets/sheet1.xml\"/>" +
            "<Relationship Id=\"rId2\" Type=\"$DOCUMENT_REL_NS/worksheet\" " +
            "Target=\"worksheets/sheet2.xml\"/>" +
            "<Relationship Id=\"rId3\" Type=\"$DOCUMENT_REL_NS/worksheet\" " +
            "Target=\"worksheets/sheet3.xml\"/>" +
            "<Relationship Id=\"rId4\" Type=\"$DOCUMENT_REL_NS/styles\" Target=\"styles.xml\"/>" +
            "</Relationships>"

    private fun workbookXml(): String =
        XML_DECLARATION +
            "<workbook xmlns=\"$SPREADSHEET_NS\" xmlns:r=\"$DOCUMENT_REL_NS\">" +
            "<sheets>" +
            "<sheet name=\"$OFFER_SHEET_NAME\" sheetId=\"1\" r:id=\"rId1\"/>" +
            "<sheet name=\"$COMPLETED_TRIP_SHEET_NAME\" sheetId=\"2\" r:id=\"rId2\"/>" +
            "<sheet name=\"$PROMO_SHEET_NAME\" sheetId=\"3\" r:id=\"rId3\"/>" +
            "</sheets>" +
            "</workbook>"

    private fun stylesXml(): String =
        XML_DECLARATION +
            "<styleSheet xmlns=\"$SPREADSHEET_NS\">" +
            "<numFmts count=\"1\"><numFmt numFmtId=\"164\" formatCode=\"0.00\"/></numFmts>" +
            "<fonts count=\"2\">" +
            "<font><sz val=\"11\"/><name val=\"Calibri\"/><family val=\"2\"/></font>" +
            "<font><b/><sz val=\"11\"/><color theme=\"1\"/><name val=\"Calibri\"/><family val=\"2\"/></font>" +
            "</fonts>" +
            "<fills count=\"3\">" +
            "<fill><patternFill patternType=\"none\"/></fill>" +
            "<fill><patternFill patternType=\"gray125\"/></fill>" +
            "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFD9E1F2\"/>" +
            "<bgColor indexed=\"64\"/></patternFill></fill>" +
            "</fills>" +
            "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>" +
            "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>" +
            "<cellXfs count=\"5\">" +
            "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>" +
            "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"2\" borderId=\"0\" xfId=\"0\" " +
            "applyFont=\"1\" applyFill=\"1\" applyAlignment=\"1\">" +
            "<alignment vertical=\"center\" wrapText=\"1\"/></xf>" +
            "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyAlignment=\"1\">" +
            "<alignment vertical=\"top\" wrapText=\"1\"/></xf>" +
            "<xf numFmtId=\"164\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>" +
            "<xf numFmtId=\"1\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>" +
            "</cellXfs>" +
            "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>" +
            "</styleSheet>"

    private fun corePropertiesXml(): String =
        XML_DECLARATION +
            "<cp:coreProperties " +
            "xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\" " +
            "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
            "xmlns:dcterms=\"http://purl.org/dc/terms/\" " +
            "xmlns:dcmitype=\"http://purl.org/dc/dcmitype/\" " +
            "xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">" +
            "<dc:creator>Danub</dc:creator>" +
            "<cp:lastModifiedBy>Danub</cp:lastModifiedBy>" +
            "<dc:title>Historial de viajes</dc:title>" +
            "</cp:coreProperties>"

    private fun appPropertiesXml(): String =
        XML_DECLARATION +
            "<Properties " +
            "xmlns=\"http://schemas.openxmlformats.org/officeDocument/2006/extended-properties\" " +
            "xmlns:vt=\"http://schemas.openxmlformats.org/officeDocument/2006/docPropsVTypes\">" +
            "<Application>Danub</Application>" +
            "<DocSecurity>0</DocSecurity>" +
            "<ScaleCrop>false</ScaleCrop>" +
            "<LinksUpToDate>false</LinksUpToDate>" +
            "<SharedDoc>false</SharedDoc>" +
            "<HyperlinksChanged>false</HyperlinksChanged>" +
            "<AppVersion>1.0</AppVersion>" +
            "</Properties>"

    private sealed interface CellValue {
        data class Text(val value: String, val style: Int) : CellValue
        data class Decimal(val value: Double) : CellValue
        data class Integer(val value: Long) : CellValue
        data class BooleanValue(val value: Boolean) : CellValue
        data object Blank : CellValue
    }
}
