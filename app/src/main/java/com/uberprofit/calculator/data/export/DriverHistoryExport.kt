package com.uberprofit.calculator.data.export

import com.uberprofit.calculator.data.remote.DriverCompletedTripRow
import com.uberprofit.calculator.data.remote.DriverHistoryClient
import com.uberprofit.calculator.data.remote.DriverHistoryPage
import com.uberprofit.calculator.data.remote.DriverHistorySession
import com.uberprofit.calculator.data.remote.DriverHistoryTable
import com.uberprofit.calculator.data.remote.DriverOfferRow
import kotlinx.coroutines.CancellationException
import java.io.OutputStream

/**
 * Raised when a driver history export cannot be completed faithfully.
 *
 * The export never reports success for a partial read: a failing page, a stalled cursor, a
 * foreign-owner row or an exceeded bound aborts the whole export before the workbook is written.
 */
class DriverHistoryExportException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Row counts written to the workbook, so a caller can confirm what was exported. */
data class DriverHistoryExportSummary(
    val offerCount: Int,
    val completedTripCount: Int
)

/**
 * Transport-to-writer foundation for the in-app XLSX export (spec S1-S4).
 *
 * This is the only place that joins the authenticated, owner-scoped transport
 * ([DriverHistoryClient]) with the pure workbook writer ([DriverHistoryXlsxWriter]).
 *
 * Consistency and safety properties:
 *  * The newest row id of each private table is pinned with [DriverHistoryClient.fetchSnapshotHead]
 *    before paging, and every page is requested with that `snapshotMaxId`, so rows stored while the
 *    export runs cannot shift or extend the pages.
 *  * Both tables are read only through keyset pagination (`afterId` + `nextCursor`); the cursor must
 *    advance and a row id may never repeat, otherwise the export fails instead of looping or
 *    duplicating rows.
 *  * Only the private `driver_offers` / `driver_completed_trips` tables are read. The legacy public
 *    history is never queried and nothing is backfilled.
 *  * Rows have to belong to [DriverHistorySession.userId]; a foreign-owner row aborts the export
 *    instead of leaking another account's data.
 *  * Explicit page and row bounds fail loudly; rows are never silently dropped.
 *  * All pages are collected before anything is written, so an aborted export leaves [output]
 *    untouched. Every server value is mapped to the existing workbook column contract; missing
 *    optional columns stay blank and zero stays a real zero (nothing is computed or invented).
 */
object DriverHistoryExport {

    const val DEFAULT_PAGE_SIZE = DriverHistoryClient.DEFAULT_PAGE_SIZE

    /** Upper bound of exported rows per table; exceeding it fails the export. */
    const val MAX_ROWS_PER_TABLE = 50_000

    /** Upper bound of requested pages per table; exceeding it fails the export. */
    const val MAX_PAGES_PER_TABLE = 1_000

    /**
     * Reads both private tables as one bounded snapshot and writes a complete workbook to [output].
     *
     * [output] is only written once every page has been read and validated; the stream is flushed
     * but not closed. The caller keeps ownership of the stream (and of its dispatcher).
     */
    suspend fun export(
        client: DriverHistoryClient,
        session: DriverHistorySession,
        output: OutputStream,
        pageSize: Int = DEFAULT_PAGE_SIZE,
        maxRowsPerTable: Int = MAX_ROWS_PER_TABLE,
        maxPagesPerTable: Int = MAX_PAGES_PER_TABLE
    ): Result<DriverHistoryExportSummary> {
        require(pageSize in 1..DriverHistoryClient.MAX_PAGE_SIZE) {
            "pageSize must be between 1 and ${DriverHistoryClient.MAX_PAGE_SIZE}"
        }
        require(maxRowsPerTable >= 1) { "maxRowsPerTable must be positive" }
        require(maxPagesPerTable >= 1) { "maxPagesPerTable must be positive" }

        return try {
            val offers = collectTable(
                table = DriverHistoryTable.OFFERS,
                ownerId = session.userId,
                pageSize = pageSize,
                maxRows = maxRowsPerTable,
                maxPages = maxPagesPerTable,
                fetchHead = { client.fetchSnapshotHead(session, DriverHistoryTable.OFFERS) },
                fetchPage = { afterId, snapshotMaxId ->
                    client.fetchOffers(session, pageSize, afterId, snapshotMaxId)
                },
                idOf = DriverOfferRow::id,
                ownerOf = DriverOfferRow::ownerId
            )
            val completedTrips = collectTable(
                table = DriverHistoryTable.COMPLETED_TRIPS,
                ownerId = session.userId,
                pageSize = pageSize,
                maxRows = maxRowsPerTable,
                maxPages = maxPagesPerTable,
                fetchHead = { client.fetchSnapshotHead(session, DriverHistoryTable.COMPLETED_TRIPS) },
                fetchPage = { afterId, snapshotMaxId ->
                    client.fetchCompletedTrips(session, pageSize, afterId, snapshotMaxId)
                },
                idOf = DriverCompletedTripRow::id,
                ownerOf = DriverCompletedTripRow::ownerId
            )

            DriverHistoryXlsxWriter.write(
                output,
                DriverHistoryExportData(
                    offers = offers.map { it.toExportRow() },
                    completedTrips = completedTrips.map { it.toExportRow() }
                )
            )
            Result.success(
                DriverHistoryExportSummary(
                    offerCount = offers.size,
                    completedTripCount = completedTrips.size
                )
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(
                error as? DriverHistoryExportException
                    ?: DriverHistoryExportException(
                        error.message ?: "Driver history export failed",
                        error
                    )
            )
        }
    }

    /**
     * Reads one private table as a bounded, pinned snapshot.
     *
     * Fails, rather than returning fewer rows, whenever the result could be incomplete,
     * duplicated or owned by someone else.
     */
    private suspend fun <T> collectTable(
        table: DriverHistoryTable,
        ownerId: String,
        pageSize: Int,
        maxRows: Int,
        maxPages: Int,
        fetchHead: suspend () -> Result<String?>,
        fetchPage: suspend (afterId: String?, snapshotMaxId: String?) -> Result<DriverHistoryPage<T>>,
        idOf: (T) -> String,
        ownerOf: (T) -> String?
    ): List<T> {
        val name = table.restPath
        val snapshotMaxId = fetchHead().getOrElse { failure ->
            throw DriverHistoryExportException(
                "$name snapshot head could not be read: ${failure.message}",
                failure
            )
        }

        val rows = mutableListOf<T>()
        val seenRowIds = HashSet<String>()
        val seenCursors = HashSet<String>()
        var lastRowId: String? = null

        if (snapshotMaxId == null) {
            // A missing head means the private table is empty for this owner. Verify it instead of
            // exporting an empty workbook while history exists.
            val probe = fetchPageOf(name, fetchPage, afterId = null, snapshotMaxId = null)
            if (probe.rows.isNotEmpty()) {
                throw DriverHistoryExportException(
                    "$name snapshot head is empty although rows exist; refusing a partial export"
                )
            }
            return emptyList()
        }

        var afterId: String? = null
        var pages = 0
        while (true) {
            if (pages >= maxPages) {
                throw DriverHistoryExportException(
                    "$name export exceeded the $maxPages pages bound; refusing a partial export"
                )
            }
            pages += 1

            val page = fetchPageOf(name, fetchPage, afterId = afterId, snapshotMaxId = snapshotMaxId)
            if (page.rows.size > pageSize) {
                throw DriverHistoryExportException(
                    "$name returned ${page.rows.size} rows for a page size of $pageSize"
                )
            }
            page.rows.forEach { row ->
                val rowId = idOf(row)
                if (rowId.isBlank()) throw DriverHistoryExportException("$name row is missing its id")
                if (!seenRowIds.add(rowId)) {
                    throw DriverHistoryExportException("$name repeated row id $rowId across pages")
                }
                val previousRowId = lastRowId
                // Postgres orders `uuid` ids by their canonical lowercase hex text, so the
                // transport's `order=id.asc` keyset pages must also be text-ascending. A page that
                // goes backwards would silently skip rows, so fail instead.
                if (previousRowId != null && rowId <= previousRowId) {
                    throw DriverHistoryExportException(
                        "$name cursor did not advance beyond $previousRowId " +
                            "(received $rowId); refusing a truncated export"
                    )
                }
                if (ownerOf(row) != ownerId) {
                    throw DriverHistoryExportException(
                        "$name row $rowId is not owned by the signed-in driver"
                    )
                }
                lastRowId = rowId
                rows += row
                if (rows.size > maxRows) {
                    throw DriverHistoryExportException(
                        "$name export exceeded the $maxRows rows bound; refusing a partial export"
                    )
                }
            }

            val nextCursor = page.nextCursor
            if (nextCursor == null) break
            if (page.rows.isEmpty()) {
                throw DriverHistoryExportException("$name returned an empty page with a continuation cursor")
            }
            if (nextCursor == afterId || !seenCursors.add(nextCursor)) {
                throw DriverHistoryExportException(
                    "$name cursor did not advance beyond $nextCursor; refusing a duplicated export"
                )
            }
            afterId = nextCursor
        }
        return rows
    }

    private suspend fun <T> fetchPageOf(
        name: String,
        fetchPage: suspend (afterId: String?, snapshotMaxId: String?) -> Result<DriverHistoryPage<T>>,
        afterId: String?,
        snapshotMaxId: String?
    ): DriverHistoryPage<T> = fetchPage(afterId, snapshotMaxId).getOrElse { failure ->
        throw DriverHistoryExportException("$name page could not be read: ${failure.message}", failure)
    }

    /** Available server offer data mapped 1:1 onto the workbook column contract. */
    private fun DriverOfferRow.toExportRow(): OfferExportRow = OfferExportRow(
        id = id,
        ownerId = ownerId,
        clientEventId = clientEventId,
        localId = localId,
        timestamp = timestamp,
        createdAt = createdAt,
        rawText = rawText,
        fare = fare,
        pickupDistanceKm = pickupDistanceKm,
        pickupDurationMin = pickupDurationMin,
        tripDistanceKm = tripDistanceKm,
        tripDurationMin = tripDurationMin,
        totalDistanceKm = totalDistanceKm,
        totalDurationMin = totalDurationMin,
        operatingCost = operatingCost,
        netProfit = netProfit,
        marginPercentage = marginPercentage,
        netRatePerKm = netRatePerKm,
        hourlyRate = hourlyRate,
        category = category,
        isProfitable = isProfitable
    )

    /** Available server completed-trip data mapped 1:1 onto the workbook column contract. */
    private fun DriverCompletedTripRow.toExportRow(): CompletedTripExportRow = CompletedTripExportRow(
        id = id,
        ownerId = ownerId,
        clientEventId = clientEventId,
        createdAt = createdAt,
        startedAt = startedAt,
        completedAt = completedAt,
        estimatedPay = estimatedPay,
        actualPay = actualPay,
        estimatedDistanceKm = estimatedDistanceKm,
        estimatedDurationMin = estimatedDurationMin,
        actualDurationMin = actualDurationMin,
        profitCategory = profitCategory,
        driverVerdict = driverVerdict,
        driverNotes = driverNotes,
        offerRawText = offerRawText,
        appVersion = appVersion,
        deviceInfo = deviceInfo,
        driverRating = driverRating,
        ratingReason = ratingReason,
        ratingComment = ratingComment,
        paymentMatch = paymentMatch
    )
}
