package app.openbill.ui.notify

import app.openbill.ui.AppContainer
import app.openbill.ui.pdf.PdfAction
import kotlin.time.Instant

/** What failed, for the diagnostics export; [place] is the part of the app. */
enum class ErrorCode(val place: String) {
    BACKUP("Backup"),
    RESTORE("Restore"),
    SYNC_CONNECT("Sync"),
    SYNC_RUN("Sync"),
    SYNC_BACKUP("Sync"),
    IMPORT_CSV("Import"),
    PRINT_PDF("Printing"),
    PRINT_RECEIPT("Printing"),
    EXPORT_PDF("Export"),
    EXPORT_FILE("Export"),
    POST_DOCUMENT("Posting"),
}

/**
 * One failure for the diagnostics export. It has no field for the message on purpose: messages can
 * quote names, numbers, amounts and file paths. [reason] is the name of an enum constant of ours.
 */
data class ErrorEntry(val at: Instant, val code: ErrorCode, val reason: String?, val exception: String) {
    val text: String get() = "$at  ${code.place}  ${code.name}${reason?.let { "/$it" }.orEmpty()}  $exception"
}

/** Printing and exporting a PDF are one platform call; the diagnostics tell them apart. */
val PdfAction.errorCode: ErrorCode get() = if (this == PdfAction.PRINT) ErrorCode.PRINT_PDF else ErrorCode.EXPORT_PDF

/** Notes a failure for the diagnostics export and passes the result on unchanged. */
fun <T> Result<T>.recorded(container: AppContainer, code: ErrorCode): Result<T> =
    onFailure { container.inbox.recordError(container.now(), code, it) }
