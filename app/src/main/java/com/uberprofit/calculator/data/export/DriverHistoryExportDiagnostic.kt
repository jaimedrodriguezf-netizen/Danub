package com.uberprofit.calculator.data.export

import com.uberprofit.calculator.data.remote.DriverHistoryFailureClass
import com.uberprofit.calculator.data.remote.DriverHistoryOperation
import com.uberprofit.calculator.data.remote.DriverHistoryPostgrestCode
import com.uberprofit.calculator.data.remote.DriverHistoryTransportException

/**
 * Bounded, copyable diagnostic of the latest failed Excel export (spec S7, task T5).
 *
 * The driver cannot attach a USB cable, so the only way to report a failure is to copy a short
 * text out of Ajustes. That text therefore has to be useful for diagnosis and harmless to paste
 * anywhere:
 *
 *  * It only holds allowlisted structured facts: the app version/build, the operation stage, the
 *    [DriverHistoryFailureClass], a safe HTTP status and — when the server exposed one — an
 *    allowlisted PostgREST semantic code.
 *  * It never holds a raw throwable message, a response body, a URL, an id, an e-mail, a
 *    password, a token, OCR/workbook content, a destination URI or a file path. Nothing here
 *    derives from free text; [fromFailure] walks the cause chain looking for the nearest
 *    [DriverHistoryTransportException] and copies only its structured fields.
 *  * The rendered text is bounded by construction (at most eight short lines).
 *  * It lives in memory only, for the latest attempt, and is dropped on the next attempt and on
 *    sign-out by [DriverHistoryDownload].
 */
data class DriverHistoryExportDiagnostic(
    /** Step of the export the failure belongs to. */
    val stage: Stage,
    /** Nearest transport call that failed, when the failure came from the network. */
    val operation: DriverHistoryOperation? = null,
    /** Allowlisted failure class; [DriverHistoryFailureClass.UNKNOWN] when it cannot be told. */
    val failureClass: DriverHistoryFailureClass = DriverHistoryFailureClass.UNKNOWN,
    /** HTTP status of the failed call, when the server answered with an error status. */
    val httpStatus: Int? = null,
    /** Allowlisted PostgREST semantic, e.g. a missing table or a denied permission. */
    val postgrestCode: DriverHistoryPostgrestCode? = null,
    /** The allowlisted wire code that matched [postgrestCode]; never an arbitrary server code. */
    val postgrestWireCode: String? = null
) {

    /** Export steps, in the order the download seam walks them. */
    enum class Stage(val label: String) {
        SESSION("sesión"),
        EXPORT("lectura del historial"),
        CACHE_FILE("archivo temporal"),
        DESTINATION("guardado en el destino")
    }

    /**
     * The copyable text shown in Ajustes.
     *
     * [appVersion] and [appBuild] come from the Android build config; both are re-validated here so
     * even a tampered build string cannot inject anything into the clipboard.
     */
    fun render(appVersion: String?, appBuild: String?): String = buildString {
        appendLine("Diagnóstico de descarga")
        appendLine("App: v${safeToken(appVersion)} (build ${safeToken(appBuild)})")
        appendLine("Etapa: ${stage.label}")
        operation?.let { appendLine("Operación: ${it.label}") }
        appendLine("Falla: ${failureClass.label()}")
        safeStatus()?.let { appendLine("HTTP: $it") }
        postgrestCode?.let { code ->
            val wireCode = code.wireCodeOf(postgrestWireCode)
            appendLine("PostgREST: ${code.label}" + (wireCode?.let { " ($it)" }.orEmpty()))
        }
        append("Sin datos personales ni credenciales.")
    }

    private fun safeStatus(): Int? = httpStatus?.takeIf { it in 100..599 }

    private fun safeToken(raw: String?): String =
        raw?.trim()?.takeIf { it.matches(SAFE_TOKEN) } ?: UNKNOWN_TOKEN

    private fun DriverHistoryFailureClass.label(): String = when (this) {
        DriverHistoryFailureClass.OFFLINE -> "sin conexión"
        DriverHistoryFailureClass.NETWORK -> "red"
        DriverHistoryFailureClass.AUTH -> "sesión rechazada"
        DriverHistoryFailureClass.SERVER -> "servidor"
        DriverHistoryFailureClass.LOCAL -> "local"
        DriverHistoryFailureClass.UNKNOWN -> "desconocida"
    }

    companion object {
        /** Placeholder shown when a value is missing or cannot be safely printed. */
        const val UNKNOWN_TOKEN = "desconocida"

        /** Nothing beyond this pattern is printed for the version/build tokens. */
        private val SAFE_TOKEN = Regex("[0-9A-Za-z][0-9A-Za-z._-]{0,23}")

        /** Bound of the cause walk, so a hostile exception chain cannot stall the diagnostic. */
        private const val MAX_CAUSE_DEPTH = 8

        /**
         * Classifies [error] for the given [stage], keeping only the nearest transport facts.
         *
         * Any failure that is not a [DriverHistoryTransportException] becomes [fallbackClass]
         * without [failureClass] guessing, so a driver sees the generic copy instead of a
         * plausible-looking but invented cause.
         */
        fun fromFailure(
            stage: Stage,
            error: Throwable?,
            fallbackClass: DriverHistoryFailureClass = DriverHistoryFailureClass.UNKNOWN
        ): DriverHistoryExportDiagnostic {
            var cause: Throwable? = error
            var depth = 0
            while (cause != null && depth < MAX_CAUSE_DEPTH) {
                if (cause is DriverHistoryTransportException) {
                    return DriverHistoryExportDiagnostic(
                        stage = stage,
                        operation = cause.operation,
                        failureClass = cause.failureClass,
                        httpStatus = cause.httpStatus?.takeIf { it in 100..599 },
                        postgrestCode = cause.postgrestCode,
                        postgrestWireCode = cause.postgrestCode?.wireCodeOf(cause.postgrestWireCode)
                    )
                }
                cause = cause.cause
                depth += 1
            }
            return DriverHistoryExportDiagnostic(stage = stage, failureClass = fallbackClass)
        }
    }
}
