package app.openbill.ui.reports

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import app.openbill.core.domain.model.FinancialYear
import app.openbill.core.domain.model.Voucher
import app.openbill.core.domain.model.VoucherStatus
import app.openbill.core.domain.report.ReportTable
import app.openbill.core.domain.usecase.BooksLock
import app.openbill.ui.AppContainer
import app.openbill.ui.notify.ErrorCode
import app.openbill.ui.notify.recorded
import app.openbill.ui.Session
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.components.AppSnackbarHost
import app.openbill.ui.components.AppTopBar
import app.openbill.ui.components.CenteredContent
import app.openbill.ui.components.FormField
import app.openbill.ui.components.LocalAppMessages
import app.openbill.ui.components.SectionHeader
import app.openbill.ui.components.pageGutter
import app.openbill.ui.format.Fmt
import app.openbill.ui.format.Parse
import app.openbill.ui.money.moneyTitle
import app.openbill.ui.theme.Spacing
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import app.openbill.ui.res.Res
import app.openbill.ui.res.books_activity_log
import app.openbill.ui.res.books_cancel
import app.openbill.ui.res.books_close
import app.openbill.ui.res.books_close_year_confirm
import app.openbill.ui.res.books_close_year_title
import app.openbill.ui.res.books_close_year_warning
import app.openbill.ui.res.books_closed_on
import app.openbill.ui.res.books_export_csv
import app.openbill.ui.res.books_filter_everyone
import app.openbill.ui.res.books_financial_years
import app.openbill.ui.res.books_financial_years_description
import app.openbill.ui.res.books_fy_supporting
import app.openbill.ui.res.books_lock
import app.openbill.ui.res.books_lock_books_and_close_year
import app.openbill.ui.res.books_lock_date
import app.openbill.ui.res.books_lock_removed
import app.openbill.ui.res.books_lock_up_to
import app.openbill.ui.res.books_lock_up_to_supporting
import app.openbill.ui.res.books_locked
import app.openbill.ui.res.books_locked_up_to
import app.openbill.ui.res.books_no_activity_yet
import app.openbill.ui.res.books_not_allowed
import app.openbill.ui.res.books_not_locked_by_date
import app.openbill.ui.res.books_open
import app.openbill.ui.res.books_reopen
import app.openbill.ui.res.comp_status_draft
import app.openbill.ui.res.books_unlock
import app.openbill.ui.res.books_year_closed
import app.openbill.ui.res.books_year_reopened

/** Books lock date and financial-year close/reopen. */
@Composable
fun BooksLockScreen(container: AppContainer, session: Session, onBack: () -> Unit) {
    val repos = container.repositories
    val firmId = session.firm.id
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    val books = remember { BooksLock(repos.firms, repos.vouchers, container::newId) }
    val settings by remember { repos.firms.observeSettings(firmId) }.collectAsState(initial = null)
    val years by remember { repos.firms.observeFinancialYears(firmId) }.collectAsState(initial = emptyList())
    var date by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<FinancialYear?>(null) }
    val notAllowed = stringResource(Res.string.books_not_allowed)
    val booksLockedMsg = stringResource(Res.string.books_locked)
    val lockRemovedMsg = stringResource(Res.string.books_lock_removed)
    val yearReopenedMsg = stringResource(Res.string.books_year_reopened)
    val yearClosedMsg = stringResource(Res.string.books_year_closed)

    fun run(done: String, block: suspend () -> Unit) = scope.launch {
        messages?.show(runCatching { block(); done }.getOrElse { it.message ?: notAllowed })
    }

    Scaffold(topBar = { AppTopBar(stringResource(Res.string.books_lock_books_and_close_year), onBack = onBack) }, snackbarHost = { AppSnackbarHost() }) { padding ->
        CenteredContent(Modifier.padding(padding)) {
            LazyColumn(contentPadding = PaddingValues(bottom = Spacing.xl)) {
                item {
                    Column(Modifier.padding(horizontal = pageGutter), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        SectionHeader(stringResource(Res.string.books_lock_date))
                        val lock = settings?.lockDate
                        Text(
                            lock?.let { stringResource(Res.string.books_locked_up_to, Fmt.date(it)) }
                                ?: stringResource(Res.string.books_not_locked_by_date),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        FormField(stringResource(Res.string.books_lock_up_to), date, { date = it }, placeholder = "dd-mm-yyyy", supporting = stringResource(Res.string.books_lock_up_to_supporting))
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            val parsed = Parse.date(date)
                            FilledTonalButton(enabled = parsed != null, onClick = { run(booksLockedMsg) { books.setLockDate(firmId, parsed) } }) { Text(stringResource(Res.string.books_lock)) }
                            OutlinedButton(enabled = lock != null, onClick = { run(lockRemovedMsg) { books.setLockDate(firmId, null) } }) { Text(stringResource(Res.string.books_unlock)) }
                        }
                        SectionHeader(stringResource(Res.string.books_financial_years))
                        Text(
                            stringResource(Res.string.books_financial_years_description),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(years, key = { it.id }) { fy ->
                    ListItem(
                        headlineContent = { Text(Fmt.financialYearLabel(fy.startDate.year)) },
                        supportingContent = {
                            val status = fy.closedAt?.let { stringResource(Res.string.books_closed_on, Fmt.date(it.toLocalDateTime(container.timeZone).date)) }
                                ?: stringResource(Res.string.books_open)
                            Text(stringResource(Res.string.books_fy_supporting, Fmt.date(fy.startDate), Fmt.date(fy.endDate), status))
                        },
                        trailingContent = {
                            if (fy.closedAt == null) {
                                TextButton(onClick = { confirm = fy }) { Text(stringResource(Res.string.books_close)) }
                            } else {
                                TextButton(onClick = { run(yearReopenedMsg) { books.reopenYear(fy.id) } }) { Text(stringResource(Res.string.books_reopen)) }
                            }
                        },
                    )
                }
            }
        }
    }
    confirm?.let { fy ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(Res.string.books_close_year_title, Fmt.financialYearLabel(fy.startDate.year))) },
            text = { Text(stringResource(Res.string.books_close_year_warning, Fmt.date(fy.startDate), Fmt.date(fy.endDate))) },
            confirmButton = { TextButton(onClick = { confirm = null; run(yearClosedMsg) { books.closeYear(fy.id, container.now()) } }) { Text(stringResource(Res.string.books_close_year_confirm)) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(Res.string.books_cancel)) } },
        )
    }
}

/** Tells a document apart in a list: type, number (or [draft] and the date), [party] and amount. */
internal fun documentSummary(v: Voucher, type: String, draft: String, party: String?): String = listOfNotNull(
    type,
    v.number ?: draft.takeIf { v.status == VoucherStatus.DRAFT },
    party,
    Fmt.inr(v.total).takeIf { v.total.paise != 0L },
    Fmt.date(v.date).takeIf { v.number == null },
).joinToString(" · ")

/** Today's name of the record an audit event is about (the log keeps only its id); null for documents and unknown records. */
internal suspend fun auditedName(repos: app.openbill.core.domain.repository.Repositories, type: String, id: String): String? = when (type) {
    "party" -> repos.parties.findParty(id)?.name
    "item" -> repos.catalog.findItem(id)?.name
    "category" -> repos.catalog.findCategory(id)?.name
    "unit" -> repos.catalog.findUnit(id)?.name
    "godown" -> repos.catalog.findGodown(id)?.name
    "account" -> repos.ledger.findAccountById(id)?.name
    "recurring_schedule" -> repos.recurring.findSchedule(id)?.name
    else -> null
}

/** Newest audit events with who made each, filterable by user and exportable as CSV. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun AuditLogScreen(container: AppContainer, session: Session, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    val all by remember { container.repositories.audit.observeRecent(session.firm.id, 1000) }.collectAsState(initial = emptyList())
    val users by remember { container.repositories.users.observeUsers() }.collectAsState(initial = emptyList())
    val names = users.associate { it.id to it.name }
    // No actor: written before users existed (or by the CLI), so the owner's.
    fun who(e: app.openbill.core.domain.model.AuditEvent) = names[e.actor ?: app.openbill.core.domain.model.Access.OWNER_ID] ?: e.actor ?: "Owner"
    // What the listed events' documents are, looked up as their rows come into view.
    val documents = remember { mutableStateMapOf<String, String>() }
    var filter by remember { mutableStateOf<String?>(null) }
    val events = filter?.let { id -> all.filter { (it.actor ?: app.openbill.core.domain.model.Access.OWNER_ID) == id } } ?: all
    fun at(e: app.openbill.core.domain.model.AuditEvent) = e.createdAt.toLocalDateTime(container.timeZone).let { "${Fmt.date(it.date)} ${it.time.toString().take(5)}" }
    Scaffold(
        topBar = {
            AppTopBar(stringResource(Res.string.books_activity_log), onBack = onBack) {
                IconButton(onClick = {
                    scope.launch {
                        val table = ReportTable(
                            "Activity log",
                            listOf("at", "user", "action", "entity_type", "entity_id", "voucher_id", "details").map { app.openbill.core.domain.report.ReportColumn(it, it) },
                            events.map { listOf(it.createdAt.toLocalDateTime(TimeZone.UTC).toString() + "Z", who(it), it.action, it.entityType, it.entityId, it.voucherId.orEmpty(), it.detailsJson.orEmpty()) },
                        )
                        (runCatching { container.platform.saveTextFile("activity-log.csv", table.toCsv()) }.recorded(container, ErrorCode.EXPORT_FILE).getOrElse { it.message })?.let { messages?.show(it) }
                    }
                }) { Icon(Icons.Filled.Share, contentDescription = stringResource(Res.string.books_export_csv)) }
            }
        },
        snackbarHost = { AppSnackbarHost() },
    ) { padding ->
        CenteredContent(Modifier.padding(padding)) {
            LazyColumn(contentPadding = PaddingValues(bottom = Spacing.xl)) {
                if (users.size > 1) item {
                    androidx.compose.foundation.layout.FlowRow(
                        Modifier.padding(horizontal = pageGutter),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        androidx.compose.material3.FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text(stringResource(Res.string.books_filter_everyone)) })
                        users.forEach { u ->
                            androidx.compose.material3.FilterChip(selected = filter == u.id, onClick = { filter = u.id }, label = { Text(u.name) })
                        }
                    }
                }
                if (events.isEmpty()) item { SectionHeader(stringResource(Res.string.books_no_activity_yet), Modifier.padding(horizontal = pageGutter)) }
                items(events, key = { it.id }) { e ->
                    LaunchedEffect(e.id) {
                        if (e.entityId !in documents) auditedName(container.repositories, e.entityType, e.entityId)?.let { documents[e.entityId] = it }
                        val v = e.voucherId?.takeIf { it !in documents }?.let { container.repositories.vouchers.findVoucher(it) } ?: return@LaunchedEffect
                        val party = v.partyId?.let { container.repositories.parties.findParty(it)?.name }
                        documents[v.id] = documentSummary(v, getString(moneyTitle(v.type)), getString(Res.string.comp_status_draft), party)
                    }
                    ListItem(
                        headlineContent = { Text(e.action.replace('.', ' ').replace('_', ' ').replaceFirstChar { it.uppercase() }) },
                        supportingContent = {
                            // Flat JSON details read as "name: Ravi, role: cashier"; the CSV keeps the JSON.
                            val details = e.detailsJson?.removePrefix("{")?.removeSuffix("}")?.replace("\"", "")?.replace(",", ", ")?.replace(":", ": ")?.ifBlank { null }
                            Column {
                                (documents[e.entityId] ?: e.voucherId?.let { documents[it] })?.let { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                                Text(listOfNotNull(at(e), who(e), e.entityType.replace('_', ' '), details).joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        },
                    )
                }
            }
        }
    }
}
