package app.openbill.ui.more

import app.openbill.core.model.OnProgress
import app.openbill.core.model.Progress
import app.openbill.ui.components.ProgressOverlay
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.MaterialTheme
import app.openbill.ui.components.FormField
import app.openbill.ui.theme.Spacing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Create
import androidx.compose.material3.AlertDialog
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

/** Backup and restore through the platform's file dialogs (SAF on Android, AWT on desktop). */
interface BackupService {
    /** Asks where to save, then writes a verified archive. A message for the user; null if cancelled. */
    suspend fun createBackup(password: String? = null, onProgress: OnProgress = {}): String?

    /**
     * Asks for an archive and verifies it, calling [askPassword] when it is encrypted; null if
     * cancelled. Throws with a user-facing message if invalid or the password is wrong.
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
                val text = e.message ?: "Something went wrong"
                container?.let { c ->
                    c.inbox.recordError(c.now(), "${if (creating) "Backup" else "Restore"} failed: $text")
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

    SectionHeader("Backup and restore")
    ListItem(
        headlineContent = { Text("Create backup") },
        supportingContent = { Text("Save all businesses, invoices and logos to a single file") },
        leadingContent = { Icon(Icons.Outlined.Create, contentDescription = null) },
        colors = listColors,
        modifier = Modifier.clickable(enabled = !busy, role = Role.Button) {
            run(creating = true) { askPassword(creating = true)?.let { service.createBackup(it.ifEmpty { null }, onProgress) } }
        },
    )
    ListItem(
        headlineContent = { Text("Restore from backup") },
        supportingContent = { Text("Replace the data on this device with a backup file") },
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
            title = { Text(if (creating) "Encrypt the backup?" else "Backup password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text(
                        if (creating) "Optional. With a password the file is encrypted (AES-256); it cannot be restored without it."
                        else "This backup is encrypted. Enter the password it was created with.",
                    )
                    FormField("Password", text, { text = it }, keyboardType = androidx.compose.ui.text.input.KeyboardType.Password, capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.None, visualTransformation = PasswordVisualTransformation())
                }
            },
            confirmButton = {
                TextButton(enabled = creating || text.isNotEmpty(), onClick = { close(text) }) {
                    Text(if (!creating) "Open" else if (text.isEmpty()) "Save without password" else "Save encrypted")
                }
            },
            dismissButton = { TextButton(onClick = { close(null) }) { Text("Cancel") } },
        )
    }

    pending?.let { summary ->
        // A restore replaces the data under this device's sync identity: it cannot stay connected (docs/10-server.md 6.6).
        var synced by remember(summary) { mutableStateOf(false) }
        LaunchedEffect(summary) { synced = runCatching { container?.sync?.isLinked() }.getOrNull() == true }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Restore this backup?") },
            text = {
                Text(
                    "Business: ${summary.firms.joinToString().ifBlank { "none" }}\n" +
                        "Created: ${summary.createdAt.take(19).replace('T', ' ')} UTC (OpenBill ${summary.appVersion})\n" +
                        "Invoices and vouchers: ${summary.counts["vouchers"] ?: 0}, parties: ${summary.counts["parties"] ?: 0}, items: ${summary.counts["items"] ?: 0}\n\n" +
                        "All data on this device will be replaced. A safety copy of the current data is kept. OpenBill restarts afterwards." +
                        if (synced) {
                            "\n\nThis device is synced with a server. A backup cannot be merged with the server's copy, so this device is disconnected from the server first " +
                                "and changes it has not sent yet are not sent. Afterwards it works on its own; connecting again later replaces the restored data with the server's (a safety copy is kept)."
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
                }) { Text(if (synced) "Disconnect and replace data" else "Replace data") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
        )
    }
    // Shown once the service starts working (after its file dialog); backup and restore are not cancellable.
    progress?.let { p ->
        Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
            ProgressOverlay(p, "Backup and restore")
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
        headlineContent = { Text("Delete this business") },
        supportingContent = { Text("Backs up all data first, then permanently erases $firmName from this device") },
        leadingContent = { Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        colors = listColors,
        modifier = Modifier.clickable(role = Role.Button) { typed = ""; open = true },
    )
    if (!open) return
    AlertDialog(
        onDismissRequest = { if (!busy) open = false },
        title = { Text("Delete $firmName?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text("You will be asked where to save a backup first. Type the business name to confirm.")
                if (synced) {
                    Text(
                        "This device is synced with a server. The deletion would stay on this device only, so the device is disconnected from the server first " +
                            "(changes it has not sent yet are not sent). The business stays on the server and on the other devices; this device can join again later.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                FormField("Business name", typed, { typed = it })
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && typed.trim() == firmName.trim(), onClick = {
                busy = true
                scope.launch {
                    val msg = runCatching {
                        if (service.createBackup() == null) "Backup cancelled; nothing was deleted" else { if (synced) sync?.leave(); delete(); null }
                    }.getOrElse { "Nothing was deleted: ${it.message}" }
                    busy = false
                    open = false
                    msg?.let { messages?.show(it) }
                }
            }) { Text("Back up and delete", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = { open = false }) { Text("Cancel") } },
    )
}
