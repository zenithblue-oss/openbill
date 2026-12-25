package app.openbill.ui.more

import app.openbill.core.model.OnProgress
import app.openbill.core.model.Progress
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.components.ProgressOverlay
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import app.openbill.ui.components.FormField
import app.openbill.ui.components.LocalAppLocked
import app.openbill.ui.format.Fmt
import app.openbill.ui.theme.Spacing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Create
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import app.openbill.ui.components.LocalAppMessages
import app.openbill.ui.components.SectionHeader
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import app.openbill.ui.res.Res
import app.openbill.ui.res.bak_something_went_wrong
import app.openbill.ui.res.bak_damaged_file
import app.openbill.ui.res.bak_backup_and_restore
import app.openbill.ui.res.bak_create_backup
import app.openbill.ui.res.bak_create_backup_supporting
import app.openbill.ui.res.bak_restore_from_backup
import app.openbill.ui.res.bak_restore_from_backup_supporting
import app.openbill.ui.res.bak_encrypt_backup_title
import app.openbill.ui.res.bak_backup_password_title
import app.openbill.ui.res.bak_encrypt_backup_description
import app.openbill.ui.res.bak_enter_password_description
import app.openbill.ui.res.bak_password
import app.openbill.ui.res.bak_open
import app.openbill.ui.res.bak_save_without_password
import app.openbill.ui.res.bak_save_encrypted
import app.openbill.ui.res.bak_cancel
import app.openbill.ui.res.bak_restore_confirm_title
import app.openbill.ui.res.bak_none
import app.openbill.ui.res.bak_summary_business
import app.openbill.ui.res.bak_summary_created
import app.openbill.ui.res.bak_summary_counts
import app.openbill.ui.res.bak_summary_warning
import app.openbill.ui.res.bak_summary_synced_warning
import app.openbill.ui.res.bak_disconnect_and_replace_data
import app.openbill.ui.res.bak_replace_data
import app.openbill.ui.res.bak_delete_this_business
import app.openbill.ui.res.bak_delete_firm_supporting
import app.openbill.ui.res.bak_delete_firm_title
import app.openbill.ui.res.bak_delete_firm_confirm_instructions
import app.openbill.ui.res.bak_delete_firm_synced_warning
import app.openbill.ui.res.bak_business_name
import app.openbill.ui.res.bak_backup_cancelled_nothing_deleted
import app.openbill.ui.res.bak_nothing_deleted_error
import app.openbill.ui.res.bak_back_up_and_delete
import app.openbill.ui.res.bak_recovery_failed_message
import app.openbill.ui.res.bak_recovery_failed_title
import app.openbill.ui.res.bak_restore_failed_message
import app.openbill.ui.res.bak_restore_failed_title
import app.openbill.ui.res.sheet_ok

/** What a verified backup contains, shown before restoring. [handle] is platform-private. */
class BackupSummary(
    val handle: Any,
    val firms: List<String>,
    val createdAt: String,
    val appVersion: String,
    val counts: Map<String, Long>,
    /** Password of an encrypted archive, kept for the restore step. */
    val password: String? = null,
)

/** The chosen file is damaged or no OpenBill backup. The message is technical and is not shown. */
class DamagedBackupException(cause: Throwable) : Exception(cause.message, cause)

/** [createdAt] (an ISO instant from the backup) as local date and time; as it is when unreadable. */
internal fun backupCreatedText(createdAt: String, zone: TimeZone): String =
    runCatching { kotlin.time.Instant.parse(createdAt).toLocalDateTime(zone) }
        .fold({ "${Fmt.date(it.date)} ${it.time.toString().take(5)}" }, { createdAt })

/** Backup and restore through the platform's file dialogs (SAF on Android, AWT on desktop). */
interface BackupService {
    /** Asks where to save, then writes a verified archive. A message for the user; null if cancelled. */
    suspend fun createBackup(password: String? = null, onProgress: OnProgress = {}): String?

    /**
     * Asks for an archive and verifies it, calling [askPassword] when it is encrypted; null if
     * cancelled. Throws [DamagedBackupException] if invalid, or with a user-facing message (e.g. the password is wrong).
     */
    suspend fun pickBackup(askPassword: suspend () -> String?, onProgress: OnProgress = {}): BackupSummary?

    /** Replaces all local data with the archive (keeping a safety copy), then restarts or closes the app. */
    suspend fun restore(summary: BackupSummary, onProgress: OnProgress = {})

    /**
     * Asks where to save [bytes] as [fileName] (a backup file downloaded from the sync server); a message for the user,
     * or null if cancelled. Where this is not offered the call fails with an explanation.
     */
    suspend fun saveFile(fileName: String, bytes: ByteArray): String? = throw UnsupportedOperationException("Saving files is not available here")
}

/** Setting in which a shell that restarts after a restore leaves the [restoreFailedText], for [RestoreFailedNotice]. */
const val KEY_RESTORE_ERROR = "backup.restoreError"

/** What the user reads after a failed restore: [userReason], or no reason. [e] goes to the diagnostics, with [kind] saying which failure it was. */
suspend fun restoreFailedText(store: app.openbill.ui.settings.SettingsStore, userReason: String?, e: Throwable, kind: Enum<*>? = null): String {
    app.openbill.ui.notify.InboxController(store).recordError(kotlin.time.Clock.System.now(), app.openbill.ui.notify.ErrorCode.RESTORE, e, kind)
    return getString(Res.string.bak_restore_failed_message, userReason ?: getString(Res.string.bak_something_went_wrong))
}

/** After the restart that follows a failed restore: says that it failed and why, until dismissed. */
@Composable
fun RestoreFailedNotice(container: app.openbill.ui.AppContainer) {
    val store = container.platform.settingsStore
    var error by remember { mutableStateOf(store.getString(KEY_RESTORE_ERROR)?.ifEmpty { null }) }
    fun close() {
        store.putString(KEY_RESTORE_ERROR, "")
        error = null
    }
    error?.let { text ->
        AlertDialog(
            onDismissRequest = { close() },
            title = { Text(stringResource(Res.string.bak_restore_failed_title)) },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { close() }) { Text(stringResource(Res.string.sheet_ok)) } },
        )
    }
}

/**
 * Shown instead of the app when the data set aside by an interrupted restore could not be put back from [folder].
 * The shell must not open the database then: that would create an empty one in place of the user's data.
 */
@Composable
fun RecoveryFailedScreen(folder: String, reason: String) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.CenterVertically),
        ) {
            Text(stringResource(Res.string.bak_recovery_failed_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(Res.string.bak_recovery_failed_message, folder, reason))
        }
    }
}

/** Provided by each app shell; null hides the section (e.g. in previews). */
val LocalBackupService = staticCompositionLocalOf<BackupService?> { null }

@Composable
fun BackupSection(listColors: ListItemColors, container: app.openbill.ui.AppContainer? = null) {
    val service = LocalBackupService.current ?: return
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Progress?>(null) }
    var pending by remember { mutableStateOf<BackupSummary?>(null) }
    // Open password prompt: (creating?, answer); the answer is null when cancelled.
    var prompt by remember { mutableStateOf<Pair<Boolean, CompletableDeferred<String?>>?>(null) }
    suspend fun askPassword(creating: Boolean): String? = CompletableDeferred<String?>().also { prompt = creating to it }.await()

    fun run(creating: Boolean = false, block: suspend () -> String?) {
        busy = true
        scope.launch {
            // Owner only: a backup holds every staff PIN hash, and a restore replaces the users table.
            val msg = runCatching {
                app.openbill.core.domain.model.Access.require(app.openbill.core.domain.model.Permission.BACKUP_RESTORE)
                block().also { done -> if (creating && done != null) container?.inbox?.lastBackup = container?.now() }
            }.getOrElse { e ->
                val text = if (e is DamagedBackupException) getString(Res.string.bak_damaged_file) else e.message ?: getString(Res.string.bak_something_went_wrong)
                container?.let { c ->
                    c.inbox.recordError(c.now(), if (creating) app.openbill.ui.notify.ErrorCode.BACKUP else app.openbill.ui.notify.ErrorCode.RESTORE, e)
                    if (creating) c.inbox.addEvent(null, app.openbill.ui.notify.InboxCategory.BACKUP, c.now(), "Backup failed", text)
                }
                text
            }
            busy = false
            progress = null
            msg?.let { messages?.show(it) }
        }
    }
    val onProgress: OnProgress = { progress = it }

    SectionHeader(stringResource(Res.string.bak_backup_and_restore))
    ListItem(
        headlineContent = { Text(stringResource(Res.string.bak_create_backup)) },
        supportingContent = { Text(stringResource(Res.string.bak_create_backup_supporting)) },
        leadingContent = { Icon(Icons.Outlined.Create, contentDescription = null) },
        colors = listColors,
        modifier = Modifier.clickable(enabled = !busy, role = Role.Button) {
            run(creating = true) { askPassword(creating = true)?.let { service.createBackup(it.ifEmpty { null }, onProgress) } }
        },
    )
    ListItem(
        headlineContent = { Text(stringResource(Res.string.bak_restore_from_backup)) },
        supportingContent = { Text(stringResource(Res.string.bak_restore_from_backup_supporting)) },
        leadingContent = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
        colors = listColors,
        modifier = Modifier.clickable(enabled = !busy, role = Role.Button) {
            run { service.pickBackup({ askPassword(creating = false) }, onProgress)?.let { pending = it }; null }
        },
    )

    prompt?.let { (creating, answer) ->
        var text by remember { mutableStateOf("") }
        fun close(value: String?) {
            prompt = null
            answer.complete(value)
        }
        AlertDialog(
            onDismissRequest = { close(null) },
            title = { Text(if (creating) stringResource(Res.string.bak_encrypt_backup_title) else stringResource(Res.string.bak_backup_password_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text(
                        if (creating) stringResource(Res.string.bak_encrypt_backup_description)
                        else stringResource(Res.string.bak_enter_password_description),
                    )
                    FormField(stringResource(Res.string.bak_password), text, { text = it }, keyboardType = androidx.compose.ui.text.input.KeyboardType.Password, capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.None, visualTransformation = PasswordVisualTransformation())
                }
            },
            confirmButton = {
                TextButton(enabled = creating || text.isNotEmpty(), onClick = { close(text) }) {
                    Text(if (!creating) stringResource(Res.string.bak_open) else if (text.isEmpty()) stringResource(Res.string.bak_save_without_password) else stringResource(Res.string.bak_save_encrypted))
                }
            },
            dismissButton = { TextButton(onClick = { close(null) }) { Text(stringResource(Res.string.bak_cancel)) } },
        )
    }

    pending?.let { summary ->
        // A restore replaces the data under this device's sync identity: it cannot stay connected (docs/10-server.md 6.6).
        var synced by remember(summary) { mutableStateOf(false) }
        LaunchedEffect(summary) { synced = runCatching { container?.sync?.isLinked() }.getOrNull() == true }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(Res.string.bak_restore_confirm_title)) },
            text = {
                val noneText = stringResource(Res.string.bak_none)
                Text(
                    stringResource(Res.string.bak_summary_business, summary.firms.joinToString().ifBlank { noneText }) + "\n" +
                        stringResource(Res.string.bak_summary_created, backupCreatedText(summary.createdAt, container?.timeZone ?: TimeZone.currentSystemDefault()), summary.appVersion) + "\n" +
                        stringResource(Res.string.bak_summary_counts, summary.counts["vouchers"] ?: 0, summary.counts["parties"] ?: 0, summary.counts["items"] ?: 0) + "\n\n" +
                        stringResource(Res.string.bak_summary_warning) +
                        if (synced) {
                            "\n\n" + stringResource(Res.string.bak_summary_synced_warning)
                        } else {
                            ""
                        },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    run {
                        if (synced) container?.sync?.leave()
                        service.restore(summary, onProgress)
                        null
                    }
                }) { Text(if (synced) stringResource(Res.string.bak_disconnect_and_replace_data) else stringResource(Res.string.bak_replace_data)) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(Res.string.bak_cancel)) } },
        )
    }
    // Shown once the service starts working (after its file dialog); backup and restore are not cancellable.
    progress?.takeUnless { LocalAppLocked.current }?.let { p ->
        Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
            ProgressOverlay(p, stringResource(Res.string.bak_backup_and_restore))
        }
    }
}

/**
 * Deletes the active business: the user types its name, a backup is saved first (cancelling the
 * save dialog cancels the deletion), then the business is removed from the app.
 */
@Composable
fun DeleteFirmItem(firmName: String, listColors: ListItemColors, sync: app.openbill.core.sync.SyncManager? = null, delete: suspend () -> Unit) {
    val service = LocalBackupService.current ?: return
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    var open by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    // Erasing a business here would leave it standing on the server and the other devices: the device leaves sync first.
    var synced by remember { mutableStateOf(false) }
    LaunchedEffect(open) { if (open) synced = runCatching { sync?.isLinked() }.getOrNull() == true }
    ListItem(
        headlineContent = { Text(stringResource(Res.string.bak_delete_this_business)) },
        supportingContent = { Text(stringResource(Res.string.bak_delete_firm_supporting, firmName)) },
        leadingContent = { Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        colors = listColors,
        modifier = Modifier.clickable(role = Role.Button) { typed = ""; open = true },
    )
    if (!open) return
    AlertDialog(
        onDismissRequest = { if (!busy) open = false },
        title = { Text(stringResource(Res.string.bak_delete_firm_title, firmName)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(stringResource(Res.string.bak_delete_firm_confirm_instructions))
                if (synced) {
                    Text(
                        stringResource(Res.string.bak_delete_firm_synced_warning),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                FormField(stringResource(Res.string.bak_business_name), typed, { typed = it })
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && typed.trim() == firmName.trim(), onClick = {
                busy = true
                scope.launch {
                    val msg = runCatching {
                        if (service.createBackup() == null) getString(Res.string.bak_backup_cancelled_nothing_deleted) else { if (synced) sync?.leave(); delete(); null }
                    }.getOrElse { getString(Res.string.bak_nothing_deleted_error, it.message.orEmpty()) }
                    busy = false
                    open = false
                    msg?.let { messages?.show(it) }
                }
            }) { Text(stringResource(Res.string.bak_back_up_and_delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = { open = false }) { Text(stringResource(Res.string.bak_cancel)) } },
    )
}
