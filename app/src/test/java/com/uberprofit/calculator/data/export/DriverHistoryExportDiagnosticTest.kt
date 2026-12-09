package com.uberprofit.calculator.data.export

import com.uberprofit.calculator.data.remote.DriverHistoryFailureClass
import com.uberprofit.calculator.data.remote.DriverHistoryOperation
import com.uberprofit.calculator.data.remote.DriverHistoryPostgrestCode
import com.uberprofit.calculator.data.remote.DriverHistoryTransportException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

/**
 * Deterministic tests for the copyable Excel diagnostic record (spec S7, task T5).
 *
 * The record only ever holds allowlisted structured facts: app version/build, the operation stage,
 * an allowlisted failure class, a safe HTTP status and an allowlisted PostgREST semantic. Raw
 * throwable messages, response bodies, URLs, ids, e-mails, tokens and file paths never reach it.
 */
class DriverHistoryExportDiagnosticTest {

    @Test
    fun `render reports version stage class status and allowlisted postgrest code`() {
        val diagnostic = DriverHistoryExportDiagnostic(
            stage = DriverHistoryExportDiagnostic.Stage.EXPORT,
            operation = DriverHistoryOperation.OFFERS_HEAD,
            failureClass = DriverHistoryFailureClass.SERVER,
            httpStatus = 404,
            postgrestCode = DriverHistoryPostgrestCode.MISSING_TABLE_OR_SCHEMA_CACHE,
            postgrestWireCode = "PGRST205"
        )

        val text = diagnostic.render(appVersion = "1.0.199", appBuild = "199")

        assertTrue(text, text.contains("1.0.199"))
        assertTrue(text, text.contains("199"))
        assertTrue(text, text.contains("lectura del historial"))
        assertTrue(text, text.contains("driver_offers"))
        assertTrue(text, text.contains("servidor"))
        assertTrue(text, text.contains("404"))
        assertTrue(text, text.contains("PGRST205"))
        assertTrue(text, text.contains("tabla o caché de esquema"))
    }

    @Test
    fun `an unknown failure renders a generic classification and nothing else`() {
        val hostile = IOException(
            "HTTP 500 body={\"message\":\"driver@example.com token=secret-access-token " +
                "/sdcard/Download/Danub-Historial.xlsx\"}"
        )

        val diagnostic = DriverHistoryExportDiagnostic.fromFailure(
            stage = DriverHistoryExportDiagnostic.Stage.EXPORT,
            error = hostile
        )

        assertEquals(DriverHistoryFailureClass.UNKNOWN, diagnostic.failureClass)
        assertNull(diagnostic.operation)
        assertNull(diagnostic.httpStatus)
        assertNull(diagnostic.postgrestCode)

        val text = diagnostic.render(appVersion = "1.0.199", appBuild = "199")
        assertTrue(text, text.contains("desconocida"))
        assertFalse(text, text.contains("driver@example.com"))
        assertFalse(text, text.contains("secret-access-token"))
        assertFalse(text, text.contains("/sdcard/Download"))
        assertFalse(text, text.contains("HTTP 500"))
    }

    @Test
    fun `the nearest transport classification is carried through outer wrappers`() {
        val transport = DriverHistoryTransportException(
            operation = DriverHistoryOperation.OFFERS_READ,
            failureClass = DriverHistoryFailureClass.SERVER,
            httpStatus = 403,
            postgrestCode = DriverHistoryPostgrestCode.PERMISSION_DENIED,
            message = "driver_offers read failed: HTTP 403 (PGRST42501)"
        )
        val wrapped = DriverHistoryExportException(
            "driver_offers page could not be read: ${transport.message}",
            transport
        )
        val outer = DriverHistoryDownloadException(
            DriverHistoryDownloadException.Reason.EXPORT_FAILED,
            "wrapped",
            IOException("export layer", wrapped)
        )

        val diagnostic = DriverHistoryExportDiagnostic.fromFailure(
            stage = DriverHistoryExportDiagnostic.Stage.EXPORT,
            error = outer
        )

        assertEquals(DriverHistoryExportDiagnostic.Stage.EXPORT, diagnostic.stage)
        assertEquals(DriverHistoryOperation.OFFERS_READ, diagnostic.operation)
        assertEquals(DriverHistoryFailureClass.SERVER, diagnostic.failureClass)
        assertEquals(403, diagnostic.httpStatus)
        assertEquals(DriverHistoryPostgrestCode.PERMISSION_DENIED, diagnostic.postgrestCode)
        assertTrue(diagnostic.render("1.0.199", "199").contains("permiso denegado"))
    }

    @Test
    fun `a transport failure keeps its class without copying its message`() {
        val transport = DriverHistoryTransportException(
            operation = DriverHistoryOperation.OFFERS_HEAD,
            failureClass = DriverHistoryFailureClass.OFFLINE,
            message = "offline host=demo-project.supabase.co bearer=secret-access-token"
        )

        val text = DriverHistoryExportDiagnostic.fromFailure(
            stage = DriverHistoryExportDiagnostic.Stage.EXPORT,
            error = transport
        ).render(appVersion = "1.0.199", appBuild = "199")

        assertTrue(text, text.contains("sin conexión"))
        assertFalse(text, text.contains("demo-project.supabase.co"))
        assertFalse(text, text.contains("secret-access-token"))
        assertFalse(text, text.contains("bearer"))
    }

    @Test
    fun `a non transport network error stays a local unknown and never leaks`() {
        val diagnostic = DriverHistoryExportDiagnostic.fromFailure(
            stage = DriverHistoryExportDiagnostic.Stage.DESTINATION,
            error = SocketTimeoutException("content://com.android.providers/downloads/document/42")
        )

        assertEquals(DriverHistoryExportDiagnostic.Stage.DESTINATION, diagnostic.stage)
        assertEquals(DriverHistoryFailureClass.UNKNOWN, diagnostic.failureClass)
        val text = diagnostic.render("1.0.199", "199")
        assertFalse(text, text.contains("content://"))
        assertFalse(text, text.contains("document/42"))
    }

    @Test
    fun `render sanitizes the version strings and stays bounded`() {
        val diagnostic = DriverHistoryExportDiagnostic(
            stage = DriverHistoryExportDiagnostic.Stage.CACHE_FILE,
            failureClass = DriverHistoryFailureClass.LOCAL
        )

        val text = diagnostic.render(
            appVersion = "1.0.199\ndriver@example.com",
            appBuild = "199 /sdcard/Download/Danub-Historial.xlsx"
        )

        assertFalse(text, text.contains("driver@example.com"))
        assertFalse(text, text.contains("/sdcard/Download"))
        assertTrue(text, text.contains("desconocida"))
        assertTrue("diagnostic must stay narrow: $text", text.length <= 400)
        assertTrue("diagnostic must stay short: $text", text.lines().size <= 8)
    }
}
