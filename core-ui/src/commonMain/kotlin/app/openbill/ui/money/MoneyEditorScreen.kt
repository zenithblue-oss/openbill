package app.openbill.ui.money

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.openbill.core.domain.model.Account
import app.openbill.core.domain.model.AccountCode
import app.openbill.core.domain.model.AccountType
import app.openbill.core.domain.model.AllocationRequest
import app.openbill.core.domain.model.OutstandingInvoice
import app.openbill.core.domain.model.PartyType
import app.openbill.core.domain.model.PaymentMethod
import app.openbill.ui.labelRes
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.domain.model.isPayment
import app.openbill.core.domain.usecase.MoneyVoucherInput
import app.openbill.core.domain.usecase.MoneyVouchers
import app.openbill.core.model.Money
import app.openbill.ui.AppContainer
import app.openbill.ui.notify.ErrorCode
import app.openbill.ui.notify.recorded
import app.openbill.ui.BackHandlerSlot
import app.openbill.ui.Session
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.components.AppTopBar
import app.openbill.ui.components.CenteredContent
import app.openbill.ui.components.DateField
import app.openbill.ui.components.DiscardChangesDialog
import app.openbill.ui.components.FormColumn
import app.openbill.ui.components.FormField
import app.openbill.ui.components.LocalAppMessages
import app.openbill.ui.components.PickerField
import app.openbill.ui.components.PickerSheet
import app.openbill.ui.components.PrimaryButton
import app.openbill.ui.components.SectionHeader
import app.openbill.ui.components.SelectableChip
import app.openbill.ui.components.pageGutter
import app.openbill.ui.format.Fmt
import app.openbill.ui.format.Parse
import app.openbill.ui.theme.Spacing
import app.openbill.core.domain.model.needsReference
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import app.openbill.ui.nav.AskBeforeLeaving
import app.openbill.ui.res.Res
import app.openbill.ui.res.med_account
import app.openbill.ui.res.med_account_exists
import app.openbill.ui.res.med_account_required
import app.openbill.ui.res.med_add
import app.openbill.ui.res.med_add_party_first
import app.openbill.ui.res.med_allocated_advance
import app.openbill.ui.res.med_allocated_more_than_amount
import app.openbill.ui.res.med_also_paid_by
import app.openbill.ui.res.med_amount
import app.openbill.ui.res.med_and_discount
import app.openbill.ui.res.med_auto_oldest_first
import app.openbill.ui.res.med_bank
import app.openbill.ui.res.med_bills
import app.openbill.ui.res.med_cancel
import app.openbill.ui.res.med_cash
import app.openbill.ui.res.med_category
import app.openbill.ui.res.med_category_placeholder
import app.openbill.ui.res.med_category_title
import app.openbill.ui.res.med_could_not_record
import app.openbill.ui.res.med_date
import app.openbill.ui.res.med_discard_message
import app.openbill.ui.res.med_date_due
import app.openbill.ui.res.med_enter_rupees_actually
import app.openbill.ui.res.med_err_check_allocated_amounts
import app.openbill.ui.res.med_err_choose_account
import app.openbill.ui.res.med_err_choose_account_each_mode
import app.openbill.ui.res.med_err_choose_category
import app.openbill.ui.res.med_err_choose_different_dest_account
import app.openbill.ui.res.med_err_choose_party
import app.openbill.ui.res.med_err_enter_amount_above_zero
import app.openbill.ui.res.med_err_enter_amount_above_zero_each_mode
import app.openbill.ui.res.med_err_enter_discount
import app.openbill.ui.res.med_err_enter_valid_gst
import app.openbill.ui.res.med_err_fx_settle
import app.openbill.ui.res.med_err_no_financial_year
import app.openbill.ui.res.med_exchange_diff_note
import app.openbill.ui.res.med_exchange_gain
import app.openbill.ui.res.med_exchange_loss
import app.openbill.ui.res.med_foreign_currency_invoice_supporting
import app.openbill.ui.res.med_from_account
import app.openbill.ui.res.med_input_gst_supporting
import app.openbill.ui.res.med_input_gst_to_claim
import app.openbill.ui.res.med_invoices
import app.openbill.ui.res.med_mode
import app.openbill.ui.res.med_name
import app.openbill.ui.res.med_name_required
import app.openbill.ui.res.med_new
import app.openbill.ui.res.med_new_expense_category
import app.openbill.ui.res.med_no_categories_employee
import app.openbill.ui.res.med_no_categories_manager
import app.openbill.ui.res.med_no_open_documents
import app.openbill.ui.res.med_notes
import app.openbill.ui.res.med_optional
import app.openbill.ui.res.med_paid
import app.openbill.ui.res.med_paid_from
import app.openbill.ui.res.med_paid_to
import app.openbill.ui.res.med_party
import app.openbill.ui.res.med_received
import app.openbill.ui.res.med_received_from
import app.openbill.ui.res.med_received_into
import app.openbill.ui.res.med_recorded
import app.openbill.ui.res.med_remove
import app.openbill.ui.res.med_save
import app.openbill.ui.res.med_saving
import app.openbill.ui.res.med_settle
import app.openbill.ui.res.med_settle_diff_gain_loss
import app.openbill.ui.res.med_settlement_discount
import app.openbill.ui.res.med_settlement_discount_supporting
import app.openbill.ui.res.med_split_add_mode
import app.openbill.ui.res.med_the_invoice
import app.openbill.ui.res.med_to_account
import app.openbill.ui.res.med_total
import app.openbill.ui.res.med_unnumbered
import org.jetbrains.compose.resources.StringResource
import app.openbill.ui.res.misc_ref_upi
import app.openbill.ui.res.misc_ref_card
import app.openbill.ui.res.misc_ref_cheque
import app.openbill.ui.res.misc_ref_bank
import app.openbill.ui.res.misc_ref_cash
import app.openbill.ui.res.misc_ref_missing_upi
import app.openbill.ui.res.misc_ref_missing_card
import app.openbill.ui.res.misc_ref_missing_cheque
import app.openbill.ui.res.misc_ref_missing_bank
import app.openbill.ui.res.misc_ref_missing_cash

/**
 * Records a payment in/out (with allocation to open invoices or bills; the rest stays on
 * account as an advance), an expense (category, optional input GST) or a contra transfer.
 */
@Composable
fun MoneyEditorScreen(
    container: AppContainer,
    session: Session,
    type: VoucherType,
    initialPartyId: String?,
    invoiceId: String?,
    onDone: (voucherId: String?) -> Unit,
    backHandler: BackHandlerSlot = { _, _ -> },
) {
    val firmId = session.firm.id
    val repos = container.repositories
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    val accounts by remember { repos.ledger.observeAccounts(firmId) }.collectAsState(initial = emptyList())
    val parties by remember { repos.parties.observeParties(firmId) }.collectAsState(initial = emptyList())
    LaunchedEffect(firmId) { runCatching { repos.ledger.ensureSystemAccounts(firmId, container.now()) } }
    val refRequired = session.settings.requirePaymentReference
    val moneyAccounts = accounts.filter { it.type.isMoney }
    val categories = accounts.filter { it.type == AccountType.EXPENSE && it.code == null }

    var partyId by rememberSaveable { mutableStateOf(initialPartyId) }
    var amount by rememberSaveable { mutableStateOf("") }
    var date by remember { mutableStateOf(container.today()) }
    var accountId by rememberSaveable { mutableStateOf<String?>(null) }
    var toAccountId by rememberSaveable { mutableStateOf<String?>(null) }
    var categoryId by rememberSaveable { mutableStateOf<String?>(null) }
    var gst by rememberSaveable { mutableStateOf("") }
    var method by rememberSaveable { mutableStateOf(PaymentMethod.CASH) }
    var refNo by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    var discount by rememberSaveable { mutableStateOf("") }
    var fxSettle by rememberSaveable { mutableStateOf(false) }
    var open by remember { mutableStateOf<List<OutstandingInvoice>>(emptyList()) }
    // Open invoices billed in a foreign currency (id to ISO code): only these settle an exchange difference.
    var fxInvoices by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    val alloc = remember { mutableStateMapOf<String, String>() }
    // Split tender: further modes for the same payment, each saved as its own payment voucher.
    val extra = remember { mutableStateListOf<Tender>() }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf<String?>(null) }
    var newCategory by remember { mutableStateOf<String?>(null) }
    // What "Record payment" on an invoice filled in; the user did not type it.
    var prefilled by rememberSaveable { mutableStateOf("") }
    val openedOn = remember { container.today() }
    /** How the user is leaving while the discard question is open. */
    var leaving by remember { mutableStateOf<(() -> Unit)?>(null) }
    val chosen = partyId != initialPartyId || date != openedOn || accountId != null || toAccountId != null || categoryId != null ||
        method != PaymentMethod.CASH || fxSettle || extra.isNotEmpty()
    val dirty = !busy && (chosen || hasTypedMoney(listOf(amount) + alloc.values, prefilled, listOf(gst, refNo, notes, discount)))
    val close = { onDone(null) }
    val requestClose = { if (dirty) leaving = close else if (!busy) close() }
    backHandler(true) { requestClose() }
    AskBeforeLeaving(dirty) { go -> leaving = { close(); go() } }

    val account = moneyAccounts.firstOrNull { it.id == accountId }
        ?: moneyAccounts.firstOrNull { it.code == AccountCode.CASH }
    val party = parties.firstOrNull { it.id == partyId }
    val amountMoney = Parse.money(amount)?.let { a -> extra.fold(a) { t, x -> t + (Parse.money(x.amount) ?: Money.ZERO) } }
    val allocated = alloc.values.fold(Money.ZERO) { t, s -> t + (Parse.money(s) ?: Money.ZERO) }
    // The one foreign-currency invoice this payment settles, when that is all it allocates to.
    val fxTarget = alloc.filterValues { (Parse.money(it) ?: Money.ZERO) > Money.ZERO }.keys.singleOrNull()
        ?.takeIf { it in fxInvoices && extra.isEmpty() }?.let { id -> open.firstOrNull { it.voucherId == id } }

    LaunchedEffect(partyId) {
        alloc.clear()
        val pid = partyId
        open = if (pid != null && type.isPayment()) {
            runCatching { repos.payments.outstandingInvoices(firmId, pid, MoneyVouchers.invoiceTypeFor(type)) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        fxInvoices = open.mapNotNull { o -> runCatching { repos.vouchers.findVoucher(o.voucherId)?.currency }.getOrNull()?.let { o.voucherId to it } }.toMap()
        open.firstOrNull { it.voucherId == invoiceId }?.let { inv ->
            alloc[inv.voucherId] = inv.outstanding.format()
            prefilled = inv.outstanding.format()
            if (amount.isBlank()) amount = prefilled
        }
    }

    fun autoAllocate() {
        alloc.clear()
        val disc = Parse.money(discount)?.takeIf { it > Money.ZERO && type.isPayment() } ?: Money.ZERO
        MoneyVouchers.fifo(open, (amountMoney ?: Money.ZERO) + disc).forEach { alloc[it.invoiceVoucherId] = it.amount.format() }
    }

    val errFxSettle = stringResource(Res.string.med_err_fx_settle)
    val errEnterDiscount = stringResource(Res.string.med_err_enter_discount)
    val errEnterAmountAboveZero = stringResource(Res.string.med_err_enter_amount_above_zero)
    val errChooseAccount = stringResource(Res.string.med_err_choose_account)
    val errNoFinancialYear = stringResource(Res.string.med_err_no_financial_year)
    val errChooseParty = stringResource(Res.string.med_err_choose_party)
    val errChooseCategory = stringResource(Res.string.med_err_choose_category)
    val errChooseDifferentDestAccount = stringResource(Res.string.med_err_choose_different_dest_account)
    val errEnterValidGst = stringResource(Res.string.med_err_enter_valid_gst)
    val errCheckAllocatedAmounts = stringResource(Res.string.med_err_check_allocated_amounts)
    val errEnterAmountAboveZeroEachMode = stringResource(Res.string.med_err_enter_amount_above_zero_each_mode)
    val errChooseAccountEachMode = stringResource(Res.string.med_err_choose_account_each_mode)
    val errCouldNotRecord = stringResource(Res.string.med_could_not_record)
    val refMissingMessages = PaymentMethod.entries.associateWith { m -> stringResource(refMissing(m)) }

    fun submit() {
        val fx = fxTarget.takeIf { fxSettle && type.isPayment() }
        if (fxSettle && type.isPayment() && fx == null) { error = errFxSettle; return }
        val disc = if (discount.isBlank() || !type.isPayment() || fx != null) Money.ZERO else Parse.money(discount)?.takeIf { it >= Money.ZERO } ?: run { error = errEnterDiscount; return }
        // With a settlement discount the amount may be left blank: the balance is written off.
        val discountOnly = disc > Money.ZERO && extra.isEmpty() && (amount.isBlank() || Parse.money(amount) == Money.ZERO)
        if (!discountOnly) Parse.money(amount)?.takeIf { it > Money.ZERO } ?: run { error = errEnterAmountAboveZero; return }
        val acc = account ?: run { error = errChooseAccount; return }
        val fy = session.financialYearFor(date) ?: run { error = errNoFinancialYear; return }
        if (type.isPayment() && party == null) { error = errChooseParty; return }
        if (type == VoucherType.EXPENSE && categoryId == null) { error = errChooseCategory; return }
        if (type == VoucherType.CONTRA && (toAccountId == null || toAccountId == acc.id)) { error = errChooseDifferentDestAccount; return }
        if (method.needsReference(refRequired) && refNo.isBlank()) { error = refMissingMessages[method]; return }
        val tax = Parse.money(gst) ?: run { error = errEnterValidGst; return }
        val requests = alloc.mapNotNull { (id, s) -> Parse.money(s)?.takeIf { it > Money.ZERO }?.let { AllocationRequest(id, it) } }
        if (alloc.values.any { Parse.money(it) == null }) { error = errCheckAllocatedAmounts; return }
        val tenders = listOf(Tender(amount, acc.id, method, refNo)) + extra
        val amounts = if (discountOnly) listOf(Money.ZERO) else tenders.map { t -> Parse.money(t.amount)?.takeIf { it > Money.ZERO } ?: run { error = errEnterAmountAboveZeroEachMode; return } }
        tenders.forEach { t ->
            if (t.accountId == null) { error = errChooseAccountEachMode; return }
            if (t.method.needsReference(refRequired) && t.ref.isBlank()) { error = refMissingMessages[t.method]; return }
        }
        val split = try {
            if (fx != null) {
                MoneyVouchers.exchangeDifference(fx.outstanding, amounts.first())
                listOf(emptyList())
            } else {
                MoneyVouchers.splitWithDiscount(requests, open, amounts, disc)
            }
        } catch (e: IllegalArgumentException) {
            error = e.message; return
        }
        busy = true
        error = null
        val ids = tenders.map { container.newId() }
        val id = ids.first()
        scope.launch {
            runCatching { repos.transaction {
                val discountAccountId = when {
                    fx != null -> MoneyVouchers.exchangeAccount(repos.ledger, firmId, container::newId, container.now()).id
                    disc > Money.ZERO -> MoneyVouchers.discountAccount(repos.ledger, firmId, type, container::newId, container.now()).id
                    else -> null
                }
                tenders.take(amounts.size).forEachIndexed { i, t ->
                MoneyVouchers(repos.vouchers, repos.payments, repos.ledger, container.postVoucher).record(
                    MoneyVoucherInput(
                        type = type,
                        id = ids[i],
                        firmId = firmId,
                        financialYearId = fy.id,
                        stateCode = session.firm.stateCode,
                        date = date,
                        amount = amounts[i],
                        accountId = t.accountId!!,
                        method = t.method,
                        partyId = partyId.takeIf { type.isPayment() },
                        ledgerAccountId = if (type == VoucherType.EXPENSE) categoryId else toAccountId.takeIf { type == VoucherType.CONTRA },
                        inputTax = if (type == VoucherType.EXPENSE) tax else Money.ZERO,
                        instrumentNumber = t.ref.trim().takeIf { it.isNotEmpty() && t.method != PaymentMethod.CASH },
                        instrumentDate = date.takeIf { t.method == PaymentMethod.CHEQUE || t.method == PaymentMethod.BANK },
                        notes = notes,
                        allocations = split[i],
                        discount = if (i == 0) disc else Money.ZERO,
                        discountAccountId = discountAccountId.takeIf { i == 0 },
                        exchangeInvoiceId = fx?.voucherId,
                    ),
                    container.now(),
                )
            } } }.recorded(container, ErrorCode.POST_DOCUMENT).onSuccess {
                messages?.show(getString(Res.string.med_recorded, getString(moneyTitle(type))))
                onDone(id)
            }.onFailure { e ->
                busy = false
                error = e.message ?: errCouldNotRecord
            }
        }
    }

    Scaffold(topBar = { AppTopBar(stringResource(moneyTitle(type)), onBack = { requestClose() }) }) { padding ->
        CenteredContent(Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) {
            FormColumn(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = pageGutter, vertical = Spacing.sm)) {
                if (type.isPayment()) {
                    PickerField(stringResource(if (type == VoucherType.PAYMENT_IN) Res.string.med_received_from else Res.string.med_paid_to), party?.name.orEmpty(), { pick = "party" })
                }
                if (type == VoucherType.EXPENSE) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PickerField(stringResource(Res.string.med_category), categories.firstOrNull { it.id == categoryId }?.name.orEmpty(), { pick = "category" }, Modifier.weight(1f))
                        if (app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.MANAGE_MASTERS)) {
                            TextButton(onClick = { newCategory = "" }) { Text(stringResource(Res.string.med_new)) }
                        }
                    }
                }
                FormField(stringResource(Res.string.med_amount), amount, { amount = it; error = null }, keyboardType = KeyboardType.Decimal, prefix = "₹")
                if (type == VoucherType.EXPENSE) {
                    FormField(
                        stringResource(Res.string.med_input_gst_to_claim),
                        gst,
                        { gst = it },
                        keyboardType = KeyboardType.Decimal,
                        prefix = "₹",
                        supporting = stringResource(Res.string.med_input_gst_supporting),
                    )
                }
                DateField(stringResource(Res.string.med_date), date, { date = it })
                PickerField(
                    stringResource(
                        when (type) {
                            VoucherType.PAYMENT_IN -> Res.string.med_received_into
                            VoucherType.CONTRA -> Res.string.med_from_account
                            else -> Res.string.med_paid_from
                        }
                    ),
                    account?.name.orEmpty(),
                    { pick = "account" },
                )
                if (type == VoucherType.CONTRA) {
                    PickerField(stringResource(Res.string.med_to_account), moneyAccounts.firstOrNull { it.id == toAccountId }?.name.orEmpty(), { pick = "to" })
                }
                SectionHeader(stringResource(Res.string.med_mode))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    PaymentMethod.entries.forEach { m ->
                        SelectableChip(stringResource(m.labelRes()), method == m, { method = m })
                    }
                }
                if (method != PaymentMethod.CASH) FormField(stringResource(refLabel(method)) + if (method.needsReference(refRequired)) " *" else " " + stringResource(Res.string.med_optional), refNo, { refNo = it; error = null })
                if (type.isPayment()) {
                    extra.forEachIndexed { i, t ->
                        SectionHeader(stringResource(Res.string.med_also_paid_by)) { TextButton(onClick = { extra.removeAt(i) }) { Text(stringResource(Res.string.med_remove)) } }
                        FormField(stringResource(Res.string.med_amount), t.amount, { v -> extra[i] = t.copy(amount = v); error = null }, keyboardType = KeyboardType.Decimal, prefix = "₹")
                        PickerField(stringResource(Res.string.med_account_required), moneyAccounts.firstOrNull { it.id == t.accountId }?.name.orEmpty(), { pick = "tender:$i" })
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            PaymentMethod.entries.forEach { m ->
                                SelectableChip(stringResource(m.labelRes()), t.method == m, { extra[i] = t.copy(method = m, accountId = (if (m == PaymentMethod.CASH) moneyAccounts.firstOrNull { it.type == AccountType.CASH } else moneyAccounts.firstOrNull { it.type == AccountType.BANK })?.id ?: t.accountId) })
                            }
                        }
                        if (t.method != PaymentMethod.CASH) FormField(stringResource(refLabel(t.method)) + if (t.method.needsReference(refRequired)) " *" else " " + stringResource(Res.string.med_optional), t.ref, { v -> extra[i] = t.copy(ref = v); error = null })
                    }
                    TextButton(onClick = { extra.add(Tender(accountId = account?.id)) }) { Text(stringResource(Res.string.med_split_add_mode)) }
                    if (extra.isNotEmpty()) Text(stringResource(Res.string.med_total, Fmt.inr(amountMoney ?: Money.ZERO)), style = MaterialTheme.typography.titleMedium)
                }
                FormField(stringResource(Res.string.med_notes), notes, { notes = it }, singleLine = false)

                if (type.isPayment() && open.isNotEmpty()) {
                    SectionHeader(stringResource(Res.string.med_settle, stringResource(if (type == VoucherType.PAYMENT_IN) Res.string.med_invoices else Res.string.med_bills))) {
                        TextButton(onClick = { autoAllocate() }) { Text(stringResource(Res.string.med_auto_oldest_first)) }
                    }
                    open.forEach { inv ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(inv.number ?: stringResource(Res.string.med_unnumbered), style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    stringResource(Res.string.med_date_due, Fmt.date(inv.date), Fmt.inr(inv.outstanding)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            OutlinedTextField(
                                value = alloc[inv.voucherId].orEmpty(),
                                onValueChange = { alloc[inv.voucherId] = it; error = null },
                                singleLine = true,
                                prefix = { Text("₹") },
                                placeholder = { Text("0") },
                                modifier = Modifier.width(140.dp),
                            )
                        }
                    }
                    // Allocations above the money are covered by the settlement discount.
                    val disc = Parse.money(discount)?.takeIf { it > Money.ZERO } ?: Money.ZERO
                    val paidIn = amountMoney ?: Money.ZERO
                    val advance = paidIn - allocated + minOf(maxOf(allocated - paidIn, Money.ZERO), disc)
                    // Settling an exchange difference: the switch below explains the difference instead.
                    if (!(fxSettle && fxTarget != null)) Text(
                        if (advance < Money.ZERO) stringResource(Res.string.med_allocated_more_than_amount, Fmt.inr(allocated)) + (if (disc > Money.ZERO) " " + stringResource(Res.string.med_and_discount) else "")
                        else stringResource(Res.string.med_allocated_advance, Fmt.inr(allocated), Fmt.inr(advance)),
                        color = if (advance < Money.ZERO) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (fxTarget != null) {
                        val note = amountMoney?.takeIf { it > Money.ZERO }?.let { paid ->
                            runCatching { MoneyVouchers.exchangeDifference(fxTarget.outstanding, paid) }.fold(
                                { d ->
                                    val size = Fmt.inr(if (d < Money.ZERO) -d else d)
                                    stringResource(if (MoneyVouchers.isExchangeGain(type, d)) Res.string.med_exchange_gain else Res.string.med_exchange_loss) +
                                        " " + stringResource(Res.string.med_exchange_diff_note, size, app.openbill.core.domain.model.EXCHANGE_GAIN_LOSS, fxTarget.number ?: stringResource(Res.string.med_the_invoice), fxInvoices[fxTarget.voucherId].orEmpty())
                                },
                                { it.message },
                            )
                        }
                        app.openbill.ui.inventory.SwitchRow(
                            stringResource(Res.string.med_settle_diff_gain_loss),
                            if (fxSettle) note ?: stringResource(Res.string.med_enter_rupees_actually, stringResource(if (type == VoucherType.PAYMENT_IN) Res.string.med_received else Res.string.med_paid))
                            else stringResource(Res.string.med_foreign_currency_invoice_supporting),
                            fxSettle,
                            { fxSettle = it; error = null },
                        )
                    }
                    val discountLedger = if (type == VoucherType.PAYMENT_IN) MoneyVouchers.DISCOUNT_ALLOWED else MoneyVouchers.DISCOUNT_RECEIVED
                    // It writes off a balance, so the repository wants price rights for it.
                    val canDiscount = app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.MANAGE_MASTERS)
                    if (canDiscount && !(fxSettle && fxTarget != null)) FormField(
                        stringResource(Res.string.med_settlement_discount),
                        discount,
                        { discount = it; error = null },
                        keyboardType = KeyboardType.Decimal,
                        prefix = "₹",
                        supporting = stringResource(
                            Res.string.med_settlement_discount_supporting,
                            stringResource(if (type == VoucherType.PAYMENT_IN) Res.string.med_invoices else Res.string.med_bills),
                            discountLedger,
                        ),
                    )
                } else if (type.isPayment() && party != null) {
                    Text(
                        stringResource(Res.string.med_no_open_documents, stringResource(if (type == VoucherType.PAYMENT_IN) Res.string.med_invoices else Res.string.med_bills)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Spacer(Modifier.height(Spacing.sm))
                PrimaryButton(stringResource(Res.string.med_save), { submit() }, Modifier.fillMaxWidth(), busy = busy, busyText = stringResource(Res.string.med_saving))
                Spacer(Modifier.height(Spacing.xl))
            }
        }
    }

    val cashLabel = stringResource(Res.string.med_cash)
    val bankLabel = stringResource(Res.string.med_bank)
    when (pick) {
        "party" -> PickerSheet(
            title = stringResource(Res.string.med_party),
            options = parties.sortedBy { (it.type == PartyType.SUPPLIER) == (type == VoucherType.PAYMENT_IN) },
            label = { it.name },
            supporting = { it.phone },
            selected = { it.id == partyId },
            key = { it.id },
            searchable = true,
            emptyText = stringResource(Res.string.med_add_party_first),
            onSelect = { partyId = it.id; pick = null },
            onDismiss = { pick = null },
        )
        "account", "to" -> PickerSheet(
            title = stringResource(Res.string.med_account),
            options = if (pick == "to") moneyAccounts.filter { it.id != account?.id } else moneyAccounts,
            label = { it.name },
            supporting = { if (it.type == AccountType.CASH) cashLabel else bankLabel },
            selected = { it.id == (if (pick == "to") toAccountId else account?.id) },
            key = { it.id },
            onSelect = { a: Account -> if (pick == "to") toAccountId = a.id else accountId = a.id; pick = null },
            onDismiss = { pick = null },
        )
        "category" -> PickerSheet(
            title = stringResource(Res.string.med_category_title),
            options = categories,
            label = { it.name },
            selected = { it.id == categoryId },
            key = { it.id },
            emptyText = if (app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.MANAGE_MASTERS)) stringResource(Res.string.med_no_categories_manager)
            else stringResource(Res.string.med_no_categories_employee),
            onSelect = { categoryId = it.id; pick = null },
            onDismiss = { pick = null },
        )
        else -> pick?.removePrefix("tender:")?.toIntOrNull()?.takeIf { it in extra.indices }?.let { i -> PickerSheet(
            title = stringResource(Res.string.med_account),
            options = moneyAccounts,
            label = { it.name },
            supporting = { if (it.type == AccountType.CASH) cashLabel else bankLabel },
            selected = { it.id == extra[i].accountId },
            key = { it.id },
            onSelect = { a: Account -> extra[i] = extra[i].copy(accountId = a.id); pick = null },
            onDismiss = { pick = null },
        ) }
    }
    leaving?.let { leave ->
        DiscardChangesDialog(
            message = stringResource(Res.string.med_discard_message),
            onDiscard = { leaving = null; leave() },
            onKeepEditing = { leaving = null },
        )
    }
    newCategory?.let { text ->
        val errCatNameRequired = stringResource(Res.string.med_name_required)
        val errCatAccountExists = stringResource(Res.string.med_account_exists)
        var catError by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { newCategory = null },
            title = { Text(stringResource(Res.string.med_new_expense_category)) },
            text = { FormField(stringResource(Res.string.med_name), text, { newCategory = it; catError = null }, error = catError, placeholder = stringResource(Res.string.med_category_placeholder)) },
            confirmButton = {
                TextButton(onClick = {
                    val n = text.trim()
                    if (n.isEmpty()) { catError = errCatNameRequired; return@TextButton }
                    val now = container.now()
                    val a = Account(container.newId(), firmId, n, AccountType.EXPENSE, createdAt = now, updatedAt = now)
                    scope.launch {
                        runCatching { repos.ledger.saveAccount(a) }
                            .onSuccess { categoryId = a.id; newCategory = null }
                            .onFailure { catError = errCatAccountExists }
                    }
                }) { Text(stringResource(Res.string.med_add)) }
            },
            dismissButton = { TextButton(onClick = { newCategory = null }) { Text(stringResource(Res.string.med_cancel)) } },
        )
    }
}

/** Whether the user typed something into a money form: [amounts] may hold the [prefilled] balance of an invoice. */
internal fun hasTypedMoney(amounts: List<String>, prefilled: String, other: List<String>): Boolean =
    other.any { it.isNotBlank() } || amounts.any { it.isNotBlank() && it != prefilled }

internal fun refLabel(m: PaymentMethod): StringResource = when (m) {
    PaymentMethod.UPI -> Res.string.misc_ref_upi
    PaymentMethod.CARD -> Res.string.misc_ref_card
    PaymentMethod.CHEQUE -> Res.string.misc_ref_cheque
    PaymentMethod.BANK -> Res.string.misc_ref_bank
    PaymentMethod.CASH -> Res.string.misc_ref_cash
}

/** "Enter the …" message for a missing reference; keeps "UPI"/"UTR" in capitals. */
private fun refMissing(m: PaymentMethod): StringResource = when (m) {
    PaymentMethod.UPI -> Res.string.misc_ref_missing_upi
    PaymentMethod.CARD -> Res.string.misc_ref_missing_card
    PaymentMethod.CHEQUE -> Res.string.misc_ref_missing_cheque
    PaymentMethod.BANK -> Res.string.misc_ref_missing_bank
    PaymentMethod.CASH -> Res.string.misc_ref_missing_cash
}

private data class Tender(val amount: String = "", val accountId: String? = null, val method: PaymentMethod = PaymentMethod.UPI, val ref: String = "")
