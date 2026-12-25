package app.openbill.ui.money

import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import app.openbill.core.domain.model.Account
import app.openbill.core.domain.model.AccountType
import app.openbill.core.domain.model.Voucher
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.domain.model.recordPermission
import app.openbill.core.domain.model.usesPaymentAccount
import app.openbill.core.model.Money
import app.openbill.ui.AppContainer
import app.openbill.ui.Session
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.components.AppSnackbarHost
import app.openbill.ui.components.AskToDiscard
import app.openbill.ui.components.CenteredContent
import app.openbill.ui.components.CollapsingTopBar
import app.openbill.ui.components.FormField
import app.openbill.ui.components.SectionHeader
import app.openbill.ui.components.SelectableChip
import app.openbill.ui.components.StatusChip
import app.openbill.ui.components.pageGutter
import app.openbill.ui.format.Fmt
import app.openbill.ui.format.Parse
import app.openbill.ui.theme.Spacing
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import app.openbill.ui.res.Res
import app.openbill.ui.res.mon_account_name_placeholder
import app.openbill.ui.res.mon_add_account
import app.openbill.ui.res.mon_bank
import app.openbill.ui.res.mon_cancel
import app.openbill.ui.res.mon_cash
import app.openbill.ui.res.mon_cash_and_bank
import app.openbill.ui.res.mon_discount
import app.openbill.ui.res.mon_doc_delivery_challan
import app.openbill.ui.res.mon_doc_proforma
import app.openbill.ui.res.mon_doc_purchase_orders
import app.openbill.ui.res.mon_doc_quotations
import app.openbill.ui.res.mon_doc_sales_orders
import app.openbill.ui.res.mon_documents
import app.openbill.ui.res.mon_edit_account
import app.openbill.ui.res.mon_err_account_exists
import app.openbill.ui.res.mon_err_enter_valid_amount
import app.openbill.ui.res.mon_err_name_required
import app.openbill.ui.res.mon_exchange_difference
import app.openbill.ui.res.mon_n_documents
import app.openbill.ui.res.mon_name_required
import app.openbill.ui.res.mon_new_account
import app.openbill.ui.res.mon_open_label
import app.openbill.ui.res.mon_opening_balance
import app.openbill.ui.res.mon_opening_balance_supporting
import app.openbill.ui.res.mon_outstanding
import app.openbill.ui.res.mon_payables
import app.openbill.ui.res.mon_payables_description
import app.openbill.ui.res.mon_recent_empty
import app.openbill.ui.res.mon_recent_payments_expenses
import app.openbill.ui.res.mon_receivables
import app.openbill.ui.res.mon_receivables_description
import app.openbill.ui.res.mon_recurring_invoices
import app.openbill.ui.res.mon_recurring_invoices_description
import app.openbill.ui.res.mon_reports
import app.openbill.ui.res.mon_reports_and_gst
import app.openbill.ui.res.mon_reports_description
import app.openbill.ui.res.mon_save
import app.openbill.ui.res.mon_title
import app.openbill.ui.res.mon_to_pay
import app.openbill.ui.res.mon_to_receive

enum class MoneyCard { RECEIVABLE, PAYABLE, CASH_BANK }

/** Dashboard card: to receive, to pay, and cash plus bank balances. */
@Composable
fun MoneyDashboardCard(container: AppContainer, session: Session, onOpen: (MoneyCard) -> Unit) {
    val o = rememberMoneyTotals(container, session.firm.id).value ?: return
    Card(
        Modifier.fillMaxWidth().padding(horizontal = pageGutter, vertical = Spacing.xs),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = Spacing.xs)) {
            Figure(stringResource(Res.string.mon_to_receive), o.receivable, Modifier.weight(1f)) { onOpen(MoneyCard.RECEIVABLE) }
            Figure(stringResource(Res.string.mon_to_pay), o.payable, Modifier.weight(1f)) { onOpen(MoneyCard.PAYABLE) }
            Figure(stringResource(Res.string.mon_cash_and_bank), o.cashAndBank, Modifier.weight(1f)) { onOpen(MoneyCard.CASH_BANK) }
        }
    }
}

@Composable
private fun Figure(label: String, amount: Money, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClickLabel = stringResource(Res.string.mon_open_label, label), onClick = onClick).padding(horizontal = Spacing.md, vertical = Spacing.sm)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(Fmt.inrSigned(amount), style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}

private val ALL_FROM = LocalDate(2000, 1, 1)
private val ALL_TO = LocalDate(2099, 12, 31)

/** Money tab: balances, quick actions, cash/bank accounts, documents and recent money vouchers. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoneyScreen(
    container: AppContainer,
    session: Session,
    onNew: (VoucherType) -> Unit,
    onOpenVoucher: (Voucher) -> Unit,
    onAccount: (String) -> Unit,
    onOutstanding: (receivable: Boolean) -> Unit,
    onDocuments: (VoucherType) -> Unit,
    onRecurring: () -> Unit = {},
    onReports: () -> Unit = {},
) {
    val firmId = session.firm.id
    val repos = container.repositories
    val modulesOff by container.modules.disabled(firmId).collectAsState()
    // SQL totals and pages only: this tab is one click from home.
    val overview by rememberMoneyTotals(container, firmId)
    val accounts by remember(firmId) { repos.ledger.observeAccounts(firmId) }.collectAsState(initial = emptyList())
    val recent by remember(firmId) {
        repos.vouchers.observeVoucherPage(firmId, VoucherType.entries.filter { it.usesPaymentAccount() }.toSet(), null, "", 50)
    }.collectAsState(initial = emptyList())
    val docCounts by remember(firmId) {
        combine(DOC_LIST_TITLES.keys.map { t -> repos.vouchers.observeVoucherStats(firmId, setOf(t), ALL_FROM, ALL_TO).map { s -> t to s.values.sumOf { it.count } } }) { it.toMap() }
    }.collectAsState(initial = emptyMap())
    // Names of the listed vouchers' parties only.
    val partyNames = remember(firmId) { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    LaunchedEffect(recent) {
        recent.mapNotNull { it.partyId }.distinct().filterNot { it in partyNames }
            .forEach { id -> repos.parties.findParty(id)?.let { partyNames[id] = it.name } }
    }
    var editing by remember { mutableStateOf<Account?>(null) }
    var adding by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val names = accounts.associate { it.id to it.name } + partyNames
    val can = { p: app.openbill.core.domain.model.Permission -> app.openbill.core.domain.model.Access.can(p) }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = { CollapsingTopBar(stringResource(Res.string.mon_title), scrollBehavior) },
        snackbarHost = { AppSnackbarHost() },
    ) { padding ->
        CenteredContent(Modifier.padding(padding)) {
            LazyColumn(contentPadding = PaddingValues(bottom = Spacing.xl)) {
                item(key = "card") {
                    MoneyDashboardCard(container, session) { c ->
                        when (c) {
                            MoneyCard.RECEIVABLE -> onOutstanding(true)
                            MoneyCard.PAYABLE -> onOutstanding(false)
                            MoneyCard.CASH_BANK -> overview?.moneyAccounts?.firstOrNull()?.let { onAccount(it.first.id) }
                        }
                    }
                }
                if (can(app.openbill.core.domain.model.Permission.CREATE_VOUCHERS)) item(key = "actions") {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = pageGutter, vertical = Spacing.sm),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        listOf(VoucherType.PAYMENT_IN, VoucherType.PAYMENT_OUT, VoucherType.EXPENSE, VoucherType.CONTRA).filter { can(it.recordPermission) }.forEach { t ->
                            FilledTonalButton(onClick = { onNew(t) }) { Text(stringResource(moneyTitle(t))) }
                        }
                    }
                }
                item(key = "acc-h") {
                    SectionHeader(stringResource(Res.string.mon_cash_and_bank), Modifier.padding(horizontal = pageGutter)) {
                        if (can(app.openbill.core.domain.model.Permission.MANAGE_MASTERS)) {
                            IconButton(onClick = { adding = true }) { Icon(Icons.Filled.Add, contentDescription = stringResource(Res.string.mon_add_account)) }
                        }
                    }
                }
                items(overview?.moneyAccounts.orEmpty(), key = { "acc-" + it.first.id }) { (a, balance) ->
                    ListItem(
                        headlineContent = { Text(a.name) },
                        supportingContent = { Text(stringResource(if (a.type == AccountType.CASH) Res.string.mon_cash else Res.string.mon_bank)) },
                        trailingContent = { Text(Fmt.inrSigned(balance), style = MaterialTheme.typography.titleSmall) },
                        modifier = Modifier.clickable { onAccount(a.id) },
                    )
                }
                item(key = "out-h") { SectionHeader(stringResource(Res.string.mon_outstanding), Modifier.padding(horizontal = pageGutter)) }
                item(key = "out-r") {
                    ListItem(
                        headlineContent = { Text(stringResource(Res.string.mon_receivables)) },
                        supportingContent = { Text(stringResource(Res.string.mon_receivables_description)) },
                        trailingContent = { Text(Fmt.inr(overview?.receivable ?: Money.ZERO)) },
                        modifier = Modifier.clickable { onOutstanding(true) },
                    )
                }
                item(key = "out-p") {
                    ListItem(
                        headlineContent = { Text(stringResource(Res.string.mon_payables)) },
                        supportingContent = { Text(stringResource(Res.string.mon_payables_description)) },
                        trailingContent = { Text(Fmt.inr(overview?.payable ?: Money.ZERO)) },
                        modifier = Modifier.clickable { onOutstanding(false) },
                    )
                }
                if (can(app.openbill.core.domain.model.Permission.VIEW_REPORTS)) item(key = "reports") {
                    SectionHeader(stringResource(Res.string.mon_reports), Modifier.padding(horizontal = pageGutter))
                    ListItem(
                        headlineContent = { Text(stringResource(Res.string.mon_reports_and_gst)) },
                        supportingContent = { Text(stringResource(Res.string.mon_reports_description)) },
                        modifier = Modifier.clickable(onClick = onReports),
                    )
                }
                val docsOn = app.openbill.ui.settings.Module.DOCUMENTS !in modulesOff
                val recurringOn = app.openbill.ui.settings.Module.RECURRING !in modulesOff
                if (docsOn || recurringOn && can(app.openbill.core.domain.model.Permission.MANAGE_MASTERS)) {
                    item(key = "docs-h") { SectionHeader(stringResource(Res.string.mon_documents), Modifier.padding(horizontal = pageGutter)) }
                }
                if (docsOn) items(DOC_LIST_TITLES.keys.filter { app.openbill.ui.nav.Route.Documents(it).permission?.let(can) != false }, key = { "doc-" + it.name }) { t ->
                    ListItem(
                        headlineContent = { Text(stringResource(DOC_LIST_TITLE_RES.getValue(t))) },
                        supportingContent = { val n = docCounts[t] ?: 0; Text(pluralStringResource(Res.plurals.mon_n_documents, n, n)) },
                        modifier = Modifier.clickable { onDocuments(t) },
                    )
                }
                if (recurringOn && can(app.openbill.core.domain.model.Permission.MANAGE_MASTERS)) item(key = "recurring") {
                    ListItem(
                        headlineContent = { Text(stringResource(Res.string.mon_recurring_invoices)) },
                        supportingContent = { Text(stringResource(Res.string.mon_recurring_invoices_description)) },
                        modifier = Modifier.clickable(onClick = onRecurring),
                    )
                }
                item(key = "recent-h") { SectionHeader(stringResource(Res.string.mon_recent_payments_expenses), Modifier.padding(horizontal = pageGutter)) }
                if (recent.isEmpty()) {
                    item(key = "recent-empty") {
                        Text(
                            stringResource(Res.string.mon_recent_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = pageGutter),
                        )
                    }
                }
                items(recent, key = { it.id }) { v -> MoneyVoucherRow(v, names) { onOpenVoucher(v) } }
            }
        }
    }
    if (adding || editing != null) {
        AccountDialog(container, session, editing, onDismiss = { adding = false; editing = null })
    }
}

val DOC_LIST_TITLE_RES = mapOf(
    VoucherType.QUOTATION to Res.string.mon_doc_quotations,
    VoucherType.PROFORMA to Res.string.mon_doc_proforma,
    VoucherType.DELIVERY_CHALLAN to Res.string.mon_doc_delivery_challan,
    VoucherType.SALES_ORDER to Res.string.mon_doc_sales_orders,
    VoucherType.PURCHASE_ORDER to Res.string.mon_doc_purchase_orders,
)

val DOC_LIST_TITLES = mapOf(
    VoucherType.QUOTATION to "Quotations",
    VoucherType.PROFORMA to "Proforma invoices",
    VoucherType.DELIVERY_CHALLAN to "Delivery challans",
    VoucherType.SALES_ORDER to "Sales orders",
    VoucherType.PURCHASE_ORDER to "Purchase orders",
)

/** Who or what a money voucher is for: the party, expense category or transfer destination. */
fun moneyCounterparty(v: Voucher, names: Map<String, String>): String = when (v.type) {
    VoucherType.EXPENSE -> v.ledgerAccountId?.let { names[it] } ?: "Expense"
    VoucherType.CONTRA -> "Transfer to " + (v.ledgerAccountId?.let { names[it] } ?: "account")
    else -> v.partyId?.let { names[it] } ?: "No party"
}

@Composable
fun MoneyVoucherRow(v: Voucher, names: Map<String, String>, onClick: () -> Unit) {
    val inflow = v.type == VoucherType.PAYMENT_IN
    ListItem(
        headlineContent = { Text(moneyCounterparty(v, names), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            val discount = when {
                v.discount == Money.ZERO -> null
                names[v.ledgerAccountId].equals(app.openbill.core.domain.model.EXCHANGE_GAIN_LOSS, ignoreCase = true) -> stringResource(Res.string.mon_exchange_difference, Fmt.inr(if (v.discount < Money.ZERO) -v.discount else v.discount))
                else -> stringResource(Res.string.mon_discount, Fmt.inr(v.discount))
            }
            Text(listOfNotNull(stringResource(moneyTitle(v.type)), v.number, Fmt.dateLong(v.date), discount).joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        trailingContent = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                // Money that moved; a settlement discount is shown beside the date.
                Text(
                    (if (inflow) "+" else if (v.type == VoucherType.CONTRA) "" else "−") + Fmt.inr(v.total - v.discount),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (inflow) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
                StatusChip(v.status)
            }
        },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** Create or edit a cash/bank account (name, type, opening balance). */
@Composable
fun AccountDialog(container: AppContainer, session: Session, account: Account?, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(account?.name.orEmpty()) }
    var bank by remember { mutableStateOf(account?.type != AccountType.CASH) }
    var opening by remember { mutableStateOf(account?.openingBalance?.takeIf { it != Money.ZERO }?.format().orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    val opened = remember { listOf(name, bank, opening) }
    val dirty = listOf(name, bank, opening) != opened
    val leaving = remember { mutableStateOf<(() -> Unit)?>(null) }
    val errNameRequired = stringResource(Res.string.mon_err_name_required)
    val errEnterValidAmount = stringResource(Res.string.mon_err_enter_valid_amount)
    val errAccountExists = stringResource(Res.string.mon_err_account_exists)
    AlertDialog(
        onDismissRequest = { if (dirty) leaving.value = onDismiss else onDismiss() },
        title = { Text(stringResource(if (account == null) Res.string.mon_new_account else Res.string.mon_edit_account)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                FormField(stringResource(Res.string.mon_name_required), name, { name = it; error = null }, placeholder = stringResource(Res.string.mon_account_name_placeholder))
                if (account?.code == null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        SelectableChip(stringResource(Res.string.mon_bank), bank, { bank = true })
                        SelectableChip(stringResource(Res.string.mon_cash), !bank, { bank = false })
                    }
                }
                FormField(stringResource(Res.string.mon_opening_balance), opening, { opening = it; error = null }, keyboardType = KeyboardType.Decimal, prefix = "₹", supporting = stringResource(Res.string.mon_opening_balance_supporting))
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val n = name.trim()
                val ob = if (opening.isBlank()) Money.ZERO else Parse.money(opening.trim().removePrefix("-"))?.let { if (opening.trim().startsWith("-")) -it else it }
                when {
                    n.isEmpty() -> error = errNameRequired
                    ob == null -> error = errEnterValidAmount
                    else -> scope.launch {
                        val now = container.now()
                        val a = account?.copy(name = n, openingBalance = ob, type = if (account.code != null) account.type else if (bank) AccountType.BANK else AccountType.CASH, updatedAt = now)
                            ?: Account(container.newId(), session.firm.id, n, if (bank) AccountType.BANK else AccountType.CASH, openingBalance = ob, createdAt = now, updatedAt = now)
                        runCatching { container.repositories.ledger.saveAccount(a) }
                            .onSuccess { onDismiss() }
                            .onFailure { error = if (it.message.orEmpty().contains("UNIQUE")) errAccountExists else it.message }
                    }
                }
            }) { Text(stringResource(Res.string.mon_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.mon_cancel)) } },
    )
    AskToDiscard(dirty, leaving, onDismiss)
}
