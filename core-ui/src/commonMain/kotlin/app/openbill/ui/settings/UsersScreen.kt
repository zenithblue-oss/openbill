package app.openbill.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import app.openbill.ui.labelRes
import app.openbill.ui.summaryRes
import app.openbill.core.domain.model.AppUser
import app.openbill.core.domain.model.AuditEvent
import app.openbill.core.domain.model.Role
import app.openbill.ui.AppContainer
import app.openbill.ui.Session
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.components.AppSnackbarHost
import app.openbill.ui.components.AppTopBar
import app.openbill.ui.components.AskToDiscard
import app.openbill.ui.components.CenteredContent
import app.openbill.ui.components.FormField
import app.openbill.ui.components.LocalAppMessages
import app.openbill.ui.components.SectionHeader
import app.openbill.ui.components.pageGutter
import app.openbill.ui.theme.Spacing
import kotlinx.coroutines.launch
import app.openbill.ui.res.Res
import app.openbill.ui.res.users_active
import app.openbill.ui.res.users_active_supporting
import app.openbill.ui.res.users_add_user
import app.openbill.ui.res.users_cancel
import app.openbill.ui.res.users_could_not_save
import app.openbill.ui.res.users_edit
import app.openbill.ui.res.users_edit_user
import app.openbill.ui.res.users_lock_off_hint
import app.openbill.ui.res.users_lock_on_hint
import app.openbill.ui.res.users_managers_can_change_settings
import app.openbill.ui.res.users_managers_settings_supporting
import app.openbill.ui.res.users_name
import app.openbill.ui.res.users_new_pin_keep
import app.openbill.ui.res.users_owner_hint
import app.openbill.ui.res.users_pin
import app.openbill.ui.res.users_pin_hint
import app.openbill.ui.res.users_pins_do_not_match
import app.openbill.ui.res.users_repeat_pin
import app.openbill.ui.res.users_role_deactivated
import app.openbill.ui.res.users_role_summary
import app.openbill.ui.res.users_save
import app.openbill.ui.res.users_saved
import app.openbill.ui.res.users_section_users
import app.openbill.ui.res.users_someone_already_has_name
import app.openbill.ui.res.users_title
import app.openbill.ui.res.users_user_added
import app.openbill.ui.res.users_what_each_role_can_do
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * Owner-only: staff who share this install, each with a role and a PIN of their own. Users are
 * deactivated, never deleted, so the activity log and by-user reports keep their names.
 */
@Composable
fun UsersScreen(container: AppContainer, session: Session, onBack: () -> Unit) {
    val users by remember { container.repositories.users.observeUsers() }.collectAsState(initial = emptyList())
    val lockOn = container.appLock.isEnabled
    var editing by remember { mutableStateOf<AppUser?>(null) }
    var adding by remember { mutableStateOf(false) }
    Scaffold(topBar = { AppTopBar(stringResource(Res.string.users_title), onBack = onBack) }, snackbarHost = { AppSnackbarHost() }) { padding ->
        CenteredContent(Modifier.padding(padding)) {
            LazyColumn(contentPadding = PaddingValues(bottom = Spacing.xl)) {
                item {
                    Column(Modifier.padding(horizontal = pageGutter), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        Text(
                            if (lockOn) {
                                stringResource(Res.string.users_lock_on_hint)
                            } else {
                                stringResource(Res.string.users_lock_off_hint)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        FilledTonalButton(enabled = lockOn, onClick = { adding = true }) { Text(stringResource(Res.string.users_add_user)) }
                        SectionHeader(stringResource(Res.string.users_section_users))
                    }
                }
                items(users, key = { it.id }) { u ->
                    ListItem(
                        headlineContent = { Text(u.name) },
                        supportingContent = { Text(if (u.active) stringResource(u.role.labelRes()) else stringResource(Res.string.users_role_deactivated, stringResource(u.role.labelRes()))) },
                        modifier = Modifier.clickable(role = SemanticsRole.Button, onClickLabel = stringResource(Res.string.users_edit)) { editing = u },
                    )
                }
                item {
                    val managersSettings = session.settings.managersChangeSettings
                    val scope = rememberCoroutineScope()
                    val messages = LocalAppMessages.current
                    ListItem(
                        headlineContent = { Text(stringResource(Res.string.users_managers_can_change_settings)) },
                        supportingContent = {
                            Text(stringResource(Res.string.users_managers_settings_supporting, session.firm.name))
                        },
                        trailingContent = { Switch(checked = managersSettings, onCheckedChange = null) },
                        modifier = Modifier.toggleable(managersSettings, role = SemanticsRole.Switch) { on ->
                            scope.launch {
                                runCatching {
                                    val repo = container.repositories.firms
                                    val current = repo.findSettings(session.firm.id) ?: session.settings
                                    repo.saveSettings(current.copy(managersChangeSettings = on))
                                }.onFailure { messages?.show(it.message ?: getString(Res.string.users_could_not_save)) }
                            }
                        },
                    )
                }
                item {
                    Column(Modifier.padding(horizontal = pageGutter), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        SectionHeader(stringResource(Res.string.users_what_each_role_can_do))
                        Role.entries.forEach { r -> Text(stringResource(Res.string.users_role_summary, stringResource(r.labelRes()), stringResource(r.summaryRes())), style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
    }
    if (adding || editing != null) {
        UserDialog(container, session, editing, users) { adding = false; editing = null }
    }
}

@Composable
private fun UserDialog(container: AppContainer, session: Session, existing: AppUser?, users: List<AppUser>, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    val owner = existing?.isOwner == true
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var role by remember { mutableStateOf(existing?.role ?: Role.CASHIER) }
    var active by remember { mutableStateOf(existing?.active ?: true) }
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val opened = remember { listOf(name, role, active, pin, confirm) }
    val dirty = listOf(name, role, active, pin, confirm) != opened
    val leaving = remember { mutableStateOf<(() -> Unit)?>(null) }
    fun digits(s: String) = s.filter(Char::isDigit).take(AppLockController.PIN_MAX)
    val nameTaken = users.any { it.id != existing?.id && it.name.trim().equals(name.trim(), ignoreCase = true) }
    val newPinOk = AppLockController.pinError(pin) == null && pin == confirm
    val pinOk = if (existing == null) newPinOk else pin.isEmpty() || newPinOk
    AlertDialog(
        onDismissRequest = { if (dirty) leaving.value = close else close() },
        title = { Text(if (existing == null) stringResource(Res.string.users_add_user) else stringResource(Res.string.users_edit_user, existing.name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                val someoneAlreadyHasName = stringResource(Res.string.users_someone_already_has_name)
                FormField(stringResource(Res.string.users_name), name, { name = it.filterNot(Char::isISOControl).take(60); error = null }, error = if (nameTaken) someoneAlreadyHasName else error)
                if (!owner) {
                    Column(Modifier.selectableGroup()) {
                        Role.entries.filter { it != Role.OWNER }.forEach { r ->
                            Row(
                                Modifier.fillMaxWidth().selectable(r == role, role = SemanticsRole.RadioButton) { role = r },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = r == role, onClick = null)
                                Column(Modifier.padding(start = Spacing.sm, top = Spacing.xs, bottom = Spacing.xs)) {
                                    Text(stringResource(r.labelRes()), style = MaterialTheme.typography.bodyLarge)
                                    Text(stringResource(r.summaryRes()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    val hidden = PasswordVisualTransformation()
                    FormField(
                        if (existing == null) stringResource(Res.string.users_pin) else stringResource(Res.string.users_new_pin_keep), pin, { pin = digits(it) },
                        keyboardType = KeyboardType.NumberPassword, visualTransformation = hidden,
                        supporting = stringResource(Res.string.users_pin_hint),
                    )
                    val pinsDoNotMatch = stringResource(Res.string.users_pins_do_not_match)
                    FormField(
                        stringResource(Res.string.users_repeat_pin), confirm, { confirm = digits(it) }, keyboardType = KeyboardType.NumberPassword, visualTransformation = hidden,
                        error = pinsDoNotMatch.takeIf { confirm.isNotEmpty() && confirm.length >= pin.length && confirm != pin },
                    )
                    if (existing != null) {
                        Row(
                            Modifier.fillMaxWidth().toggleable(active, role = SemanticsRole.Switch) { active = it },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(Res.string.users_active), style = MaterialTheme.typography.bodyLarge)
                                Text(stringResource(Res.string.users_active_supporting), style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(checked = active, onCheckedChange = null)
                        }
                    }
                } else {
                    Text(stringResource(Res.string.users_owner_hint), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && !nameTaken && (owner || pinOk), onClick = {
                scope.launch {
                    val now = container.now()
                    val user = AppUser(
                        id = existing?.id ?: container.newId(),
                        name = name.trim(),
                        role = if (owner) Role.OWNER else role,
                        active = owner || active,
                        pinHash = if (owner) null else if (pin.isNotEmpty()) AppLockController.hashPin(pin) else existing?.pinHash,
                        createdAt = existing?.createdAt ?: now,
                    )
                    runCatching {
                        container.repositories.users.saveUser(user)
                        val action = when {
                            existing == null -> "user.added"
                            existing.active && !user.active -> "user.deactivated"
                            !existing.active && user.active -> "user.reactivated"
                            else -> "user.updated"
                        }
                        val details = "{\"name\":\"${user.name.replace("\\", "\\\\").replace("\"", "\\\"")}\",\"role\":\"${user.role.name.lowercase()}\"}"
                        runCatching { container.repositories.audit.record(AuditEvent(container.newId(), session.firm.id, "user", user.id, action = action, detailsJson = details, createdAt = now)) }
                    }.onSuccess {
                        messages?.show(if (existing == null) getString(Res.string.users_user_added, user.name) else getString(Res.string.users_saved))
                        close()
                    }.onFailure { error = it.message ?: getString(Res.string.users_could_not_save) }
                }
            }) { Text(stringResource(Res.string.users_save)) }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(Res.string.users_cancel)) } },
    )
    AskToDiscard(dirty, leaving, close)
}
