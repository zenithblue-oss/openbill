package app.openbill.ui.money

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.Modifier
import app.openbill.core.domain.model.OutstandingInvoice
import app.openbill.core.domain.model.PaymentMethod
import app.openbill.core.domain.model.VoucherStatus
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.domain.model.isPayment
import app.openbill.core.domain.usecase.AllocatePayment
import app.openbill.core.domain.usecase.MoneyVouchers
import app.openbill.core.model.Money
import app.openbill.ui.AppContainer
import app.openbill.ui.Session
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.components.AmountRow
import app.openbill.ui.components.AppSnackbarHost
import app.openbill.ui.components.AppTopBar
import app.openbill.ui.components.CenteredContent
import app.openbill.ui.components.FormField
import app.openbill.ui.components.LoadingState
import app.openbill.ui.components.LocalAppMessages
import app.openbill.ui.components.PrimaryButton
import app.openbill.ui.components.SectionHeader
import app.openbill.ui.components.StatusChip
import app.openbill.ui.components.pageGutter
import app.openbill.ui.format.Fmt
import app.openbill.ui.res.Res
import app.openbill.ui.res.mdt_advance_allocated
import app.openbill.ui.res.mdt_amount
import app.openbill.ui.res.mdt_bills
import app.openbill.ui.res.mdt_cancel_body
import app.openbill.ui.res.mdt_cancel_confirm
import app.openbill.ui.res.mdt_cancel_dismiss
import app.openbill.ui.res.mdt_cancel_doc
import app.openbill.ui.res.mdt_cancel_reason_label
import app.openbill.ui.res.mdt_cancel_title
import app.openbill.ui.res.mdt_cancelled
import app.openbill.ui.res.mdt_cheque_no
import app.openbill.ui.res.mdt_could_not_allocate
import app.openbill.ui.res.mdt_date
import app.openbill.ui.res.mdt_discount
import app.openbill.ui.res.mdt_draft
import app.openbill.ui.res.mdt_err_reason_required
import app.openbill.ui.res.mdt_exchange_gain
import app.openbill.ui.res.mdt_exchange_loss
import app.openbill.ui.res.mdt_expense_value
import app.openbill.ui.res.mdt_from
import app.openbill.ui.res.mdt_input_gst_itc
import app.openbill.ui.res.mdt_invoice
import app.openbill.ui.res.mdt_invoices
import app.openbill.ui.res.mdt_mode
import app.openbill.ui.res.mdt_none
import app.openbill.ui.res.mdt_on_account_advance
import app.openbill.ui.res.mdt_paid
import app.openbill.ui.res.mdt_paid_from
import app.openbill.ui.res.mdt_received
import app.openbill.ui.res.mdt_received_into
import app.openbill.ui.res.mdt_reference
import app.openbill.ui.res.mdt_settle_open_fifo
import app.openbill.ui.res.mdt_settled
import app.openbill.ui.res.mdt_settled_docs
import app.openbill.ui.res.mdt_settlement_discount
import app.openbill.ui.theme.Spacing
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** A posted payment, expense or transfer: details, allocations, allocate the advance, cancel. */
@Composable
fun MoneyDetailScreen(container: AppContainer, session: Session, voucherId: String, onBack: () -> Unit) {
    val repos = container.repositories
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    val voucher by remember(voucherId) { repos.vouchers.observeVoucher(voucherId) }.collectAsState(initial = null)
    val details by remember(voucherId) { repos.payments.observePaymentDetails(voucherId) }.collectAsState(initial = null)
    val allocations by remember(voucherId) { repos.payments.observeAllocationsForPayment(voucherId) }.collectAsState(initial = emptyList())
    val accounts by remember { repos.ledger.observeAccounts(session.firm.id) }.collectAsState(initial = emptyList())
    var names by remember { mutableStateOf(emptyMap<String, String>()) }
    var open by remember { mutableStateOf<List<OutstandingInvoice>>(emptyList()) }
    var cancelOpen by remember { mutableStateOf(false) }
    // Not the sum of [allocations]: money on a cancelled invoice is free again.
    var allocated by remember { mutableStateOf<Money?>(null) }
    val v = voucher

    LaunchedEffect(v?.partyId, allocations, v?.status) {
        allocated = runCatching { repos.payments.allocatedTotalForPayment(voucherId) }.getOrNull()
        val pid = v?.partyId ?: return@LaunchedEffect
        val m = mutableMapOf<String, String>()
        repos.parties.findParty(pid)?.let { m[pid] = it.name }
        allocations.forEach { a -> repos.vouchers.findVoucher(a.invoiceVoucherId)?.number?.let { m[a.invoiceVoucherId] = it } }
        names = m
        open = if (v.type.isPayment() && v.status == VoucherStatus.POSTED) {
            runCatching { repos.payments.outstandingInvoices(v.firmId, pid, MoneyVouchers.invoiceTypeFor(v.type)) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
    }

    Scaffold(
        topBar = { AppTopBar(v?.let { (it.number ?: stringResource(Res.string.mdt_draft)) + " · " + stringResource(moneyTitle(it.type)) } ?: "", onBack = onBack) },
        snackbarHost = { AppSnackbarHost() },
    ) { padding ->
        if (v == null) {
            LoadingState(Modifier.padding(padding))
            return@Scaffold
        }
        val accountNames = accounts.associate { it.id to it.name }
        val advance = v.total - (allocated ?: allocations.fold(Money.ZERO) { t, a -> t + a.amount })
        CenteredContent(Modifier.padding(padding)) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = pageGutter),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                ElevatedCard(Modifier.fillMaxWidth().padding(top = Spacing.sm)) {
                    Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        Text(moneyCounterparty(v, names + accountNames), style = MaterialTheme.typography.titleLarge)
                        StatusChip(v.status)
                        val exchange = accountNames[v.ledgerAccountId].equals(app.openbill.core.domain.model.EXCHANGE_GAIN_LOSS, ignoreCase = true)
                        if (v.discount != Money.ZERO) {
                            AmountRow(stringResource(if (v.type == VoucherType.PAYMENT_IN) Res.string.mdt_received else Res.string.mdt_paid), v.total - v.discount)
                            if (exchange) {
                                val gain = app.openbill.core.domain.usecase.MoneyVouchers.isExchangeGain(v.type, v.discount)
                                AmountRow(stringResource(if (gain) Res.string.mdt_exchange_gain else Res.string.mdt_exchange_loss), if (v.discount < Money.ZERO) -v.discount else v.discount)
                            } else {
                                AmountRow(stringResource(Res.string.mdt_settlement_discount, accountNames[v.ledgerAccountId] ?: stringResource(Res.string.mdt_discount)), v.discount)
                            }
                            AmountRow(stringResource(Res.string.mdt_settled), v.total, emphasize = true)
                        } else {
                            AmountRow(stringResource(Res.string.mdt_amount), v.total, emphasize = true)
                        }
                        if (v.type == VoucherType.EXPENSE && v.tax > Money.ZERO) {
                            AmountRow(stringResource(Res.string.mdt_expense_value), v.taxable)
                            AmountRow(stringResource(Res.string.mdt_input_gst_itc), v.tax)
                        }
                        AmountRow(stringResource(Res.string.mdt_date), Fmt.dateLong(v.date))
                        details?.let { d ->
                            AmountRow(
                                stringResource(if (v.type == VoucherType.PAYMENT_IN) Res.string.mdt_received_into else if (v.type == VoucherType.CONTRA) Res.string.mdt_from else Res.string.mdt_paid_from),
                                accountNames[d.accountId] ?: "",
                            )
                            AmountRow(stringResource(Res.string.mdt_mode), d.method.name.lowercase().replaceFirstChar { it.uppercase() }.replace("Upi", "UPI"))
                            d.instrumentNumber?.let { AmountRow(stringResource(if (d.method == PaymentMethod.CHEQUE) Res.string.mdt_cheque_no else Res.string.mdt_reference), it) }
                        }
                        v.notes?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
                if (v.type.isPayment()) {
                    SectionHeader(stringResource(Res.string.mdt_settled_docs, stringResource(if (v.type == VoucherType.PAYMENT_IN) Res.string.mdt_invoices else Res.string.mdt_bills)))
                    if (allocations.isEmpty()) Text(stringResource(Res.string.mdt_none), style = MaterialTheme.typography.bodyMedium)
                    allocations.forEach { a -> AmountRow(names[a.invoiceVoucherId] ?: stringResource(Res.string.mdt_invoice), a.amount) }
                    AmountRow(stringResource(Res.string.mdt_on_account_advance), advance)
                    if (v.status == VoucherStatus.POSTED && advance > Money.ZERO && open.isNotEmpty()) {
                        val msgAdvanceAllocated = stringResource(Res.string.mdt_advance_allocated)
                        val errCouldNotAllocate = stringResource(Res.string.mdt_could_not_allocate)
                        PrimaryButton(stringResource(Res.string.mdt_settle_open_fifo, stringResource(if (v.type == VoucherType.PAYMENT_IN) Res.string.mdt_invoices else Res.string.mdt_bills)), {
                            scope.launch {
                                runCatching { AllocatePayment(repos.payments)(v.id, MoneyVouchers.fifo(open, advance), container.now()) }
                                    .onSuccess { messages?.show(msgAdvanceAllocated) }
                                    .onFailure { messages?.show(it.message ?: errCouldNotAllocate) }
                            }
                        }, Modifier.fillMaxWidth())
                    }
                }
                if (v.status == VoucherStatus.POSTED && app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.CANCEL_DELETE)) {
                    OutlinedButton(
                        onClick = { cancelOpen = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(Res.string.mdt_cancel_doc, stringResource(moneyTitle(v.type)).lowercase())) }
                }
                Spacer(Modifier.height(Spacing.xl))
            }
        }
    }

    if (cancelOpen) {
        var reason by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        val errReasonRequired = stringResource(Res.string.mdt_err_reason_required)
        val msgCancelled = stringResource(Res.string.mdt_cancelled)
        AlertDialog(
            onDismissRequest = { cancelOpen = false },
            title = { Text(stringResource(Res.string.mdt_cancel_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text(stringResource(Res.string.mdt_cancel_body))
                    FormField(stringResource(Res.string.mdt_cancel_reason_label), reason, { reason = it; error = null }, error = error)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (reason.isBlank()) { error = errReasonRequired; return@TextButton }
                    scope.launch {
                        runCatching { container.cancelVoucher(voucherId, reason.trim(), container.now()) }
                            .onSuccess { cancelOpen = false; messages?.show(msgCancelled) }
                            .onFailure { error = it.message }
                    }
                }) { Text(stringResource(Res.string.mdt_cancel_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { cancelOpen = false }) { Text(stringResource(Res.string.mdt_cancel_dismiss)) } },
        )
    }
}
