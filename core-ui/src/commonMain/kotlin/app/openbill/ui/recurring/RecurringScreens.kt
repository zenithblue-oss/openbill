package app.openbill.ui.recurring

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import app.openbill.ui.labelRes
import app.openbill.ui.unitRes
import app.openbill.core.domain.model.RecurrenceFrequency
import app.openbill.core.domain.model.RecurringSchedule
import app.openbill.core.domain.model.Voucher
import app.openbill.core.domain.usecase.GenerateRecurring
import app.openbill.ui.AppContainer
import app.openbill.ui.notify.ErrorCode
import app.openbill.ui.notify.recorded
import app.openbill.ui.Session
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.components.AppSnackbarHost
import app.openbill.ui.components.AppTopBar
import app.openbill.ui.components.AskToDiscard
import app.openbill.ui.components.CenteredContent
import app.openbill.ui.components.DateField
import app.openbill.ui.components.EmptyState
import app.openbill.ui.components.FormField
import app.openbill.ui.components.LocalAppMessages
import app.openbill.ui.components.SelectableChip
import app.openbill.ui.format.Fmt
import app.openbill.ui.theme.Spacing
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import app.openbill.ui.UiText
import app.openbill.ui.res.Res
import app.openbill.ui.res.val_rec_name_required
import app.openbill.ui.res.val_rec_every_range
import app.openbill.ui.res.val_rec_start_date_required
import app.openbill.ui.res.val_rec_end_date_range
import app.openbill.ui.res.val_rec_count_range
import app.openbill.ui.res.val_rec_every_days
import app.openbill.ui.res.val_rec_every_weeks
import app.openbill.ui.res.val_rec_every_months
import app.openbill.ui.res.val_rec_every_years
import app.openbill.ui.res.val_rec_desc_invoice_one
import app.openbill.ui.res.val_rec_desc_invoice_many
import app.openbill.ui.res.val_rec_desc_from
import app.openbill.ui.res.val_rec_desc_from_until
import app.openbill.ui.res.val_rec_desc_from_count
import app.openbill.ui.res.val_rec_desc_from_until_count
import app.openbill.ui.res.rec_action_copy_latest
import app.openbill.ui.res.rec_action_copy_original
import app.openbill.ui.res.rec_action_delete
import app.openbill.ui.res.rec_action_keep
import app.openbill.ui.res.rec_action_pause
import app.openbill.ui.res.rec_action_resume
import app.openbill.ui.res.rec_cancel
import app.openbill.ui.res.rec_copies_latest
import app.openbill.ui.res.rec_copies_original
import app.openbill.ui.res.rec_copy_from
import app.openbill.ui.res.rec_copy_latest
import app.openbill.ui.res.rec_copy_latest_explainer
import app.openbill.ui.res.rec_copy_original
import app.openbill.ui.res.rec_copy_original_explainer
import app.openbill.ui.res.rec_could_not_delete
import app.openbill.ui.res.rec_could_not_save_schedule
import app.openbill.ui.res.rec_could_not_update_schedule
import app.openbill.ui.res.rec_delete_confirm
import app.openbill.ui.res.rec_delete_title
import app.openbill.ui.res.rec_dialog_description
import app.openbill.ui.res.rec_empty_message
import app.openbill.ui.res.rec_empty_title
import app.openbill.ui.res.rec_end_after
import app.openbill.ui.res.rec_end_never
import app.openbill.ui.res.rec_end_on_date
import app.openbill.ui.res.rec_ends
import app.openbill.ui.res.rec_every
import app.openbill.ui.res.rec_first_invoice_date
import app.openbill.ui.res.rec_frequency_unit_s
import app.openbill.ui.res.rec_last_invoice_date
import app.openbill.ui.res.rec_missed_dates_explainer
import app.openbill.ui.res.rec_monthly_invoice
import app.openbill.ui.res.rec_msg_copies_latest
import app.openbill.ui.res.rec_msg_copies_original
import app.openbill.ui.res.rec_msg_paused
import app.openbill.ui.res.rec_msg_resumed
import app.openbill.ui.res.rec_name
import app.openbill.ui.res.rec_number_of_invoices
import app.openbill.ui.res.rec_open_invoice_it_copies
import app.openbill.ui.res.rec_post_auto_supporting
import app.openbill.ui.res.rec_post_automatically
import app.openbill.ui.res.rec_post_manual_supporting
import app.openbill.ui.res.rec_repeat_invoice_title
import app.openbill.ui.res.rec_repeats
import app.openbill.ui.res.rec_save_schedule
import app.openbill.ui.res.rec_schedule_deleted
import app.openbill.ui.res.rec_status_drafts
import app.openbill.ui.res.rec_status_finished
import app.openbill.ui.res.rec_status_line
import app.openbill.ui.res.rec_status_next
import app.openbill.ui.res.rec_status_paused
import app.openbill.ui.res.rec_status_posted
import app.openbill.ui.res.rec_this_draft
import app.openbill.ui.res.rec_title
import app.openbill.ui.res.rec_update_success_with_invoices

/** Makes every invoice the firm's schedules owe up to today; safe to call any number of times. Ask `SyncManager.makesRecurring` first: with sync on, one device makes them. */
suspend fun generateRecurring(container: AppContainer, session: Session): Int =
    GenerateRecurring(container.repositories.recurring, container.repositories.vouchers) { id, at -> runCatching { container.postVoucher(id, at) }.recorded(container, ErrorCode.POST_DOCUMENT).getOrThrow() }
        .invoke(session.firm.id, container.today(), container.now(), container::newId) { session.financialYearFor(it)?.id }

/** [generateRecurring] after a change on a screen, if this device makes them; out of reach of the server, it is left to the hourly run. */
private suspend fun generateIfMine(container: AppContainer, session: Session): Int {
    val sync = container.sync
    val mine = sync == null || withTimeoutOrNull(10_000) { sync.makesRecurring() } == true
    return if (mine) generateRecurring(container, session) else 0
}

/** "Monthly from 1 Jan 2026 until 31 Dec 2026", "Every 2 weeks from ..., 6 invoices". */
fun RecurringSchedule.describe(): UiText {
    val freqText = if (interval == 1) {
        UiText(frequency.labelRes())
    } else {
        when (frequency) {
            RecurrenceFrequency.DAILY -> UiText(Res.string.val_rec_every_days, interval)
            RecurrenceFrequency.WEEKLY -> UiText(Res.string.val_rec_every_weeks, interval)
            RecurrenceFrequency.MONTHLY -> UiText(Res.string.val_rec_every_months, interval)
            RecurrenceFrequency.YEARLY -> UiText(Res.string.val_rec_every_years, interval)
        }
    }
    val countText = maxCount?.let {
        if (it == 1) UiText(Res.string.val_rec_desc_invoice_one) else UiText(Res.string.val_rec_desc_invoice_many, it)
    }
    return when {
        endDate != null && countText != null -> UiText(Res.string.val_rec_desc_from_until_count, freqText, Fmt.date(startDate), Fmt.date(endDate!!), countText)
        endDate != null -> UiText(Res.string.val_rec_desc_from_until, freqText, Fmt.date(startDate), Fmt.date(endDate!!))
        countText != null -> UiText(Res.string.val_rec_desc_from_count, freqText, Fmt.date(startDate), countText)
        else -> UiText(Res.string.val_rec_desc_from, freqText, Fmt.date(startDate))
    }
}

internal enum class EndKind(val labelRes: StringResource) {
    NEVER(Res.string.rec_end_never),
    ON_DATE(Res.string.rec_end_on_date),
    AFTER(Res.string.rec_end_after),
}

/** Inputs of the schedule form, checked by [validate]. */
internal data class ScheduleForm(
    val name: String,
    val frequency: RecurrenceFrequency = RecurrenceFrequency.MONTHLY,
    val every: String = "1",
    val start: LocalDate?,
    val end: LocalDate? = null,
    val count: String = "",
    val autoPost: Boolean = false,
    val copyLatest: Boolean = false,
) {
    fun validate(endKind: EndKind): Map<String, UiText> = buildMap {
        if (name.isBlank()) put("name", UiText(Res.string.val_rec_name_required))
        if (every.toIntOrNull()?.takeIf { it in 1..999 } == null) put("every", UiText(Res.string.val_rec_every_range))
        if (start == null) put("start", UiText(Res.string.val_rec_start_date_required))
        if (endKind == EndKind.ON_DATE && (end == null || (start != null && end < start))) put("end", UiText(Res.string.val_rec_end_date_range))
        if (endKind == EndKind.AFTER && count.toIntOrNull()?.takeIf { it in 1..9_999 } == null) put("count", UiText(Res.string.val_rec_count_range))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecurringScheduleDialog(
    container: AppContainer,
    session: Session,
    template: Voucher,
    partyName: String?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val defaultNameSuffix = stringResource(Res.string.rec_monthly_invoice)
    var form by remember { mutableStateOf(ScheduleForm(name = listOfNotNull(partyName, defaultNameSuffix).joinToString(" "), start = container.today())) }
    var endKind by remember { mutableStateOf(EndKind.NEVER) }
    var errors by remember { mutableStateOf(emptyMap<String, UiText>()) }
    var saving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val opened = remember { form }
    val dirty = !saving && (form != opened || endKind != EndKind.NEVER)
    val leaving = remember { mutableStateOf<(() -> Unit)?>(null) }
    val defaultSaveFailure = stringResource(Res.string.rec_could_not_save_schedule)
    AlertDialog(
        onDismissRequest = { if (dirty) leaving.value = onDismiss else if (!saving) onDismiss() },
        title = { Text(stringResource(Res.string.rec_repeat_invoice_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(stringResource(Res.string.rec_dialog_description, template.number ?: stringResource(Res.string.rec_this_draft)), style = MaterialTheme.typography.bodyMedium)
                FormField(stringResource(Res.string.rec_name), form.name, { form = form.copy(name = it.take(60)) }, error = errors["name"]?.text())
                Text(stringResource(Res.string.rec_repeats), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    RecurrenceFrequency.entries.forEach { f -> SelectableChip(stringResource(f.labelRes()), form.frequency == f, { form = form.copy(frequency = f) }) }
                }
                FormField(
                    stringResource(Res.string.rec_every), form.every, { form = form.copy(every = it.filter(Char::isDigit).take(3)) },
                    error = errors["every"]?.text(), keyboardType = KeyboardType.Number, suffix = stringResource(Res.string.rec_frequency_unit_s, stringResource(form.frequency.unitRes())),
                )
                DateField(stringResource(Res.string.rec_first_invoice_date), form.start, { form = form.copy(start = it) }, error = errors["start"]?.text())
                Text(stringResource(Res.string.rec_ends), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    EndKind.entries.forEach { k -> SelectableChip(stringResource(k.labelRes), endKind == k, { endKind = k }) }
                }
                when (endKind) {
                    EndKind.ON_DATE -> DateField(stringResource(Res.string.rec_last_invoice_date), form.end, { form = form.copy(end = it) }, error = errors["end"]?.text())
                    EndKind.AFTER -> FormField(stringResource(Res.string.rec_number_of_invoices), form.count, { form = form.copy(count = it.filter(Char::isDigit).take(4)) }, error = errors["count"]?.text(), keyboardType = KeyboardType.Number)
                    EndKind.NEVER -> {}
                }
                ListItem(
                    headlineContent = { Text(stringResource(Res.string.rec_post_automatically)) },
                    supportingContent = { Text(if (form.autoPost) stringResource(Res.string.rec_post_auto_supporting) else stringResource(Res.string.rec_post_manual_supporting)) },
                    trailingContent = { Switch(checked = form.autoPost, onCheckedChange = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.toggleable(value = form.autoPost, role = Role.Switch) { form = form.copy(autoPost = it) },
                )
                Text(stringResource(Res.string.rec_copy_from), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    SelectableChip(stringResource(Res.string.rec_copy_original), !form.copyLatest, { form = form.copy(copyLatest = false) })
                    SelectableChip(stringResource(Res.string.rec_copy_latest), form.copyLatest, { form = form.copy(copyLatest = true) })
                }
                Text(
                    if (form.copyLatest) stringResource(Res.string.rec_copy_latest_explainer)
                    else stringResource(Res.string.rec_copy_original_explainer, template.number ?: stringResource(Res.string.rec_this_draft)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(Res.string.rec_missed_dates_explainer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                val e = form.validate(endKind)
                errors = e
                if (e.isNotEmpty()) return@TextButton
                saving = true
                scope.launch {
                    runCatching {
                        val now = container.now()
                        container.repositories.recurring.saveSchedule(
                            RecurringSchedule(
                                id = container.newId(), firmId = session.firm.id, templateVoucherId = template.id, name = form.name.trim(),
                                frequency = form.frequency, interval = form.every.toInt(), startDate = form.start!!,
                                endDate = form.end.takeIf { endKind == EndKind.ON_DATE }, maxCount = form.count.toIntOrNull().takeIf { endKind == EndKind.AFTER },
                                autoPost = form.autoPost, createdAt = now, updatedAt = now, copyLatest = form.copyLatest,
                            ),
                        )
                        generateIfMine(container, session)
                    }.onSuccess { onSaved() }.onFailure { failure = it.message ?: defaultSaveFailure }
                    saving = false
                }
            }) { Text(stringResource(Res.string.rec_save_schedule)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text(stringResource(Res.string.rec_cancel)) } },
    )
    AskToDiscard(dirty, leaving, onDismiss)
}

@Composable
fun RecurringListScreen(container: AppContainer, session: Session, onBack: () -> Unit, onOpenInvoice: (String) -> Unit) {
    val repos = container.repositories
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    val schedules by remember { repos.recurring.observeSchedules(session.firm.id) }.collectAsState(initial = null)
    var deleting by remember { mutableStateOf<RecurringSchedule?>(null) }
    fun update(s: RecurringSchedule, message: String) {
        scope.launch {
            runCatching {
                repos.recurring.saveSchedule(s)
                generateIfMine(container, session)
            }.onSuccess { made -> messages?.show(if (made > 0) getString(Res.string.rec_update_success_with_invoices, message, made) else message) }
                .onFailure { messages?.show(it.message ?: getString(Res.string.rec_could_not_update_schedule)) }
        }
    }
    Scaffold(topBar = { AppTopBar(stringResource(Res.string.rec_title), onBack = onBack) }, snackbarHost = { AppSnackbarHost() }) { padding ->
        CenteredContent(Modifier.padding(padding)) {
            val list = schedules
            if (list != null && list.isEmpty()) {
                EmptyState(
                    Icons.Filled.DateRange,
                    stringResource(Res.string.rec_empty_title),
                    stringResource(Res.string.rec_empty_message),
                )
            }
            LazyColumn {
                items(list.orEmpty(), key = { it.id }) { s ->
                    val status = when {
                        s.finished -> stringResource(Res.string.rec_status_finished)
                        s.paused -> stringResource(Res.string.rec_status_paused)
                        else -> stringResource(Res.string.rec_status_next, Fmt.date(s.nextDate!!))
                    }
                    ListItem(
                        headlineContent = { Text(s.name) },
                        supportingContent = {
                            Column {
                                Text(s.describe().text())
                                Text(stringResource(Res.string.rec_status_line, status, s.generatedCount, if (s.autoPost) stringResource(Res.string.rec_status_posted) else stringResource(Res.string.rec_status_drafts)))
                                Text(stringResource(if (s.copyLatest) Res.string.rec_copies_latest else Res.string.rec_copies_original))
                                s.lastError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            }
                        },
                        trailingContent = {
                            Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                                if (!s.finished) {
                                    val msgResumed = stringResource(Res.string.rec_msg_resumed)
                                    val msgPaused = stringResource(Res.string.rec_msg_paused)
                                    TextButton(onClick = {
                                        val now = container.now()
                                        if (s.paused) update(GenerateRecurring.resumed(s, container.today(), now), msgResumed)
                                        else update(s.copy(paused = true, updatedAt = now), msgPaused)
                                    }) { Text(if (s.paused) stringResource(Res.string.rec_action_resume) else stringResource(Res.string.rec_action_pause)) }
                                    val msgCopiesOriginal = stringResource(Res.string.rec_msg_copies_original)
                                    val msgCopiesLatest = stringResource(Res.string.rec_msg_copies_latest)
                                    TextButton(onClick = {
                                        update(s.copy(copyLatest = !s.copyLatest, updatedAt = container.now()), if (s.copyLatest) msgCopiesOriginal else msgCopiesLatest)
                                    }) { Text(if (s.copyLatest) stringResource(Res.string.rec_action_copy_original) else stringResource(Res.string.rec_action_copy_latest)) }
                                }
                                TextButton(onClick = { deleting = s }) { Text(stringResource(Res.string.rec_action_delete), color = MaterialTheme.colorScheme.error) }
                            }
                        },
                        modifier = Modifier.clickable(onClickLabel = stringResource(Res.string.rec_open_invoice_it_copies)) { onOpenInvoice(s.templateVoucherId) },
                    )
                }
            }
        }
    }
    deleting?.let { s ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(Res.string.rec_delete_title, s.name)) },
            text = { Text(stringResource(Res.string.rec_delete_confirm, s.generatedCount)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch {
                        runCatching { repos.recurring.deleteSchedule(s.id) }
                            .onSuccess { messages?.show(getString(Res.string.rec_schedule_deleted)) }
                            .onFailure { messages?.show(it.message ?: getString(Res.string.rec_could_not_delete)) }
                    }
                }) { Text(stringResource(Res.string.rec_action_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(Res.string.rec_action_keep)) } },
        )
    }
}
