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
import androidx.compose.material3.AlertDialog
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
import app.openbill.ui.barcode.BarcodeScanButton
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

/** Settings > Sync server (owner only): connect this device, add devices, see what is waiting or refused. */
@Composable
fun SyncServerScreen(container: AppContainer, onBack: () -> Unit) {
    val sync = container.sync
    Scaffold(topBar = { AppTopBar("Sync server", onBack = onBack) }, snackbarHost = { AppSnackbarHost() }) { padding ->
        CenteredContent(Modifier.padding(padding)) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = pageGutter),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                if (sync == null) {
                    Text("Sync is not available in this build.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    val status by sync.status.collectAsState()
                    // Held here, not in the form: the form goes away as soon as the connection is shown.
                    var joined by remember { mutableStateOf<String?>(null) }
                    joined?.let { JoinedDialog(sync, it) }
                    if (status.connection == null) {
                        Text(
                            "Keep this business in step across your devices through a server you run: your own computer, a small box, or a hosted one. " +
                                "Every device keeps a full copy and works offline; changes are exchanged when they can reach the server.",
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
            error = "That is not an OpenBill pairing link. It starts with openbill://pair"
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
                    ConnectResult.SEEDED -> messages?.show("Connected. This device's data is now on the server.")
                    ConnectResult.JOINED -> onJoined(sync.status.value.connection?.workspaceName ?: "the server")
                    ConnectResult.RESUMED -> {
                        messages?.show("Connected again. Changes made while disconnected are being sent.")
                        sync.syncNow()
                    }
                }
            } catch (e: ReplaceNeededException) {
                // A used-up code cannot be confirmed: say so; the next Connect asks the same question with a new code.
                if (e.codeSpent) error = e.message else confirmReplace = true
            } catch (e: Exception) {
                error = e.message ?: "Could not connect"
            } finally {
                busy = false
            }
        }
    }

    val insecure = url.trim().startsWith("http://") && !listOf("localhost", "127.", "[::1]").any { url.trim().removePrefix("http://").startsWith(it) }

    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text("Connect this device", style = MaterialTheme.typography.titleMedium)
            Text(
                "Ask the owner for a pairing code, or scan the QR code shown on a connected device (Sync server > Add another device).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                FormField(
                    "Pairing link", link, { link = it },
                    Modifier.weight(1f), placeholder = "openbill://pair?...", keyboardType = KeyboardType.Uri, capitalization = KeyboardCapitalization.None,
                    imeAction = ImeAction.Done, onImeAction = { apply(link) },
                )
                BarcodeScanButton(onScanned = { apply(it) })
            }
            if (link.isNotBlank()) TextButton(onClick = { apply(link) }) { Text("Use this link") }
            Text("or type them", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FormField(
                "Server address", url, { url = it }, placeholder = "https://192.168.1.10:8090",
                keyboardType = KeyboardType.Uri, capitalization = KeyboardCapitalization.None,
            )
            FormField(
                "Pairing code", code, { code = it.uppercase() }, placeholder = "XXXX-XXXX-XXXX",
                capitalization = KeyboardCapitalization.Characters,
            )
            FormField(
                "Certificate fingerprint (own server with a self-signed certificate)", fingerprint, { fingerprint = it },
                capitalization = KeyboardCapitalization.None, placeholder = "SHA-256, filled in by the link", singleLine = false,
            )
            if (insecure) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Icon(Icons.Filled.Warning, contentDescription = "Warning", tint = MaterialTheme.colorScheme.error)
                    Text(
                        "This address is not encrypted (http). Your business data would travel in the clear. Use https, or allow it only on a network you control.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Row(
                    Modifier.fillMaxWidth().toggleable(plain, role = Role.Switch, onValueChange = { plain = it }),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Allow unencrypted http on my own network", Modifier.weight(1f))
                    Switch(checked = plain, onCheckedChange = null)
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            PrimaryButton(
                "Connect", {
                    scope.launch {
                        busy = true
                        val hasData = runCatching { sync.hasLocalData() }.getOrDefault(true)
                        busy = false
                        if (hasData) confirmReplace = true else connect(false)
                    }
                },
                Modifier.fillMaxWidth(), enabled = url.isNotBlank() && code.isNotBlank(), busy = busy, busyText = "Connecting…",
            )
        }
    }

    if (confirmReplace) {
        val left = sync.status.collectAsState().value.left
        AlertDialog(
            onDismissRequest = { confirmReplace = false },
            title = { Text("Connect this device?") },
            text = {
                Text(
                    (if (left != null) "If this code is for ${left.workspaceName}, the workspace this device left, nothing is replaced: its kept changes are sent and numbering carries on in series ${left.series}.\n\nOtherwise: " else "") +
                        "If the server is empty, this device's businesses are uploaded to it. If the server already holds data, " +
                        "that data replaces what is on this device; the current data is kept as a safety copy on this device first.",
                )
            },
            confirmButton = { TextButton(onClick = { confirmReplace = false; connect(true) }) { Text("Connect") } },
            dismissButton = { TextButton(onClick = { confirmReplace = false }) { Text("Cancel") } },
        )
    }
}

/** After joining a workspace that held data: the database was replaced, so the app must start again on it. */
@Composable
fun JoinedDialog(sync: SyncManager, name: String) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Connected to $name") },
        text = { Text("This device now has the server's data. OpenBill restarts to open it (on a computer it closes: start it again).") },
        confirmButton = { TextButton(onClick = { sync.restartApp() }) { Text("Restart now") } },
    )
}

@Composable
private fun ConnectedSection(container: AppContainer, sync: SyncManager, status: SyncStatus) {
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    val connection = status.connection ?: return
    var inviting by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    var devices by remember { mutableStateOf<List<ServerDevice>?>(null) }
    var devicesError by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<ServerDevice?>(null) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(connection.workspaceId, reload, status.phase == SyncStatus.Phase.ATTENTION) {
        devicesError = null
        devices = null
        runCatching { sync.devices() }.onSuccess { devices = it }.onFailure { devicesError = it.message ?: "Could not load devices" }
    }

    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(connection.workspaceName, style = MaterialTheme.typography.titleMedium)
            Text(connection.url, style = MaterialTheme.typography.bodyMedium)
            Text(
                "This device: ${sync.deviceName}, series ${connection.series}. Every device numbers in its own series, so numbers never repeat" +
                    if (connection.fingerprint != null) ". Certificate pinned." else ".",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (connection.url.startsWith("http://")) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Icon(Icons.Filled.Warning, contentDescription = "Warning", tint = MaterialTheme.colorScheme.error)
                    Text("Not encrypted (http).", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
            HorizontalDivider(Modifier.padding(vertical = Spacing.xs))
            StatusLine(status, container.timeZone)
            if (status.phase == SyncStatus.Phase.ATTENTION) {
                Text(
                    when (status.signedOut) {
                        SyncStatus.SignedOut.REUSED ->
                            "The server signed this device out for safety: its sign-in was used twice, so a copy of it may exist somewhere else. " +
                                "Nothing was lost: its data and unsent changes are still here. Disconnect it (keeping the changes), then connect again with a new code from the owner; the changes are sent then."
                        SyncStatus.SignedOut.REMOVED ->
                            "Signed out: the owner removed this device from the server. Its data and unsent changes are still here. " +
                                "Disconnect it (keeping the changes), then connect again with a new code from the owner; the changes are sent then."
                        null -> "To continue, disconnect this device and connect it again with a new code from the owner. Everything here stays as it is."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (status.signedOut != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (status.mediaWaiting > 0) {
                Text(
                    (if (status.mediaWaiting == 1) "1 picture is" else "${status.mediaWaiting} pictures are") +
                        " still being sent or fetched (logos, signatures, item photos); a placeholder shows until " + (if (status.mediaWaiting == 1) "it arrives." else "they arrive."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            status.mediaProblem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            // Signed out: nothing below works until the device is disconnected and connected again.
            if (status.signedOut == null) Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                FilledTonalButton(onClick = { scope.launch { sync.syncNow() } }, enabled = status.phase != SyncStatus.Phase.SYNCING) {
                    Text(if (status.phase == SyncStatus.Phase.SYNCING) "Syncing…" else "Sync now")
                }
                OutlinedButton(onClick = { inviting = true }) { Text("Add another device") }
            }
            val backupService = LocalBackupService.current
            if (backupService != null && status.signedOut == null) {
                OutlinedButton(
                    enabled = !downloading,
                    onClick = {
                        downloading = true
                        scope.launch {
                            runCatching { sync.downloadServerBackup().let { backupService.saveFile(it.fileName, it.bytes) } }
                                .onSuccess { saved -> saved?.let { messages?.show(it) } }
                                .onFailure { messages?.show(it.message ?: "Could not download the backup") }
                            downloading = false
                        }
                    },
                ) { Text(if (downloading) "Preparing backup…" else "Download server backup") }
                Text(
                    "Owner only. Saves the server's copy of this business, with pictures, as a backup file. To use it without a server, choose Restore from backup in the Backup section (the app asks to leave the server first; the restored business is standalone).",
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
                    Text("Wait for Wi-Fi: no background sync on mobile data", Modifier.weight(1f))
                    Switch(checked = status.skipMetered, onCheckedChange = null)
                }
            }
        }
    }

    if (status.rejected.isNotEmpty()) {
        SectionHeader("Refused changes (${status.rejected.size})") {
            TextButton(onClick = { sync.dismissRejected() }) { Text("Dismiss all") }
        }
        Text(
            "The server did not take these changes of this device, for the reason given. The server's version was kept; check the records and enter again what is still needed.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        status.rejected.takeLast(30).reversed().forEach { r -> RejectedRow(r, container.timeZone) { sync.dismissRejected(r.opId) } }
    }

    SectionHeader("Devices on this workspace") {
        TextButton(onClick = { reload++ }) { Text("Refresh") }
    }
    when {
        devicesError != null && status.signedOut != null -> Text("The device list is not available while this device is signed out.", style = MaterialTheme.typography.bodyMedium)
        devicesError != null -> Text(devicesError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        devices == null -> Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text("Loading…", style = MaterialTheme.typography.bodyMedium)
        }
        else -> devices!!.forEach { d ->
            val mine = d.id == connection.deviceId
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Column(Modifier.weight(1f)) {
                    Text(d.name + if (mine) " (this device)" else "", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "${d.platform}, series ${d.series}, " + if (d.revokedAt != null) "removed ${fmt(d.revokedAt!!, container.timeZone)}" else "last seen ${fmt(d.lastSeenAt, container.timeZone)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (d.revokedAt == null) TextButton(onClick = { if (mine) confirmDisconnect = true else removing = d }) { Text(if (mine) "Disconnect" else "Remove") }
            }
        }
    }

    Spacer(Modifier.height(Spacing.md))
    OutlinedButton(onClick = { confirmDisconnect = true }, Modifier.fillMaxWidth()) { Text("Disconnect this device") }

    if (inviting) InviteDialog(container, sync) { inviting = false }
    removing?.let { d ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${d.name}?") },
            text = {
                Text("${d.name} is signed out of the server at once and stops syncing. Its own copy of the data stays on it; changes it has not sent yet are not lost, but cannot be sent until it is paired again.")
            },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    scope.launch {
                        runCatching { sync.revoke(d.id) }.onFailure { messages?.show(it.message ?: "Could not remove the device") }.onSuccess { reload++ }
                    }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
    if (confirmDisconnect) {
        var keepChanges by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text("Disconnect this device?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text("All data stays on this device and it works on its own again. Numbering carries on from where it stands, so no number is repeated.")
                    Row(
                        Modifier.fillMaxWidth().toggleable(keepChanges, role = Role.Switch, onValueChange = { keepChanges = it }),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        Text(
                            "Keep my changes for ${connection.workspaceName}: ones not sent yet, and new ones made while disconnected, are sent when this device connects to it again",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Switch(checked = keepChanges, onCheckedChange = null)
                    }
                    Text(
                        if (keepChanges) "Connecting to another workspace later replaces this device's data with it (a safety copy is kept) and drops these changes."
                        else "These changes stay in this device's data but are never sent. Connecting later starts from the server's data" +
                            (if (status.pending > 0) " (${status.pending} unsent ${if (status.pending == 1L) "change" else "changes"} now)." else "."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDisconnect = false
                    scope.launch { sync.disconnect(keepChanges); messages?.show("Disconnected. Your data stays on this device.") }
                }) { Text("Disconnect") }
            },
            dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text("Cancel") } },
        )
    }
}

/** A device that left its workspace keeping its changes: what is kept, and the way to forget it. */
@Composable
private fun LeftCard(sync: SyncManager, left: LeftWorkspace, pending: Long) {
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    var confirm by remember { mutableStateOf(false) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text("Disconnected from ${left.workspaceName}", style = MaterialTheme.typography.titleMedium)
            Text(
                (if (pending > 0) "${changes(pending)} kept, to be sent when you connect to ${left.workspaceName} again. " else "") +
                    "This device keeps numbering in series ${left.series}. Ask the owner for a new code to connect again.",
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onClick = { confirm = true }) { Text("Forget ${left.workspaceName}") }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Forget ${left.workspaceName}?") },
            text = { Text("Changes not sent yet stay in this device's data but are never sent, and connecting later starts from the server's data.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    scope.launch { sync.leave(); messages?.show("This device no longer remembers ${left.workspaceName}.") }
                }) { Text("Forget") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

private fun changes(n: Long) = if (n == 1L) "1 change" else "$n changes"

/** One line of state: always an icon and words, never colour alone. */
@Composable
private fun StatusLine(status: SyncStatus, zone: TimeZone) {
    val (icon, text) = when (status.phase) {
        SyncStatus.Phase.SYNCING -> null to "Syncing…"
        SyncStatus.Phase.IDLE -> Icons.Filled.Check to if (status.pending == 0L) "Up to date" else "Connected"
        SyncStatus.Phase.OFFLINE -> Icons.Filled.Warning to "Offline: changes wait on this device"
        SyncStatus.Phase.ATTENTION -> Icons.Filled.Warning to if (status.signedOut != null) "Signed out" else "Needs attention"
        SyncStatus.Phase.OFF -> Icons.Filled.Info to "Not connected"
    }
    val bad = status.phase == SyncStatus.Phase.OFFLINE || status.phase == SyncStatus.Phase.ATTENTION
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        if (icon == null) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(icon, contentDescription = null, tint = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.titleSmall)
    }
    Text(
        (status.lastSyncAt?.let { "Last sync ${fmt(it, zone)}" } ?: "Not synced yet") +
            if (status.pending > 0) " · ${changes(status.pending)} waiting to be sent" else "",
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
            Text(r.reason ?: "No reason given", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(fmt(r.at, zone), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onDismiss) { Text("Dismiss") }
    }
}

/** A fresh one-time code as QR, link and words; valid for ten minutes. */
@Composable
private fun InviteDialog(container: AppContainer, sync: SyncManager, onClose: () -> Unit) {
    var invite by remember { mutableStateOf<PairingLink?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { runCatching { sync.invite() }.onSuccess { invite = it }.onFailure { failure = it.message ?: "Could not create a code" } }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Add another device") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                val link = invite
                when {
                    failure != null -> Text(failure!!, color = MaterialTheme.colorScheme.error)
                    link == null -> CircularProgressIndicator()
                    else -> {
                        val text = link.toLink()
                        Text("On the other device open OpenBill > More > Sync server and scan this, or type the address and code. It works once, for ten minutes.", style = MaterialTheme.typography.bodySmall)
                        QrImage(text, Modifier.align(Alignment.CenterHorizontally))
                        Text("Server address", style = MaterialTheme.typography.labelMedium)
                        SelectionContainer { Text(link.url, style = MaterialTheme.typography.bodyLarge) }
                        Text("Pairing code", style = MaterialTheme.typography.labelMedium)
                        SelectionContainer { Text(link.code, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace) }
                        Text("Link", style = MaterialTheme.typography.labelMedium)
                        SelectionContainer { Text(text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
                        OutlinedButton(onClick = { scope.launch { container.platform.shareText("OpenBill pairing link", text) } }) { Text("Share link") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done") } },
    )
}

/** The QR code, always dark on white with a quiet zone so any scanner reads it, in dark mode too. */
@Composable
private fun QrImage(text: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) { encodeQr(text) }
    if (matrix == null) {
        Text("The link is too long for a QR code; use the address and code.", style = MaterialTheme.typography.bodySmall)
        return
    }
    val quiet = 4
    Canvas(
        modifier.size(240.dp).background(Color.White).semantics { contentDescription = "QR code with the pairing link. The same information is written below." },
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
