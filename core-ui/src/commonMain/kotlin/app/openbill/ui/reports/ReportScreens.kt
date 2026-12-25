package app.openbill.ui.reports

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.openbill.core.domain.report.Gstr1
import app.openbill.ui.labelRes
import app.openbill.ui.titleRes
import app.openbill.core.domain.report.PeriodPreset
import app.openbill.core.domain.report.ReportGroup
import app.openbill.core.domain.report.ReportKind
import app.openbill.core.domain.report.ReportPeriod
import app.openbill.core.domain.report.ReportTable
import app.openbill.core.domain.report.Reports
import app.openbill.core.domain.report.RegisterFilter
import app.openbill.core.domain.report.RegisterPager
import app.openbill.core.domain.report.registerPager
import app.openbill.core.domain.report.registerTotals
import app.openbill.core.domain.report.writeRegisterCsv
import app.openbill.core.domain.report.writeTallyXml
import app.openbill.core.domain.report.loadReportData
import app.openbill.core.domain.report.ReportPack
import app.openbill.core.domain.report.caPack
import app.openbill.core.domain.report.reportFiles
import app.openbill.core.domain.report.zipBytes
import app.openbill.core.domain.model.Access
import app.openbill.core.domain.model.Party
import app.openbill.core.domain.model.Permission
import app.openbill.ui.invoice.SALE_TYPES
import app.openbill.ui.invoice.StatusFilter
import app.openbill.ui.invoice.saleTypeLabel
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import app.openbill.ui.AppContainer
import app.openbill.ui.notify.ErrorCode
import app.openbill.ui.notify.recorded
import app.openbill.ui.Session
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.components.AppSnackbarHost
import app.openbill.ui.components.AppTopBar
import app.openbill.ui.components.CenteredContent
import app.openbill.ui.components.FormField
import app.openbill.core.model.OnProgress
import app.openbill.core.model.Progress
import app.openbill.ui.components.ProgressOverlay
import app.openbill.ui.components.LocalAppLocked
import app.openbill.ui.components.LocalAppMessages
import app.openbill.ui.components.SectionHeader
import app.openbill.ui.components.SelectableChip
import app.openbill.ui.components.pageGutter
import app.openbill.ui.format.Fmt
import app.openbill.ui.format.Parse
import app.openbill.ui.pdf.PdfAction
import app.openbill.ui.theme.Spacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import app.openbill.ui.res.Res
import app.openbill.ui.res.rep_all_parties
import app.openbill.ui.res.rep_apply_range
import app.openbill.ui.res.rep_audit_log
import app.openbill.ui.res.rep_books
import app.openbill.ui.res.rep_ca_pack
import app.openbill.ui.res.rep_ca_pack_description
import app.openbill.ui.res.rep_ca_pack_dialog_hint
import app.openbill.ui.res.rep_cancel
import app.openbill.ui.res.rep_choose_a_party
import app.openbill.ui.res.rep_choose_reports
import app.openbill.ui.res.rep_could_not_run_report
import app.openbill.ui.res.rep_custom
import app.openbill.ui.res.rep_download_zip
import app.openbill.ui.res.rep_email
import app.openbill.ui.res.rep_email_csv
import app.openbill.ui.res.rep_every_post_cancel_restore_lock
import app.openbill.ui.res.rep_export
import app.openbill.ui.res.rep_export_cancelled
import app.openbill.ui.res.rep_export_csv
import app.openbill.ui.res.rep_export_failed
import app.openbill.ui.res.rep_export_json
import app.openbill.ui.res.rep_exporting
import app.openbill.ui.res.rep_exports_accountant
import app.openbill.ui.res.rep_from
import app.openbill.ui.res.rep_gstr1_json
import app.openbill.ui.res.rep_gstr1_start_date_hint
import app.openbill.ui.res.rep_hint_batch_expiry
import app.openbill.ui.res.rep_hint_cash_bank_book
import app.openbill.ui.res.rep_hint_day_book
import app.openbill.ui.res.rep_hint_day_book_by_user
import app.openbill.ui.res.rep_hint_day_summary
import app.openbill.ui.res.rep_hint_expenses
import app.openbill.ui.res.rep_hint_gstr1
import app.openbill.ui.res.rep_hint_gstr2
import app.openbill.ui.res.rep_hint_gstr3b
import app.openbill.ui.res.rep_hint_hsn_summary
import app.openbill.ui.res.rep_hint_item_profit
import app.openbill.ui.res.rep_hint_low_stock
import app.openbill.ui.res.rep_hint_outstanding
import app.openbill.ui.res.rep_hint_party_statement
import app.openbill.ui.res.rep_hint_profit_loss
import app.openbill.ui.res.rep_hint_purchase_register
import app.openbill.ui.res.rep_hint_sales_by_user
import app.openbill.ui.res.rep_hint_sales_register
import app.openbill.ui.res.rep_hint_stock_summary
import app.openbill.ui.res.rep_lock_books_and_close_year
import app.openbill.ui.res.rep_nothing_in_this_period
import app.openbill.ui.res.rep_pdf_action
import app.openbill.ui.res.rep_preparing
import app.openbill.ui.res.rep_reports
import app.openbill.ui.res.rep_several_reports
import app.openbill.ui.res.rep_several_reports_description
import app.openbill.ui.res.rep_share
import app.openbill.ui.res.rep_share_csv
import app.openbill.ui.res.rep_stop_changes_to_filed_periods
import app.openbill.ui.res.rep_tally_xml
import app.openbill.ui.res.rep_to

private fun periodLabel(p: ReportPeriod) = "${Fmt.date(p.from)} to ${Fmt.date(p.to)}"

/** Preset chips plus a custom from/to range. */
@Composable
fun PeriodPicker(period: ReportPeriod, today: kotlinx.datetime.LocalDate, startMonth: Int, presets: List<PeriodPreset> = PeriodPreset.REPORTS, onChange: (ReportPeriod) -> Unit) {
    var custom by remember { mutableStateOf(presets.none { it.resolve(today, startMonth) == period }) }
    var from by remember(period) { mutableStateOf(Fmt.date(period.from)) }
    var to by remember(period) { mutableStateOf(Fmt.date(period.to)) }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        presets.forEach { p ->
            val r = p.resolve(today, startMonth)
            SelectableChip(stringResource(p.labelRes()), !custom && r == period, { custom = false; onChange(r) })
        }
        SelectableChip(stringResource(Res.string.rep_custom), custom, { custom = true })
    }
    if (custom) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            FormField(stringResource(Res.string.rep_from), from, { from = it }, Modifier.weight(1f), placeholder = "dd-mm-yyyy")
            FormField(stringResource(Res.string.rep_to), to, { to = it }, Modifier.weight(1f), placeholder = "dd-mm-yyyy")
        }
        val f = Parse.date(from)
        val t = Parse.date(to)
        TextButton(enabled = f != null && t != null && f <= t, onClick = { onChange(ReportPeriod(f!!, t!!)) }) { Text(stringResource(Res.string.rep_apply_range)) }
    }
}

/** Reports hub (reached from Money and More): period, reports by group, compliance exports. */
@Composable
fun ReportsScreen(
    container: AppContainer,
    session: Session,
    onBack: () -> Unit,
    onOpen: (ReportKind, ReportPeriod, String?) -> Unit,
    onAudit: () -> Unit,
    onBooks: () -> Unit,
) {
    val repos = container.repositories
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    val startMonth = session.settings.financialYearStartMonth
    var period by remember { mutableStateOf(PeriodPreset.THIS_MONTH.resolve(container.today(), startMonth)) }
    var pickParty by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Progress?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val parties by remember { repos.parties.observeParties(session.firm.id) }.collectAsState(initial = emptyList())
    val canExport = Access.can(Permission.EXPORT)
    var bundle by remember { mutableStateOf<BundleChoice?>(null) }
    var selected by remember { mutableStateOf(setOf(ReportKind.SALES_REGISTER, ReportKind.PURCHASE_REGISTER, ReportKind.DAY_SUMMARY)) }

    val exportCancelled = stringResource(Res.string.rep_export_cancelled)
    val exportFailed = stringResource(Res.string.rep_export_failed)

    fun export(block: suspend (OnProgress) -> String?) {
        busy = true
        progress = null
        job = scope.launch {
            val msg = runCatching { block { progress = it } }.recorded(container, ErrorCode.EXPORT_FILE)
                .getOrElse { if (it is CancellationException) exportCancelled else it.message ?: exportFailed }
            busy = false
            job = null
            msg?.let { messages?.show(it) }
        }
    }

    Scaffold(topBar = { AppTopBar(stringResource(Res.string.rep_reports), onBack = onBack) }, snackbarHost = { AppSnackbarHost() }) { padding ->
      Box {
        CenteredContent(Modifier.padding(padding)) {
            LazyColumn(contentPadding = PaddingValues(bottom = Spacing.xl)) {
                item(key = "period") {
                    Column(Modifier.padding(horizontal = pageGutter, vertical = Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        PeriodPicker(period, container.today(), startMonth) { period = it }
                        Text(periodLabel(period), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                ReportGroup.entries.forEach { group ->
                    item(key = "h-" + group.name) { SectionHeader(stringResource(group.labelRes()), Modifier.padding(horizontal = pageGutter)) }
                    items(ReportKind.entries.filter { it.group == group }, key = { it.key }) { kind ->
                        ListItem(
                            headlineContent = { Text(stringResource(kind.titleRes())) },
                            supportingContent = { REPORT_HINTS[kind]?.let { Text(stringResource(it)) } },
                            modifier = Modifier.clickable { if (kind.needsParty) pickParty = true else onOpen(kind, period, null) },
                        )
                    }
                }
                item(key = "exports") {
                    SectionHeader(stringResource(Res.string.rep_exports_accountant), Modifier.padding(horizontal = pageGutter))
                    Column(Modifier.padding(horizontal = pageGutter), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            FilledTonalButton(enabled = !busy, onClick = {
                                export { onProgress ->
                                    val month = ReportPeriod.monthOf(period.from)
                                    val g = withContext(Dispatchers.Default) { Gstr1.build(repos.loadReportData(session.firm.id, month, ReportKind.GSTR1, onProgress = onProgress)) }
                                    container.platform.saveTextFile("GSTR1-${session.firm.gstin.orEmpty()}-${month.returnPeriod}.json", g.toJson())
                                }
                            }) { Text(stringResource(Res.string.rep_gstr1_json)) }
                            FilledTonalButton(enabled = !busy, onClick = {
                                export { onProgress ->
                                    val xml = withContext(Dispatchers.Default) { buildString { repos.writeTallyXml(session.firm.id, period, this, onProgress) } }
                                    container.platform.saveTextFile("Tally-${period.from}-${period.to}.xml", xml)
                                }
                            }) { Text(stringResource(Res.string.rep_tally_xml)) }
                        }
                        Text(
                            stringResource(Res.string.rep_gstr1_start_date_hint, Fmt.date(period.from)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (canExport) {
                        ListItem(
                            headlineContent = { Text(stringResource(Res.string.rep_ca_pack)) },
                            supportingContent = { Text(stringResource(Res.string.rep_ca_pack_description)) },
                            modifier = Modifier.clickable(enabled = !busy, role = Role.Button) { bundle = BundleChoice.CA_PACK },
                        )
                        ListItem(
                            headlineContent = { Text(stringResource(Res.string.rep_several_reports)) },
                            supportingContent = { Text(stringResource(Res.string.rep_several_reports_description)) },
                            modifier = Modifier.clickable(enabled = !busy, role = Role.Button) { bundle = BundleChoice.SELECTED },
                        )
                    }
                }
                item(key = "admin") {
                    SectionHeader(stringResource(Res.string.rep_books), Modifier.padding(horizontal = pageGutter))
                    ListItem(headlineContent = { Text(stringResource(Res.string.rep_lock_books_and_close_year)) }, supportingContent = { Text(stringResource(Res.string.rep_stop_changes_to_filed_periods)) }, modifier = Modifier.clickable(onClick = onBooks))
                    ListItem(headlineContent = { Text(stringResource(Res.string.rep_audit_log)) }, supportingContent = { Text(stringResource(Res.string.rep_every_post_cancel_restore_lock)) }, modifier = Modifier.clickable(onClick = onAudit))
                }
            }
        }
        if (busy) ProgressOverlay(progress, stringResource(Res.string.rep_exporting), Modifier.padding(padding), onCancel = { job?.cancel() })
      }
    }
    bundle?.let { choice ->
        val ca = choice == BundleChoice.CA_PACK
        fun deliver(action: BundleAction) {
            bundle = null
            export { onProgress ->
                val files = withContext(Dispatchers.Default) {
                    if (ca) repos.caPack(session.firm.id, period, onProgress, container.today())
                    else repos.reportFiles(session.firm.id, period, ReportPack.BUNDLE_KINDS.filter { it in selected }, onProgress, container.today())
                }
                val name = (if (ca) "CA-pack" else "Reports") + "-${period.from}-${period.to}"
                val zip = withContext(Dispatchers.Default) { files.zipBytes() }
                when {
                    action == BundleAction.ZIP -> container.platform.saveFile("$name.zip", zip)
                    // The CA pack travels as its ZIP; a few chosen reports as separate CSV files.
                    ca -> container.platform.shareFiles(name, listOf("$name.zip" to zip), email = action == BundleAction.EMAIL)
                    else -> container.platform.shareFiles(name, files.map { it.name to it.bytes }, email = action == BundleAction.EMAIL)
                }
            }
        }
        AlertDialog(
            onDismissRequest = { bundle = null },
            title = { Text(stringResource(if (ca) Res.string.rep_ca_pack else Res.string.rep_choose_reports)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(periodLabel(period), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (ca) {
                        Text(stringResource(Res.string.rep_ca_pack_dialog_hint))
                    } else {
                        ReportPack.BUNDLE_KINDS.forEach { kind ->
                            val on = kind in selected
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .toggleable(on, role = Role.Checkbox) { selected = if (it) selected + kind else selected - kind },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = on, onCheckedChange = null)
                                Text(stringResource(kind.titleRes()), Modifier.padding(start = Spacing.sm))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Row {
                    BundleAction.entries.forEach { a -> TextButton(enabled = ca || selected.isNotEmpty(), onClick = { deliver(a) }) { Text(stringResource(a.labelRes)) } }
                }
            },
            dismissButton = { TextButton(onClick = { bundle = null }) { Text(stringResource(Res.string.rep_cancel)) } },
        )
    }
    if (pickParty) {
        PartyPickerDialog(parties, onDismiss = { pickParty = false }) { p -> pickParty = false; p?.let { onOpen(ReportKind.PARTY_STATEMENT, period, it.id) } }
    }
}

/** [offerAll] adds "All parties" on top, picked as null. */
@Composable
private fun PartyPickerDialog(parties: List<Party>, onDismiss: () -> Unit, offerAll: Boolean = false, onPick: (Party?) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.rep_choose_a_party)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                if (offerAll) item(key = "all") { ListItem(headlineContent = { Text(stringResource(Res.string.rep_all_parties)) }, modifier = Modifier.clickable { onPick(null) }) }
                items(parties.sortedBy { it.name.lowercase() }, key = { it.id }) { p ->
                    ListItem(headlineContent = { Text(p.name) }, modifier = Modifier.clickable { onPick(p) })
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.rep_cancel)) } },
    )
}

private enum class BundleChoice { CA_PACK, SELECTED }

private enum class BundleAction(val labelRes: StringResource) { ZIP(Res.string.rep_download_zip), SHARE(Res.string.rep_share), EMAIL(Res.string.rep_email) }

private val REPORT_HINTS: Map<ReportKind, StringResource> = mapOf(
    ReportKind.DAY_SUMMARY to Res.string.rep_hint_day_summary,
    ReportKind.BATCH_EXPIRY to Res.string.rep_hint_batch_expiry,
    ReportKind.GSTR2 to Res.string.rep_hint_gstr2,
    ReportKind.SALES_REGISTER to Res.string.rep_hint_sales_register,
    ReportKind.PURCHASE_REGISTER to Res.string.rep_hint_purchase_register,
    ReportKind.DAY_BOOK to Res.string.rep_hint_day_book,
    ReportKind.SALES_BY_USER to Res.string.rep_hint_sales_by_user,
    ReportKind.DAY_BOOK_BY_USER to Res.string.rep_hint_day_book_by_user,
    ReportKind.CASH_BANK_BOOK to Res.string.rep_hint_cash_bank_book,
    ReportKind.EXPENSES to Res.string.rep_hint_expenses,
    ReportKind.OUTSTANDING to Res.string.rep_hint_outstanding,
    ReportKind.PARTY_STATEMENT to Res.string.rep_hint_party_statement,
    ReportKind.STOCK_SUMMARY to Res.string.rep_hint_stock_summary,
    ReportKind.LOW_STOCK to Res.string.rep_hint_low_stock,
    ReportKind.ITEM_PROFIT to Res.string.rep_hint_item_profit,
    ReportKind.PROFIT_LOSS to Res.string.rep_hint_profit_loss,
    ReportKind.GSTR1 to Res.string.rep_hint_gstr1,
    ReportKind.GSTR3B to Res.string.rep_hint_gstr3b,
    ReportKind.HSN_SUMMARY to Res.string.rep_hint_hsn_summary,
)

/** One report as a scrollable table with CSV, JSON and PDF export. */
@Composable
fun ReportScreen(
    container: AppContainer,
    session: Session,
    kind: ReportKind,
    initial: ReportPeriod,
    partyId: String?,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    var period by remember { mutableStateOf(initial) }
    var menu by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Progress?>(null) }
    // Registers page their rows (one week of vouchers at a time) instead of holding the whole period.
    val paged = kind == ReportKind.SALES_REGISTER || kind == ReportKind.PURCHASE_REGISTER
    // The sales register's own filters: party, status and type. Every read and export below takes them.
    var party by remember { mutableStateOf<Party?>(null) }
    var filter by remember { mutableStateOf(RegisterFilter()) }
    var pickParty by remember { mutableStateOf(false) }
    var pager by remember(period, partyId, filter) { mutableStateOf<RegisterPager?>(null) }
    var pageRows by remember(period, partyId, filter) { mutableStateOf<List<List<String>>>(emptyList()) }
    var pageTotals by remember(period, partyId, filter) { mutableStateOf<List<String>?>(null) }
    var loadingMore by remember(period, partyId, filter) { mutableStateOf(false) }
    val result by produceState<Result<ReportTable>?>(null, period, partyId, filter) {
        value = null
        progress = null
        // Off the main thread; leaving the screen (Cancel) cancels the coroutine.
        value = withContext(Dispatchers.Default) {
            runCatching {
                if (paged) {
                    val p = container.repositories.registerPager(session.firm.id, period, kind == ReportKind.SALES_REGISTER, filter)
                    pageRows = p.next()
                    pager = p
                    ReportTable(p.title, p.columns, emptyList())
                } else {
                    Reports.run(kind, container.repositories.loadReportData(session.firm.id, period, kind, container.today()) { progress = it }, partyId)
                }
            }
        }
        // After the first page is on screen: the totals row, from one streamed pass over the period.
        if (paged) pageTotals = withContext(Dispatchers.Default) { runCatching { container.repositories.registerTotals(session.firm.id, period, kind == ReportKind.SALES_REGISTER, filter) }.getOrNull() }
    }
    val table = result?.getOrNull()?.let { if (paged) it.copy(rows = pageRows, totals = pageTotals.takeIf { _ -> pager?.exhausted == true }) else it }
    val stem = "${kind.key}-${period.from}-${period.to}" + if (filter == RegisterFilter()) "" else "-filtered"

    fun loadMore() {
        val p = pager ?: return
        if (loadingMore || p.exhausted) return
        loadingMore = true
        scope.launch {
            pageRows = pageRows + withContext(Dispatchers.Default) { p.next() }
            loadingMore = false
        }
    }
    // Exports of a register read the whole period again rather than the loaded page.
    suspend fun fullTable(t: ReportTable) =
        if (paged) withContext(Dispatchers.Default) { Reports.register(container.repositories.loadReportData(session.firm.id, period, kind, today = container.today()), kind == ReportKind.SALES_REGISTER, filter) } else t

    val exportFailed = stringResource(Res.string.rep_export_failed)

    fun act(block: suspend (ReportTable) -> String?) {
        val t = table ?: return
        scope.launch { (runCatching { block(fullTable(t)) }.recorded(container, ErrorCode.EXPORT_FILE).getOrElse { it.message ?: exportFailed })?.let { messages?.show(it) } }
    }
    // A register's CSV is streamed from the database rather than built from the whole period in memory.
    fun csvAct(block: suspend (title: String, csv: String) -> String?) {
        val t = table ?: return
        scope.launch {
            (runCatching {
                val text = if (paged) withContext(Dispatchers.Default) { buildString { container.repositories.writeRegisterCsv(session.firm.id, period, kind == ReportKind.SALES_REGISTER, this, filter = filter) } }
                else t.toCsv()
                block(t.title, text)
            }.recorded(container, ErrorCode.EXPORT_FILE).getOrElse { it.message ?: exportFailed })?.let { messages?.show(it) }
        }
    }
    fun pdf(action: PdfAction) = act { t ->
        container.platform.pdfAction(stem, ReportPdf.layout(t, session.firm.name, periodLabel(period), container.platform.pdfFontMetrics), action)
    }

    Scaffold(
        topBar = {
            AppTopBar(table?.title ?: stringResource(kind.titleRes()), onBack = onBack) {
                IconButton(onClick = { menu = true }, enabled = table != null) { Icon(Icons.Filled.MoreVert, contentDescription = stringResource(Res.string.rep_export)) }
                DropdownMenu(expanded = menu && !LocalAppLocked.current, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(Res.string.rep_export_csv)) }, onClick = { menu = false; csvAct { _, csv -> container.platform.saveTextFile("$stem.csv", csv) } })
                    DropdownMenuItem(text = { Text(stringResource(Res.string.rep_share_csv)) }, onClick = { menu = false; csvAct { title, csv -> container.platform.shareFiles(title, listOf("$stem.csv" to csv.encodeToByteArray())) } })
                    DropdownMenuItem(text = { Text(stringResource(Res.string.rep_email_csv)) }, onClick = { menu = false; csvAct { title, csv -> container.platform.shareFiles(title, listOf("$stem.csv" to csv.encodeToByteArray()), email = true) } })
                    DropdownMenuItem(text = { Text(stringResource(Res.string.rep_export_json)) }, onClick = {
                        menu = false
                        act { container.platform.saveTextFile("$stem.json", it.toJson(mapOf("from" to period.from.toString(), "to" to period.to.toString()))) }
                    })
                    PdfAction.entries.forEach { a -> DropdownMenuItem(text = { Text(stringResource(Res.string.rep_pdf_action, stringResource(a.labelRes()))) }, onClick = { menu = false; pdf(a) }) }
                }
            }
        },
        snackbarHost = { AppSnackbarHost() },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Column(Modifier.padding(horizontal = pageGutter, vertical = Spacing.xs)) {
                PeriodPicker(period, container.today(), session.settings.financialYearStartMonth) { period = it }
                if (kind == ReportKind.SALES_REGISTER) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    SelectableChip(party?.name ?: stringResource(Res.string.rep_all_parties), party != null, { pickParty = true })
                    StatusFilter.entries.forEach { f -> f.status?.let { s -> SelectableChip(stringResource(f.labelRes), filter.status == s, { filter = filter.copy(status = s) }) } }
                    SALE_TYPES.forEach { t -> SelectableChip(saleTypeLabel(t, session.firm.gstin), filter.type == t, { filter = filter.copy(type = t.takeIf { it != filter.type }) }) }
                }
                Text(periodLabel(period), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val r = result
            when {
                r == null -> ProgressOverlay(progress, stringResource(Res.string.rep_preparing, stringResource(kind.titleRes()).lowercase()), onCancel = onBack)
                r.isFailure -> Text(r.exceptionOrNull()?.message ?: stringResource(Res.string.rep_could_not_run_report), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(pageGutter))
                else -> ReportTableView(table ?: r.getOrThrow(), onEnd = if (paged) ::loadMore else null)
            }
        }
    }
    if (pickParty) {
        val parties by remember { container.repositories.parties.observeParties(session.firm.id) }.collectAsState(initial = emptyList())
        PartyPickerDialog(parties, onDismiss = { pickParty = false }, offerAll = true) { p ->
            pickParty = false
            party = p
            filter = filter.copy(partyId = p?.id)
        }
    }
}

/** Header, rows and totals in one horizontally scrollable grid; numbers right-aligned. */
@Composable
fun ReportTableView(table: ReportTable, modifier: Modifier = Modifier, onEnd: (() -> Unit)? = null) {
    val cells = remember(table) { table.rows.map { r -> r.mapIndexed { i, c -> reportCell(table.columns[i].kind, c) } } }
    val totals = remember(table) { table.totals?.mapIndexed { i, c -> reportCell(table.columns[i].kind, c) } }
    val widths = remember(table) {
        table.columns.indices.map { i ->
            val chars = (listOf(table.columns[i].label) + cells.map { it[i] } + listOfNotNull(totals?.get(i))).maxOf { it.length }
            (chars * 8 + 20).coerceIn(64, 260).dp
        }
    }
    val total = widths.fold(0.dp) { a, b -> a + b }
    @Composable
    fun line(values: List<String>, bold: Boolean, shade: Boolean) {
        Row(if (shade) Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh) else Modifier) {
            values.forEachIndexed { i, v ->
                Text(
                    v,
                    modifier = Modifier.width(widths[i]).padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (bold) FontWeight.SemiBold else null,
                    textAlign = if (table.columns[i].numeric) TextAlign.End else TextAlign.Start,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    val listState = rememberLazyListState()
    if (onEnd != null) {
        // Ask for the next page when the last rows come into view (and again if the page was short).
        val nearEnd by remember { derivedStateOf { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 } }
        LaunchedEffect(nearEnd, cells.size) { if (nearEnd >= cells.size - 20) onEnd() }
    }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxSize()) {
      // Notes wrap within the screen, not across the (possibly wider) scrolled table.
      val noteWidth = minOf(maxWidth, maxOf(total, 360.dp))
      Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
        LazyColumn(Modifier.width(maxOf(total, 360.dp)), listState, contentPadding = PaddingValues(bottom = Spacing.xl)) {
            item { line(table.columns.map { it.label }, bold = true, shade = true) }
            if (cells.isEmpty()) item { Text(stringResource(Res.string.rep_nothing_in_this_period), Modifier.padding(Spacing.md), style = MaterialTheme.typography.bodyMedium) }
            items(cells.size) { i ->
                line(cells[i], bold = false, shade = false)
                HorizontalDivider()
            }
            totals?.let { t -> item { line(t, bold = true, shade = true) } }
            items(table.notes) { n ->
                Text(n, Modifier.width(noteWidth).padding(horizontal = Spacing.sm, vertical = Spacing.xs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
      }
    }
}
