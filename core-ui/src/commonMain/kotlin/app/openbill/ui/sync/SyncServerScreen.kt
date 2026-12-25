package app.openbill.ui.sync

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.openbill.core.sync.ConnectResult
import app.openbill.core.sync.LeftWorkspace
import app.openbill.core.sync.PairingLink
import app.openbill.core.sync.RejectedOp
import app.openbill.core.sync.ReplaceNeededException
import app.openbill.core.sync.ServerDevice
import app.openbill.core.sync.SyncManager
import app.openbill.core.sync.SyncStatus
import app.openbill.ui.AppContainer
import app.openbill.ui.notify.ErrorCode
import app.openbill.ui.notify.recorded
import app.openbill.ui.barcode.BarcodeScanButton
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.components.AppSnackbarHost
import app.openbill.ui.components.AppTopBar
import app.openbill.ui.components.CenteredContent
import app.openbill.ui.components.FormField
import app.openbill.ui.components.LocalAppMessages
import app.openbill.ui.components.PrimaryButton
import app.openbill.ui.components.SectionHeader
import app.openbill.ui.components.pageGutter
import app.openbill.ui.more.LocalBackupService
import app.openbill.ui.pdf.encodeQr
import app.openbill.ui.theme.Spacing
import kotlin.time.Instant
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.pluralStringResource
import app.openbill.ui.res.Res
import app.openbill.ui.res.sync_title
import app.openbill.ui.res.sync_not_available
import app.openbill.ui.res.sync_intro
import app.openbill.ui.res.sync_err_not_pairing_link
import app.openbill.ui.res.sync_connected_seeded
import app.openbill.ui.res.sync_the_server
import app.openbill.ui.res.sync_connected_resumed
import app.openbill.ui.res.sync_could_not_connect
import app.openbill.ui.res.sync_connect_this_device
import app.openbill.ui.res.sync_connect_instructions
import app.openbill.ui.res.sync_pairing_link
import app.openbill.ui.res.sync_use_this_link
import app.openbill.ui.res.sync_or_type_them
import app.openbill.ui.res.sync_server_address
import app.openbill.ui.res.sync_pairing_code
import app.openbill.ui.res.sync_certificate_fingerprint
import app.openbill.ui.res.sync_fingerprint_placeholder
import app.openbill.ui.res.sync_warning
import app.openbill.ui.res.sync_warn_insecure_http
import app.openbill.ui.res.sync_allow_unencrypted_http
import app.openbill.ui.res.sync_connect
import app.openbill.ui.res.sync_connecting
import app.openbill.ui.res.sync_connect_device_title
import app.openbill.ui.res.sync_confirm_replace_left
import app.openbill.ui.res.sync_confirm_replace_text
import app.openbill.ui.res.sync_cancel
import app.openbill.ui.res.sync_connected_to_name
import app.openbill.ui.res.sync_joined_dialog_text
import app.openbill.ui.res.sync_restart_now
import app.openbill.ui.res.sync_could_not_load_devices
import app.openbill.ui.res.sync_device_series_info
import app.openbill.ui.res.sync_device_series_info_pinned
import app.openbill.ui.res.sync_not_encrypted
import app.openbill.ui.res.sync_signed_out_reused
import app.openbill.ui.res.sync_signed_out_removed
import app.openbill.ui.res.sync_attention_needed
import app.openbill.ui.res.sync_media_waiting
import app.openbill.ui.res.sync_syncing
import app.openbill.ui.res.sync_sync_now
import app.openbill.ui.res.sync_add_another_device
import app.openbill.ui.res.sync_could_not_download_backup
import app.openbill.ui.res.sync_preparing_backup
import app.openbill.ui.res.sync_download_server_backup
import app.openbill.ui.res.sync_backup_instructions
import app.openbill.ui.res.sync_wait_for_wifi
import app.openbill.ui.res.sync_refused_changes
import app.openbill.ui.res.sync_dismiss_all
import app.openbill.ui.res.sync_refused_changes_description
import app.openbill.ui.res.sync_devices_on_workspace
import app.openbill.ui.res.sync_refresh
import app.openbill.ui.res.sync_devices_not_available_signed_out
import app.openbill.ui.res.sync_loading
import app.openbill.ui.res.sync_device_mine
import app.openbill.ui.res.sync_device_item_removed
import app.openbill.ui.res.sync_device_item_last_seen
import app.openbill.ui.res.sync_disconnect
import app.openbill.ui.res.sync_remove
import app.openbill.ui.res.sync_disconnect_this_device
import app.openbill.ui.res.sync_remove_device_title
import app.openbill.ui.res.sync_remove_device_text
import app.openbill.ui.res.sync_could_not_remove_device
import app.openbill.ui.res.sync_disconnect_device_title
import app.openbill.ui.res.sync_disconnect_device_text
import app.openbill.ui.res.sync_keep_changes_for_workspace
import app.openbill.ui.res.sync_disconnect_keep_changes_info
import app.openbill.ui.res.sync_disconnect_drop_changes
import app.openbill.ui.res.sync_disconnect_drop_changes_pending
import app.openbill.ui.res.sync_disconnected_data_stays
import app.openbill.ui.res.sync_disconnected_from_workspace
import app.openbill.ui.res.sync_changes_kept
import app.openbill.ui.res.sync_left_card_numbering_series
import app.openbill.ui.res.sync_forget_workspace
import app.openbill.ui.res.sync_forget_workspace_title
import app.openbill.ui.res.sync_forget_dialog_text
import app.openbill.ui.res.sync_no_longer_remembers
import app.openbill.ui.res.sync_forget
import app.openbill.ui.res.sync_status_up_to_date
import app.openbill.ui.res.sync_status_connected
import app.openbill.ui.res.sync_status_offline
import app.openbill.ui.res.sync_status_signed_out
import app.openbill.ui.res.sync_status_needs_attention
import app.openbill.ui.res.sync_status_not_connected
import app.openbill.ui.res.sync_last_sync
import app.openbill.ui.res.sync_not_synced_yet
import app.openbill.ui.res.sync_changes_waiting_to_be_sent
import app.openbill.ui.res.sync_no_reason_given
import app.openbill.ui.res.sync_dismiss
import app.openbill.ui.res.sync_could_not_create_code
import app.openbill.ui.res.sync_invite_instructions
import app.openbill.ui.res.sync_link
import app.openbill.ui.res.sync_share_pairing_link_title
import app.openbill.ui.res.sync_share_link
import app.openbill.ui.res.sync_done
import app.openbill.ui.res.sync_qr_too_long
import app.openbill.ui.res.sync_qr_content_description
import app.openbill.ui.res.misc_changes
import app.openbill.ui.res.rec_title
import app.openbill.ui.res.sync_recurring_could_not_move
import app.openbill.ui.res.sync_recurring_later
import app.openbill.ui.res.sync_recurring_left
import app.openbill.ui.res.sync_recurring_move
import app.openbill.ui.res.sync_recurring_none
import app.openbill.ui.res.sync_recurring_on

/** Settings > Sync server (owner only): connect this device, add devices, see what is waiting or refused. */
@Composable
fun SyncServerScreen(container: AppContainer, onBack: () -> Unit) {
    val sync = container.sync
    Scaffold(topBar = { AppTopBar(stringResource(Res.string.sync_title), onBack = onBack) }, snackbarHost = { AppSnackbarHost() }) { padding ->
        CenteredContent(Modifier.padding(padding)) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = pageGutter),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                if (sync == null) {
                    Text(stringResource(Res.string.sync_not_available), style = MaterialTheme.typography.bodyMedium)
                } else {
                    val status by sync.status.collectAsState()
                    // Held here, not in the form: the form goes away as soon as the connection is shown.
                    var joined by remember { mutableStateOf<String?>(null) }
                    joined?.let { JoinedDialog(sync, it) }
                    if (status.connection == null) {
                        Text(
                            stringResource(Res.string.sync_intro),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        status.left?.let { LeftCard(sync, it, status.pending) }
                        ConnectForm(container, sync) { joined = it }
                    } else {
                        ConnectedSection(container, sync, status)
                    }
                    Spacer(Modifier.height(Spacing.xl))
                }
            }
        }
    }
}

/**
 * Server address and one-time code, typed, pasted as an `openbill://pair` link, scanned (Android) or
 * arriving as a deep link. Used on this screen and on first run, before a business exists.
 */
@Composable
fun ConnectForm(container: AppContainer, sync: SyncManager, onJoined: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    val errNotPairingLink = stringResource(Res.string.sync_err_not_pairing_link)
    val msgConnectedSeeded = stringResource(Res.string.sync_connected_seeded)
    val theServer = stringResource(Res.string.sync_the_server)
    val msgConnectedResumed = stringResource(Res.string.sync_connected_resumed)
    val errCouldNotConnect = stringResource(Res.string.sync_could_not_connect)
    var link by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var fingerprint by remember { mutableStateOf("") }
    var plain by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmReplace by remember { mutableStateOf(false) }

    fun apply(text: String): Boolean {
        val parsed = PairingLink.parse(text)
        if (parsed == null) {
            error = errNotPairingLink
            return false
        }
        url = parsed.url
        code = parsed.code
        fingerprint = parsed.fingerprint.orEmpty()
        link = ""
        error = null
        return true
    }
    LaunchedEffect(Unit) {
        container.pendingPairing.collect { pending ->
            if (pending != null) {
                container.pendingPairing.value = null
                url = pending.url
                code = pending.code
                fingerprint = pending.fingerprint.orEmpty()
                error = null
            }
        }
    }

    fun connect(replace: Boolean) {
        busy = true
        error = null
        scope.launch {
            try {
                val result = sync.connect(PairingLink(url.trim(), code.trim(), null, fingerprint.trim().ifEmpty { null }), plain, replace)
                when (result) {
                    ConnectResult.SEEDED -> messages?.show(msgConnectedSeeded)
                    ConnectResult.JOINED -> onJoined(sync.status.value.connection?.workspaceName ?: theServer)
                    ConnectResult.RESUMED -> {
                        messages?.show(msgConnectedResumed)
                        sync.syncNow()
                    }
                }
            } catch (e: ReplaceNeededException) {
                // A used-up code cannot be confirmed: say so; the next Connect asks the same question with a new code.
                if (e.codeSpent) error = e.message else confirmReplace = true
            } catch (e: Exception) {
                container.inbox.recordError(container.now(), ErrorCode.SYNC_CONNECT, e)
                error = e.message ?: errCouldNotConnect
            } finally {
                busy = false
            }
        }
    }

    val insecure = url.trim().startsWith("http://") && runCatching { PairingLink.checkServerUrl(url, allowPlainHttp = false) }.isFailure

    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(stringResource(Res.string.sync_connect_this_device), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(Res.string.sync_connect_instructions),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                FormField(
                    stringResource(Res.string.sync_pairing_link), link, { link = it },
                    Modifier.weight(1f), placeholder = "openbill://pair?...", keyboardType = KeyboardType.Uri, capitalization = KeyboardCapitalization.None,
                    imeAction = ImeAction.Done, onImeAction = { apply(link) },
                )
                BarcodeScanButton(onScanned = { apply(it) })
            }
            if (link.isNotBlank()) TextButton(onClick = { apply(link) }) { Text(stringResource(Res.string.sync_use_this_link)) }
            Text(stringResource(Res.string.sync_or_type_them), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FormField(
                stringResource(Res.string.sync_server_address), url, { url = it }, placeholder = "https://192.168.1.10:8090",
                keyboardType = KeyboardType.Uri, capitalization = KeyboardCapitalization.None,
            )
            FormField(
                stringResource(Res.string.sync_pairing_code), code, { code = it.uppercase() }, placeholder = "XXXX-XXXX-XXXX",
                capitalization = KeyboardCapitalization.Characters,
            )
            FormField(
                stringResource(Res.string.sync_certificate_fingerprint), fingerprint, { fingerprint = it },
                capitalization = KeyboardCapitalization.None, placeholder = stringResource(Res.string.sync_fingerprint_placeholder), singleLine = false,
            )
            if (insecure) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Icon(Icons.Filled.Warning, contentDescription = stringResource(Res.string.sync_warning), tint = MaterialTheme.colorScheme.error)
                    Text(
                        stringResource(Res.string.sync_warn_insecure_http),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Row(
                    Modifier.fillMaxWidth().toggleable(plain, role = Role.Switch, onValueChange = { plain = it }),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(stringResource(Res.string.sync_allow_unencrypted_http), Modifier.weight(1f))
                    Switch(checked = plain, onCheckedChange = null)
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            PrimaryButton(
                stringResource(Res.string.sync_connect), {
                    scope.launch {
                        busy = true
                        val hasData = runCatching { sync.hasLocalData() }.getOrDefault(true)
                        busy = false
                        if (hasData) confirmReplace = true else connect(false)
                    }
                },
                Modifier.fillMaxWidth(), enabled = url.isNotBlank() && code.isNotBlank(), busy = busy, busyText = stringResource(Res.string.sync_connecting),
            )
        }
    }

    if (confirmReplace) {
        val left = sync.status.collectAsState().value.left
        AlertDialog(
            onDismissRequest = { confirmReplace = false },
            title = { Text(stringResource(Res.string.sync_connect_device_title)) },
            text = {
                Text(
                    (if (left != null) stringResource(Res.string.sync_confirm_replace_left, left.workspaceName, left.series) + " " else "") +
                        stringResource(Res.string.sync_confirm_replace_text),
                )
            },
            confirmButton = { TextButton(onClick = { confirmReplace = false; connect(true) }) { Text(stringResource(Res.string.sync_connect)) } },
            dismissButton = { TextButton(onClick = { confirmReplace = false }) { Text(stringResource(Res.string.sync_cancel)) } },
        )
    }
}

/** After joining a workspace that held data: the database was replaced, so the app must start again on it. */
@Composable
fun JoinedDialog(sync: SyncManager, name: String) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(Res.string.sync_connected_to_name, name)) },
        text = { Text(stringResource(Res.string.sync_joined_dialog_text)) },
        confirmButton = { TextButton(onClick = { sync.restartApp() }) { Text(stringResource(Res.string.sync_restart_now)) } },
    )
}

@Composable
private fun ConnectedSection(container: AppContainer, sync: SyncManager, status: SyncStatus) {
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    val errCouldNotLoadDevices = stringResource(Res.string.sync_could_not_load_devices)
    val errCouldNotDownloadBackup = stringResource(Res.string.sync_could_not_download_backup)
    val errCouldNotRemoveDevice = stringResource(Res.string.sync_could_not_remove_device)
    val msgDisconnectedDataStays = stringResource(Res.string.sync_disconnected_data_stays)
    val connection = status.connection ?: return
    var inviting by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    var devices by remember { mutableStateOf<List<ServerDevice>?>(null) }
    var devicesError by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<ServerDevice?>(null) }
    var reload by remember { mutableStateOf(0) }
    var recurringOn by remember { mutableStateOf<ServerDevice?>(null) }
    val msgRecurringLater = stringResource(Res.string.sync_recurring_later)
    val errRecurring = stringResource(Res.string.sync_recurring_could_not_move)
    LaunchedEffect(connection.workspaceId, reload, status.phase == SyncStatus.Phase.ATTENTION) {
        devicesError = null
        devices = null
        runCatching { sync.devices().also { recurringOn = sync.recurringDevice(it) } }.onSuccess { devices = it }.onFailure { devicesError = it.message ?: errCouldNotLoadDevices }
    }

    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(connection.workspaceName, style = MaterialTheme.typography.titleMedium)
            Text(connection.url, style = MaterialTheme.typography.bodyMedium)
            Text(
                stringResource(
                    if (connection.fingerprint != null) Res.string.sync_device_series_info_pinned else Res.string.sync_device_series_info,
                    sync.deviceName,
                    connection.series,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (connection.url.startsWith("http://")) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Icon(Icons.Filled.Warning, contentDescription = stringResource(Res.string.sync_warning), tint = MaterialTheme.colorScheme.error)
                    Text(stringResource(Res.string.sync_not_encrypted), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
            HorizontalDivider(Modifier.padding(vertical = Spacing.xs))
            StatusLine(status, container.timeZone)
            if (status.phase == SyncStatus.Phase.ATTENTION) {
                Text(
                    stringResource(
                        when (status.signedOut) {
                            SyncStatus.SignedOut.REUSED -> Res.string.sync_signed_out_reused
                            SyncStatus.SignedOut.REMOVED -> Res.string.sync_signed_out_removed
                            null -> Res.string.sync_attention_needed
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (status.signedOut != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (status.mediaWaiting > 0) {
                Text(
                    pluralStringResource(Res.plurals.sync_media_waiting, status.mediaWaiting, status.mediaWaiting),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            status.mediaProblem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            // Signed out: nothing below works until the device is disconnected and connected again.
            if (status.signedOut == null) Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                FilledTonalButton(onClick = { scope.launch { sync.syncNow() } }, enabled = status.phase != SyncStatus.Phase.SYNCING) {
                    Text(stringResource(if (status.phase == SyncStatus.Phase.SYNCING) Res.string.sync_syncing else Res.string.sync_sync_now))
                }
                OutlinedButton(onClick = { inviting = true }) { Text(stringResource(Res.string.sync_add_another_device)) }
            }
            val backupService = LocalBackupService.current
            if (backupService != null && status.signedOut == null) {
                OutlinedButton(
                    enabled = !downloading,
                    onClick = {
                        downloading = true
                        scope.launch {
                            runCatching { sync.downloadServerBackup().let { backupService.saveFile(it.fileName, it.bytes) } }.recorded(container, ErrorCode.SYNC_BACKUP)
                                .onSuccess { saved -> saved?.let { messages?.show(it) } }
                                .onFailure { messages?.show(it.message ?: errCouldNotDownloadBackup) }
                            downloading = false
                        }
                    },
                ) { Text(stringResource(if (downloading) Res.string.sync_preparing_backup else Res.string.sync_download_server_backup)) }
                Text(
                    stringResource(Res.string.sync_backup_instructions),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (sync.canSkipMetered) {
                Row(
                    Modifier.fillMaxWidth().toggleable(status.skipMetered, role = Role.Switch, onValueChange = sync::setSkipMetered),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(stringResource(Res.string.sync_wait_for_wifi), Modifier.weight(1f))
                    Switch(checked = status.skipMetered, onCheckedChange = null)
                }
            }
        }
    }

    if (status.rejected.isNotEmpty()) {
        SectionHeader(stringResource(Res.string.sync_refused_changes, status.rejected.size)) {
            TextButton(onClick = { sync.dismissRejected() }) { Text(stringResource(Res.string.sync_dismiss_all)) }
        }
        Text(
            stringResource(Res.string.sync_refused_changes_description),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        status.rejected.takeLast(30).reversed().forEach { r -> RejectedRow(r, container.timeZone) { sync.dismissRejected(r.opId) } }
    }

    SectionHeader(stringResource(Res.string.sync_devices_on_workspace)) {
        TextButton(onClick = { reload++ }) { Text(stringResource(Res.string.sync_refresh)) }
    }
    when {
        devicesError != null && status.signedOut != null -> Text(stringResource(Res.string.sync_devices_not_available_signed_out), style = MaterialTheme.typography.bodyMedium)
        devicesError != null -> Text(devicesError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        devices == null -> Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(stringResource(Res.string.sync_loading), style = MaterialTheme.typography.bodyMedium)
        }
        else -> devices!!.forEach { d ->
            val mine = d.id == connection.deviceId
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Column(Modifier.weight(1f)) {
                    Text(if (mine) stringResource(Res.string.sync_device_mine, d.name) else d.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (d.revokedAt != null) stringResource(Res.string.sync_device_item_removed, d.platform, d.series, fmt(d.revokedAt!!, container.timeZone))
                        else stringResource(Res.string.sync_device_item_last_seen, d.platform, d.series, fmt(d.lastSeenAt, container.timeZone)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (d.revokedAt == null) TextButton(onClick = { if (mine) confirmDisconnect = true else removing = d }) { Text(stringResource(if (mine) Res.string.sync_disconnect else Res.string.sync_remove)) }
            }
        }
    }

    if (devices != null) {
        val on = recurringOn
        SectionHeader(stringResource(Res.string.rec_title)) {
            if (on?.id != connection.deviceId) {
                TextButton(onClick = {
                    scope.launch {
                        runCatching { sync.makeRecurringHere() }
                            .onSuccess { if (!it) messages?.show(msgRecurringLater) }
                            .onFailure { messages?.show(it.message ?: errRecurring) }
                        reload++
                    }
                }) { Text(stringResource(Res.string.sync_recurring_move)) }
            }
        }
        Text(
            if (on == null) stringResource(Res.string.sync_recurring_none) else stringResource(Res.string.sync_recurring_on, on.name),
            style = MaterialTheme.typography.bodyMedium,
            color = if (on == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
    }

    Spacer(Modifier.height(Spacing.md))
    OutlinedButton(onClick = { confirmDisconnect = true }, Modifier.fillMaxWidth()) { Text(stringResource(Res.string.sync_disconnect_this_device)) }

    if (inviting) InviteDialog(container, sync) { inviting = false }
    removing?.let { d ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(Res.string.sync_remove_device_title, d.name)) },
            text = {
                Text(stringResource(Res.string.sync_remove_device_text, d.name))
            },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    scope.launch {
                        runCatching { sync.revoke(d.id) }.onFailure { messages?.show(it.message ?: errCouldNotRemoveDevice) }.onSuccess { reload++ }
                    }
                }) { Text(stringResource(Res.string.sync_remove)) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(Res.string.sync_cancel)) } },
        )
    }
    if (confirmDisconnect) {
        var keepChanges by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text(stringResource(Res.string.sync_disconnect_device_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text(stringResource(Res.string.sync_disconnect_device_text))
                    Row(
                        Modifier.fillMaxWidth().toggleable(keepChanges, role = Role.Switch, onValueChange = { keepChanges = it }),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        Text(
                            stringResource(Res.string.sync_keep_changes_for_workspace, connection.workspaceName),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Switch(checked = keepChanges, onCheckedChange = null)
                    }
                    Text(
                        if (keepChanges) stringResource(Res.string.sync_disconnect_keep_changes_info)
                        else if (status.pending > 0) pluralStringResource(Res.plurals.sync_disconnect_drop_changes_pending, status.pending.toInt(), status.pending)
                        else stringResource(Res.string.sync_disconnect_drop_changes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDisconnect = false
                    scope.launch { sync.disconnect(keepChanges); messages?.show(msgDisconnectedDataStays) }
                }) { Text(stringResource(Res.string.sync_disconnect)) }
            },
            dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text(stringResource(Res.string.sync_cancel)) } },
        )
    }
}

/** A device that left its workspace keeping its changes: what is kept, and the way to forget it. */
@Composable
private fun LeftCard(sync: SyncManager, left: LeftWorkspace, pending: Long) {
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    val msgNoLongerRemembers = stringResource(Res.string.sync_no_longer_remembers, left.workspaceName)
    var confirm by remember { mutableStateOf(false) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(stringResource(Res.string.sync_disconnected_from_workspace, left.workspaceName), style = MaterialTheme.typography.titleMedium)
            Text(
                (if (pending > 0) pluralStringResource(Res.plurals.sync_changes_kept, pending.toInt(), pending, left.workspaceName) + " " else "") +
                    stringResource(Res.string.sync_left_card_numbering_series, left.series),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(stringResource(Res.string.sync_recurring_left), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { confirm = true }) { Text(stringResource(Res.string.sync_forget_workspace, left.workspaceName)) }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(Res.string.sync_forget_workspace_title, left.workspaceName)) },
            text = { Text(stringResource(Res.string.sync_forget_dialog_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    scope.launch { sync.leave(); messages?.show(msgNoLongerRemembers) }
                }) { Text(stringResource(Res.string.sync_forget)) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(Res.string.sync_cancel)) } },
        )
    }
}

@Composable
private fun changes(n: Long) = pluralStringResource(Res.plurals.misc_changes, n.toInt(), n)

/** One line of state: always an icon and words, never colour alone. */
@Composable
private fun StatusLine(status: SyncStatus, zone: TimeZone) {
    val (icon, textRes) = when (status.phase) {
        SyncStatus.Phase.SYNCING -> null to Res.string.sync_syncing
        SyncStatus.Phase.IDLE -> Icons.Filled.Check to if (status.pending == 0L) Res.string.sync_status_up_to_date else Res.string.sync_status_connected
        SyncStatus.Phase.OFFLINE -> Icons.Filled.Warning to Res.string.sync_status_offline
        SyncStatus.Phase.ATTENTION -> Icons.Filled.Warning to if (status.signedOut != null) Res.string.sync_status_signed_out else Res.string.sync_status_needs_attention
        SyncStatus.Phase.OFF -> Icons.Filled.Info to Res.string.sync_status_not_connected
    }
    val bad = status.phase == SyncStatus.Phase.OFFLINE || status.phase == SyncStatus.Phase.ATTENTION
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        if (icon == null) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(icon, contentDescription = null, tint = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        Text(stringResource(textRes), style = MaterialTheme.typography.titleSmall)
    }
    Text(
        (status.lastSyncAt?.let { stringResource(Res.string.sync_last_sync, fmt(it, zone)) } ?: stringResource(Res.string.sync_not_synced_yet)) +
            if (status.pending > 0) " · " + pluralStringResource(Res.plurals.sync_changes_waiting_to_be_sent, status.pending.toInt(), status.pending) else "",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    // A sign-out is explained in full below the status; do not say it twice.
    status.message?.takeIf { status.signedOut == null }?.let { Text(it, color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium) }
}

@Composable
private fun RejectedRow(r: RejectedOp, zone: TimeZone, onDismiss: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Column(Modifier.weight(1f)) {
            Text("${r.entity.replace('_', ' ')} ${r.entityId.takeLast(8)}: ${r.action ?: r.kind}", style = MaterialTheme.typography.bodyMedium)
            Text(r.reason ?: stringResource(Res.string.sync_no_reason_given), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(fmt(r.at, zone), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onDismiss) { Text(stringResource(Res.string.sync_dismiss)) }
    }
}

/** A fresh one-time code as QR, link and words; valid for ten minutes. */
@Composable
private fun InviteDialog(container: AppContainer, sync: SyncManager, onClose: () -> Unit) {
    var invite by remember { mutableStateOf<PairingLink?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val errCouldNotCreateCode = stringResource(Res.string.sync_could_not_create_code)
    val shareLinkTitle = stringResource(Res.string.sync_share_pairing_link_title)
    LaunchedEffect(Unit) { runCatching { sync.invite() }.onSuccess { invite = it }.onFailure { failure = it.message ?: errCouldNotCreateCode } }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(Res.string.sync_add_another_device)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                val link = invite
                when {
                    failure != null -> Text(failure!!, color = MaterialTheme.colorScheme.error)
                    link == null -> CircularProgressIndicator()
                    else -> {
                        val text = link.toLink()
                        Text(stringResource(Res.string.sync_invite_instructions), style = MaterialTheme.typography.bodySmall)
                        QrImage(text, Modifier.align(Alignment.CenterHorizontally))
                        Text(stringResource(Res.string.sync_server_address), style = MaterialTheme.typography.labelMedium)
                        SelectionContainer { Text(link.url, style = MaterialTheme.typography.bodyLarge) }
                        Text(stringResource(Res.string.sync_pairing_code), style = MaterialTheme.typography.labelMedium)
                        SelectionContainer { Text(link.code, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace) }
                        Text(stringResource(Res.string.sync_link), style = MaterialTheme.typography.labelMedium)
                        SelectionContainer { Text(text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
                        OutlinedButton(onClick = { scope.launch { container.platform.shareText(shareLinkTitle, text) } }) { Text(stringResource(Res.string.sync_share_link)) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(Res.string.sync_done)) } },
    )
}

/** The QR code, always dark on white with a quiet zone so any scanner reads it, in dark mode too. */
@Composable
private fun QrImage(text: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) { encodeQr(text) }
    val qrContentDescription = stringResource(Res.string.sync_qr_content_description)
    if (matrix == null) {
        Text(stringResource(Res.string.sync_qr_too_long), style = MaterialTheme.typography.bodySmall)
        return
    }
    val quiet = 4
    Canvas(
        modifier.size(240.dp).background(Color.White).semantics { contentDescription = qrContentDescription },
    ) {
        val modules = matrix.size + quiet * 2
        val cell = size.minDimension / modules
        for (row in 0 until matrix.size) for (col in 0 until matrix.size) {
            if (matrix[row, col]) drawRect(Color.Black, Offset((col + quiet) * cell, (row + quiet) * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}

private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

private fun fmt(millis: Long, zone: TimeZone): String {
    val t = Instant.fromEpochMilliseconds(millis).toLocalDateTime(zone)
    return "${t.day} ${MONTHS[t.month.ordinal]} ${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')}"
}
