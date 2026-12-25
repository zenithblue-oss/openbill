package app.openbill.android

import app.openbill.core.model.OnProgress
import app.openbill.core.model.Progress

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.openbill.core.backup.BackupCrypto
import app.openbill.core.backup.BackupException
import app.openbill.core.backup.DataLocation
import app.openbill.core.backup.OpenBillBackup
import app.openbill.core.backup.isDamagedBackup
import app.openbill.core.database.OPENBILL_DATABASE_VERSION
import app.openbill.ui.more.BackupService
import app.openbill.ui.more.BackupSummary
import app.openbill.ui.more.DamagedBackupException
import app.openbill.ui.more.KEY_RESTORE_ERROR
import app.openbill.ui.more.restoreFailedText
import app.openbill.ui.notify.ExportNotice
import java.io.File
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun androidDataLocation(context: Context, databaseName: String) =
    DataLocation(
        context.getDatabasePath(databaseName),
        mapOf("logos" to File(context.filesDir, "logos"), "attachments" to File(context.filesDir, "attachments")),
    )

/**
 * Backup to a user-chosen document (SAF CreateDocument) and restore from one (OpenDocument).
 * Archives are staged in the cache directory because the core works on files.
 */
class AndroidBackupService(
    private val context: Context,
    private val databaseName: String,
    private val appVersion: String,
    private val closeDatabase: () -> Unit,
    private val createDocument: suspend (suggestedName: String) -> Uri?,
    private val openDocument: suspend () -> Uri?,
) : BackupService {
    private val stage get() = File(context.cacheDir, "backup").apply { mkdirs() }

    override suspend fun createBackup(password: String?, onProgress: OnProgress): String? {
        val name = OpenBillBackup.defaultFileName("openbill", Instant.now())
        val uri = createDocument(name) ?: return null
        withContext(Dispatchers.IO) {
            val tmp = File(stage, name)
            try {
                OpenBillBackup.create(androidDataLocation(context, databaseName), tmp, appVersion, password = password?.toCharArray(), onProgress = { stage, done, total -> onProgress(Progress(stage, done, total)) })
                context.contentResolver.openOutputStream(uri, "wt")?.use { out -> tmp.inputStream().use { it.copyTo(out) } }
                    ?: error("Could not open the chosen location")
            } finally {
                tmp.delete()
            }
        }
        notifyBackup("Backup saved: $name", uri)
        return "Backup saved"
    }

    override suspend fun saveFile(fileName: String, bytes: ByteArray): String? {
        val uri = createDocument(fileName) ?: return null
        withContext(Dispatchers.IO) {
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: error("Could not open the chosen location")
        }
        notifyBackup("Saved $fileName", uri)
        return "Saved $fileName"
    }

    private suspend fun notifyBackup(text: String, file: Uri) {
        val store = (context.applicationContext as OpenBillApplication).platformServices.settingsStore
        if (ExportNotice.backupsOn(store)) notifyExport(context, text, file)
    }

    private fun verify(file: File, password: String?, onProgress: OnProgress) = try {
        OpenBillBackup.verify(file, OPENBILL_DATABASE_VERSION, password?.toCharArray(), { stage, done, total -> onProgress(Progress(stage, done, total)) })
    } catch (e: Exception) {
        throw if (isDamagedBackup(e)) DamagedBackupException(e) else e
    }

    override suspend fun pickBackup(askPassword: suspend () -> String?, onProgress: OnProgress): BackupSummary? {
        val uri = openDocument() ?: return null
        val file = withContext(Dispatchers.IO) {
            stage.listFiles()?.forEach { it.delete() }
            val file = File(stage, "restore.openbill.zip")
            context.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } }
                ?: error("Could not read the chosen file")
            file
        }
        val password = if (BackupCrypto.isEncrypted(file)) askPassword() ?: run { file.delete(); return null } else null
        return withContext(Dispatchers.IO) {
            val m = runCatching { verify(file, password, onProgress) }
                .getOrElse { file.delete(); throw it }
            BackupSummary(file, m.firms.map { it.name }, m.createdAt, m.appVersion, m.recordCounts, password)
        }
    }

    override suspend fun restore(summary: BackupSummary, onProgress: OnProgress) {
        val file = summary.handle as File
        withContext(Dispatchers.IO) { verify(file, summary.password, onProgress) }
        closeDatabase()
        withContext(Dispatchers.IO) {
            // On failure the swap is rolled back; either way the process restarts on a fresh database handle.
            runCatching { OpenBillBackup.restore(file, androidDataLocation(context, databaseName), OPENBILL_DATABASE_VERSION, password = summary.password?.toCharArray(), onProgress = { stage, done, total -> onProgress(Progress(stage, done, total)) }) }
                .onFailure { e ->
                    val store = (context.applicationContext as OpenBillApplication).platformServices.settingsStore
                    val text = restoreFailedText(store, (e as? BackupException)?.userMessage, e, (e as? BackupException)?.kind)
                    // The settings store's file; commit, not apply, because the process ends below (it also writes out the diagnostics entry).
                    context.getSharedPreferences("openbill_ui", Context.MODE_PRIVATE).edit().putString(KEY_RESTORE_ERROR, text).commit()
                }
            file.delete()
        }
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
        if (launch != null) context.startActivity(Intent.makeRestartActivityTask(launch.component))
        Runtime.getRuntime().exit(0)
    }
}
