package app.openbill.ui.invoice

import app.openbill.ui.docLabels
import app.openbill.ui.labelRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Create
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.components.LocalAppMessages
import app.openbill.ui.pdf.InvoicePdf
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.openbill.core.domain.model.Access
import app.openbill.core.domain.model.Party
import app.openbill.core.domain.model.Permission
import app.openbill.core.domain.model.Voucher
import app.openbill.core.domain.model.VoucherStatus
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.domain.report.PeriodPreset
import app.openbill.core.domain.report.ReportPeriod
import app.openbill.core.model.Money
import app.openbill.ui.AppContainer
import app.openbill.ui.notify.ErrorCode
import app.openbill.ui.notify.recorded
import app.openbill.ui.components.LocalWidthClass
import app.openbill.ui.Session
import app.openbill.ui.components.AnimatedMoney
import app.openbill.ui.components.AppSearchBar
import app.openbill.ui.components.AppSnackbarHost
import app.openbill.ui.components.CenteredContent
import app.openbill.ui.components.AppTopBar
import app.openbill.ui.components.CollapsingTopBar
import app.openbill.ui.components.EmptyState
import app.openbill.ui.components.LoadingState
import app.openbill.ui.components.SelectableChip
import app.openbill.ui.components.StatusChip
import app.openbill.ui.components.pageGutter
import app.openbill.ui.format.Fmt
import app.openbill.ui.reports.PeriodPicker
import app.openbill.ui.theme.LocalReducedMotion
import app.openbill.ui.theme.Motion
import app.openbill.ui.theme.Spacing
import app.openbill.ui.theme.motionTween
import kotlinx.datetime.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshotFlow
import app.openbill.core.domain.model.PartyType
import app.openbill.ui.components.GrowLimitOnScroll
import app.openbill.ui.components.PAGE_SIZE
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.StringResource
import app.openbill.ui.res.Res
import app.openbill.ui.res.invl_add_a_party
import app.openbill.ui.res.invl_bill_number
import app.openbill.ui.res.invl_bulk_export_count_pdfs
import app.openbill.ui.res.invl_bulk_export_pdfs
import app.openbill.ui.res.invl_bulk_print_all
import app.openbill.ui.res.invl_bulk_print_count
import app.openbill.ui.res.invl_bulk_progress_title
import app.openbill.ui.res.invl_bulk_stopped_after
import app.openbill.ui.res.invl_cancel
import app.openbill.ui.res.invl_empty_doc_desc
import app.openbill.ui.res.invl_empty_no_match
import app.openbill.ui.res.invl_empty_no_match_desc
import app.openbill.ui.res.invl_empty_po_desc
import app.openbill.ui.res.invl_empty_purchase_desc
import app.openbill.ui.res.invl_empty_sales_add_customer
import app.openbill.ui.res.invl_empty_sales_create_invoice
import app.openbill.ui.res.invl_filter_count
import app.openbill.ui.res.invl_filter_credit_notes
import app.openbill.ui.res.invl_filter_gst_invoices
import app.openbill.ui.res.invl_new_doc
import app.openbill.ui.res.invl_new_invoice
import app.openbill.ui.res.invl_new_purchase
import app.openbill.ui.res.invl_no_invoices_yet
import app.openbill.ui.res.invl_no_party
import app.openbill.ui.res.invl_no_title_yet
import app.openbill.ui.res.invl_not_numbered
import app.openbill.ui.res.invl_open_drafts_count
import app.openbill.ui.res.invl_open_invoice
import app.openbill.ui.res.invl_pos
import app.openbill.ui.res.invl_posted_invoices_count
import app.openbill.ui.res.invl_sales_range
import app.openbill.ui.res.invl_sales_this_month
import app.openbill.ui.res.invl_sales_this_week
import app.openbill.ui.res.invl_sales_today
import app.openbill.ui.res.invl_search_placeholder
import app.openbill.ui.res.invl_status_all
import app.openbill.ui.res.invl_status_cancelled
import app.openbill.ui.res.invl_status_drafts
import app.openbill.ui.res.invl_status_issued
import app.openbill.ui.res.invl_status_posted
import app.openbill.ui.res.invl_title_invoices
import app.openbill.ui.res.invl_title_purchases

enum class StatusFilter(val labelRes: StringResource, val status: VoucherStatus?) {
    ALL(Res.string.invl_status_all, null),
    DRAFT(Res.string.invl_status_drafts, VoucherStatus.DRAFT),
    POSTED(Res.string.invl_status_posted, VoucherStatus.POSTED),
    CANCELLED(Res.string.invl_status_cancelled, VoucherStatus.CANCELLED),
}

private val ALL_FROM = LocalDate(2000, 1, 1)
private val ALL_TO = LocalDate(2099, 12, 31)

/** What the sales list can be narrowed to, and the sales register too. */
internal val SALE_TYPES = listOf(VoucherType.SALE, VoucherType.CREDIT_NOTE)

/** Every invoice of a GST-registered business is a GST invoice; without a GSTIN it is only an invoice. */
@Composable
internal fun saleTypeLabel(type: VoucherType, gstin: String?): String = stringResource(
    when {
        type == VoucherType.CREDIT_NOTE -> Res.string.invl_filter_credit_notes
        gstin.isNullOrBlank() -> Res.string.invl_title_invoices
        else -> Res.string.invl_filter_gst_invoices
    },
)

/** Figures of the chosen period for the summary card; drafts are all open ones. */
data class SalesSummary(val total: Money, val posted: Int, val drafts: Int) {
    companion object {
        fun of(sales: List<Voucher>, period: ReportPeriod): SalesSummary {
            val posted = sales.filter { it.type == VoucherType.SALE && it.status == VoucherStatus.POSTED && it.date >= period.from && it.date <= period.to }
            return SalesSummary(
                total = posted.fold(Money.ZERO) { a, v -> a + v.total },
                posted = posted.size,
                drafts = sales.count { it.type == VoucherType.SALE && it.status == VoucherStatus.DRAFT },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalCoroutinesApi::class)
@Composable
fun InvoiceListScreen(
    container: AppContainer,
    session: Session,
    onNew: () -> Unit,
    onOpen: (Voucher) -> Unit,
    onAddParty: () -> Unit,
    /** Purchase bills and purchase returns instead of sales invoices. */
    purchases: Boolean = false,
    onBack: (() -> Unit)? = null,
    onStock: ((lowOnly: Boolean) -> Unit)? = null,
    /** Quotations, proformas or challans instead of invoices. */
    docType: VoucherType? = null,
    onMoney: ((app.openbill.ui.money.MoneyCard) -> Unit)? = null,
    /** Opens POS counter billing from the top bar. */
    onPos: (() -> Unit)? = null,
    /** Opens the notifications inbox (dashboard only). */
    onInbox: (() -> Unit)? = null,
    /** Opens a getting-started step (dashboard only). */
    onGuide: ((app.openbill.ui.nav.Route) -> Unit)? = null,
) {
    val types = when {
        docType != null -> setOf(docType)
        purchases -> setOf(VoucherType.PURCHASE, VoucherType.DEBIT_NOTE)
        else -> setOf(VoucherType.SALE, VoucherType.CREDIT_NOTE)
    }
    val title = docType?.let { app.openbill.ui.money.DOC_LIST_TITLES[it] } ?: if (purchases) stringResource(Res.string.invl_title_purchases) else stringResource(Res.string.invl_title_invoices)
    val secondary = purchases || docType != null
    val firmId = session.firm.id
    val repos = container.repositories
    var query by rememberSaveable { mutableStateOf("") }
    var filterName by rememberSaveable { mutableStateOf(StatusFilter.ALL.name) }
    val filter = StatusFilter.valueOf(filterName)
    // Invoices or credit notes only; null = both.
    var typeName by rememberSaveable { mutableStateOf<String?>(null) }
    val listedTypes = typeName?.let { setOf(VoucherType.valueOf(it)) } ?: types
    // Paged: the newest `limit` matches, filtered and searched in SQL; grows as the list scrolls.
    val limit = remember(firmId) { mutableIntStateOf(PAGE_SIZE) }
    val vouchers by remember(firmId, listedTypes) {
        snapshotFlow { Triple(query, StatusFilter.valueOf(filterName).status, limit.intValue) }
            .flatMapLatest { (q, status, n) -> repos.vouchers.observeVoucherPage(firmId, listedTypes, status, q, n) }
    }.collectAsState(initial = null)
    val listedStats by remember(firmId, listedTypes) { repos.vouchers.observeVoucherStats(firmId, listedTypes, ALL_FROM, ALL_TO) }.collectAsState(initial = null)
    val stats by remember(firmId, types) { repos.vouchers.observeVoucherStats(firmId, types, ALL_FROM, ALL_TO) }.collectAsState(initial = null)
    val anyParty by remember(firmId) { repos.parties.observePartyPage(firmId, PartyType.entries.toSet(), "", 1) }.collectAsState(initial = emptyList())
    // Names of the listed parties only, archived ones included, looked up as rows appear.
    val partiesById = remember(firmId) { mutableStateMapOf<String, Party>() }
    val missingPartyIds = vouchers.orEmpty().mapNotNull { it.partyId }.filterNot { it in partiesById }.toSet()
    LaunchedEffect(missingPartyIds) {
        missingPartyIds.forEach { id -> repos.parties.findParty(id)?.let { partiesById[id] = it } }
    }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val listState = rememberLazyListState()
    val reduced = LocalReducedMotion.current
    val canCreate = app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.CREATE_VOUCHERS)

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            if (onBack != null) AppTopBar(title, onBack = onBack)
            else CollapsingTopBar(title, scrollBehavior, actions = {
                if (onPos != null && canCreate) androidx.compose.material3.TextButton(onClick = onPos) { Text(stringResource(Res.string.invl_pos)) }
                if (onInbox != null) app.openbill.ui.notify.InboxButton(container, session, onInbox)
            })
        },
        snackbarHost = { AppSnackbarHost() },
        floatingActionButton = {
            val newLabel = if (docType != null) stringResource(Res.string.invl_new_doc, stringResource(docLabels(docType).noun)) else if (purchases) stringResource(Res.string.invl_new_purchase) else stringResource(Res.string.invl_new_invoice)
            // With a navigation rail, its header FAB is the screen's one create action.
            if ((!LocalWidthClass.current.usesRail || secondary) && canCreate) ExtendedFloatingActionButton(
                onClick = onNew,
                expanded = !listState.lastScrolledForward || !listState.canScrollBackward,
                icon = { Icon(Icons.Filled.Add, contentDescription = newLabel) }, // Material hides the text from screen readers
                text = { Text(newLabel) },
            )
        },
    ) { padding ->
        CenteredContent(Modifier.padding(padding)) {
            val shown = vouchers
            val every = stats
            val counts = listedStats
            if (shown == null || every == null || counts == null) {
                LoadingState()
                return@CenteredContent
            }
            val total = every.values.sumOf { it.count }
            val listed = counts.values.sumOf { it.count }
            if (total == 0 && secondary) {
                EmptyState(
                    Icons.Outlined.Create,
                    stringResource(Res.string.invl_no_title_yet, title.lowercase()),
                    if (docType == VoucherType.PURCHASE_ORDER) stringResource(Res.string.invl_empty_po_desc)
                    else if (docType != null) stringResource(Res.string.invl_empty_doc_desc)
                    else stringResource(Res.string.invl_empty_purchase_desc),
                    Modifier.align(Alignment.Center),
                )
                return@CenteredContent
            }
            if (total == 0) {
                // The checklist scrolls above the empty state so neither covers the other on a phone.
                androidx.compose.foundation.layout.Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center,
                ) {
                    if (onGuide != null) app.openbill.ui.onboarding.GuidedSetupCard(container, session, onGuide)
                    EmptyState(
                        Icons.Outlined.Create,
                        stringResource(Res.string.invl_no_invoices_yet),
                        if (anyParty.isEmpty()) {
                            stringResource(Res.string.invl_empty_sales_add_customer)
                        } else {
                            stringResource(Res.string.invl_empty_sales_create_invoice)
                        },
                        Modifier.fillMaxWidth(),
                    ) {
                        if (anyParty.isEmpty() && app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.EDIT_PARTIES)) OutlinedButton(onClick = onAddParty) { Text(stringResource(Res.string.invl_add_a_party)) }
                    }
                }
                return@CenteredContent
            }
            GrowLimitOnScroll(listState, shown.size, limit)
            // Header rows scroll with the list so the list stays usable in landscape and at large font sizes.
            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = Spacing.fabClearance)) {
                if (!secondary) item(key = "summary") { SummaryCard(container, session) }
                // Below the always-present summary: it loads after the list, and above it the list would stay scrolled past it.
                if (onGuide != null) item(key = "guide") { app.openbill.ui.onboarding.GuidedSetupCard(container, session, onGuide) }
                if (onMoney != null) item(key = "money") { app.openbill.ui.money.MoneyDashboardCard(container, session, onMoney) }
                if (onStock != null) item(key = "stock") { app.openbill.ui.inventory.StockDashboardCard(container, session, onStock) }
                item(key = "search") { AppSearchBar(query, { query = it; limit.intValue = PAGE_SIZE }, stringResource(Res.string.invl_search_placeholder)) }
                item(key = "filters") {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = pageGutter),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        StatusFilter.entries.forEach { f ->
                            val count = if (f.status == null) listed else counts[f.status]?.count ?: 0
                            val label = if (f == StatusFilter.POSTED && docType?.isIssueOnly() == true) stringResource(Res.string.invl_status_issued) else stringResource(f.labelRes)
                            SelectableChip(stringResource(Res.string.invl_filter_count, label, count), filter == f, { filterName = f.name; limit.intValue = PAGE_SIZE })
                        }
                        if (!secondary) SALE_TYPES.forEach { t ->
                            SelectableChip(saleTypeLabel(t, session.firm.gstin), typeName == t.name, { typeName = t.name.takeIf { it != typeName }; limit.intValue = PAGE_SIZE })
                        }
                        if (container.platform.supportsBulkPdf && shown.isNotEmpty()) {
                            val matches = when {
                                query.isBlank() -> if (filter.status == null) listed else counts[filter.status]?.count ?: 0
                                shown.size < limit.intValue -> shown.size
                                else -> null // more pages; counted when the export starts
                            }
                            BulkPdfButtons(container, session, listedTypes, filter.status, query, matches)
                        }
                    }
                }
                if (shown.isEmpty()) {
                    item(key = "empty") {
                        EmptyState(Icons.Outlined.Search, stringResource(Res.string.invl_empty_no_match), stringResource(Res.string.invl_empty_no_match_desc))
                    }
                }
                items(shown, key = { it.id }) { v ->
                    val partyName = v.partyId?.let { partiesById[it]?.name } ?: stringResource(Res.string.invl_no_party)
                    ListItem(
                        leadingContent = { Monogram(partyName) },
                        headlineContent = { Text(partyName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = {
                            Text(
                                listOfNotNull(
                                    stringResource(docLabels(v.type).title).takeIf { v.type != VoucherType.SALE && v.type != VoucherType.PURCHASE },
                                    v.number ?: stringResource(Res.string.invl_not_numbered),
                                    v.referenceNumber?.takeIf { v.type == VoucherType.PURCHASE }?.let { stringResource(Res.string.invl_bill_number, it) },
                                    Fmt.dateLong(v.date),
                                ).joinToString(" · "),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingContent = {
                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                Text(Fmt.inr(v.total), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
                                StatusChip(v.status, issued = v.type.isIssueOnly(), postedLabel = stringResource(app.openbill.core.domain.model.Orders.status(v).labelRes()).takeIf { v.type == VoucherType.SALES_ORDER || v.type == VoucherType.PURCHASE_ORDER })
                            }
                        },
                        modifier = Modifier
                            .animateItem(
                                fadeInSpec = if (reduced) null else motionTween(false, Motion.SHORT4),
                                placementSpec = if (reduced) null else motionTween(false, Motion.MEDIUM1, Motion.Emphasized),
                                fadeOutSpec = if (reduced) null else motionTween(false, Motion.SHORT3),
                            )
                            .clickable(onClickLabel = stringResource(Res.string.invl_open_invoice)) { onOpen(v) },
                    )
                }
            }
        }
    }
}

/** Circle with the first letter of a name; decorative, so hidden from screen readers. */
@Composable
fun Monogram(name: String, modifier: Modifier = Modifier) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, modifier = modifier.size(40.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

/**
 * The preset (null = a custom range) and the dates [choice] stands for on the sales card. A user who may not open
 * reports sees this month only, whatever was chosen on this device before.
 */
internal fun salesPeriod(choice: String, today: LocalDate): Pair<PeriodPreset?, ReportPeriod> {
    val allowed = if (Access.can(Permission.VIEW_REPORTS)) choice else PeriodPreset.THIS_MONTH.name
    val preset = PeriodPreset.DASHBOARD.firstOrNull { it.name == allowed }
    return preset to (preset?.resolve(today) ?: allowed.split("..").let { (from, to) -> ReportPeriod(LocalDate.parse(from), LocalDate.parse(to)) })
}

@Composable
private fun SummaryCard(container: AppContainer, session: Session) {
    val today = container.today()
    val sale = setOf(VoucherType.SALE)
    val firmId = session.firm.id
    // A preset is kept by name, so "today" is still today after midnight; a custom range as from..to.
    var choice by rememberSaveable { mutableStateOf(PeriodPreset.THIS_MONTH.name) }
    val (preset, period) = salesPeriod(choice, today)
    val inPeriod by remember(firmId, period) {
        container.repositories.vouchers.observeVoucherStats(firmId, sale, period.from, period.to)
    }.collectAsState(initial = emptyMap())
    val all by remember(firmId) { container.repositories.vouchers.observeVoucherStats(firmId, sale, ALL_FROM, ALL_TO) }.collectAsState(initial = emptyMap())
    val posted = inPeriod[VoucherStatus.POSTED]
    val summary = SalesSummary(posted?.total ?: Money.ZERO, posted?.count ?: 0, all[VoucherStatus.DRAFT]?.count ?: 0)
    val title = when (preset) {
        PeriodPreset.TODAY -> stringResource(Res.string.invl_sales_today)
        PeriodPreset.THIS_WEEK -> stringResource(Res.string.invl_sales_this_week)
        PeriodPreset.THIS_MONTH -> stringResource(Res.string.invl_sales_this_month)
        else -> stringResource(Res.string.invl_sales_range, Fmt.date(period.from), Fmt.date(period.to))
    }
    Column {
        if (Access.can(Permission.VIEW_REPORTS)) Column(Modifier.padding(horizontal = pageGutter)) {
            PeriodPicker(period, today, session.settings.financialYearStartMonth, PeriodPreset.DASHBOARD) { p ->
                choice = PeriodPreset.DASHBOARD.firstOrNull { it.resolve(today) == p }?.name ?: "${p.from}..${p.to}"
            }
        }
        SummaryCard(session.firm.name, title, summary)
    }
}

@Composable
private fun SummaryCard(firmName: String, title: String, summary: SalesSummary) {
    Card(
        Modifier.fillMaxWidth().padding(horizontal = pageGutter, vertical = Spacing.sm),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(Spacing.lg)) {
            Text(firmName, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = Spacing.xs))
            AnimatedMoney(summary.total, MaterialTheme.typography.headlineMedium)
            Text(
                pluralStringResource(Res.plurals.invl_posted_invoices_count, summary.posted, summary.posted) +
                    " · " +
                    pluralStringResource(Res.plurals.invl_open_drafts_count, summary.drafts, summary.drafts),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = Spacing.xs),
            )
        }
    }
}

/**
 * Desktop bulk output of the listed invoices (current search and filter): PDFs into a folder,
 * or every invoice to one printer, with progress and cancellation.
 */
@Composable
private fun BulkPdfButtons(container: AppContainer, session: Session, types: Set<VoucherType>, status: VoucherStatus?, query: String, count: Int?) {
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    var job by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableStateOf(0 to 0) }
    fun run(print: Boolean) {
        job = scope.launch {
            // Every match, not just the loaded page; headers only, each loaded in full as it is laid out.
            val list = container.repositories.vouchers.observeVoucherPage(session.firm.id, types, status, query, Int.MAX_VALUE).first()
            progress = 0 to list.size
            val pdfs = list.map { v ->
                val stem = pdfTitle(v.type, session.firm.gstin).replace(" ", "") + "-" + (v.number ?: v.id).replace(Regex("[^A-Za-z0-9_-]"), "_")
                stem to suspend { InvoicePdf.layout(container, session.firm.id, buildInvoiceDocument(container, session, container.repositories.vouchers.findVoucher(v.id) ?: v)) }
            }
            val msg = runCatching { container.platform.bulkPdf(pdfs, print) { done -> progress = done to list.size } }.recorded(container, if (print) ErrorCode.PRINT_PDF else ErrorCode.EXPORT_PDF)
                .getOrElse { e -> if (e is kotlinx.coroutines.CancellationException) getString(Res.string.invl_bulk_stopped_after, progress.first, list.size) else e.message }
            job = null
            msg?.let { messages?.show(it) }
        }
    }
    OutlinedButton(onClick = { run(print = false) }, enabled = job == null) { Text(if (count == null) stringResource(Res.string.invl_bulk_export_pdfs) else stringResource(Res.string.invl_bulk_export_count_pdfs, count)) }
    OutlinedButton(onClick = { run(print = true) }, enabled = job == null) { Text(if (count == null) stringResource(Res.string.invl_bulk_print_all) else stringResource(Res.string.invl_bulk_print_count, count)) }
    if (job != null && progress.second > 0) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(Res.string.invl_bulk_progress_title, progress.first, progress.second)) },
            text = { LinearProgressIndicator(progress = { progress.first / progress.second.toFloat() }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { job?.cancel() }) { Text(stringResource(Res.string.invl_cancel)) } },
        )
    }
}
