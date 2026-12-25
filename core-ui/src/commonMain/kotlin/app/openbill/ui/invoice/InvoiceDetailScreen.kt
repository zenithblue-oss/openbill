package app.openbill.ui.invoice

import app.openbill.ui.docLabels
import app.openbill.ui.labelRes
import app.openbill.core.domain.model.AccountCode
import androidx.compose.foundation.clickable
import androidx.compose.material3.ListItem
import androidx.compose.runtime.produceState
import androidx.compose.ui.semantics.Role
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.openbill.core.domain.model.Party
import app.openbill.core.domain.model.Voucher
import app.openbill.core.domain.model.VoucherLine
import app.openbill.core.domain.model.VoucherStatus
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.domain.model.OrderFulfilment
import app.openbill.core.domain.model.Orders
import app.openbill.core.domain.model.isOrder
import app.openbill.core.domain.model.orderTarget
import app.openbill.core.model.Quantity
import app.openbill.ui.recurring.RecurringScheduleDialog
import app.openbill.ui.AppContainer
import app.openbill.ui.notify.ErrorCode
import app.openbill.ui.notify.recorded
import app.openbill.core.domain.usecase.duplicateAsDraft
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
import app.openbill.ui.format.AmountInWords
import app.openbill.ui.format.Fmt
import app.openbill.core.model.Money
import app.openbill.ui.pdf.InvoicePdf
import app.openbill.ui.pdf.withUpiLink
import app.openbill.ui.theme.Spacing
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import app.openbill.ui.res.Res
import app.openbill.ui.res.invd_could_not_create_pdf
import app.openbill.ui.res.invd_paid_in_full
import app.openbill.ui.res.invd_could_not_prepare_message
import app.openbill.ui.res.invd_draft_doc
import app.openbill.ui.res.invd_share_pdf
import app.openbill.ui.res.invd_no_party
import app.openbill.ui.res.invd_gstin_value
import app.openbill.ui.res.invd_unregistered_no_gstin
import app.openbill.ui.res.invd_date
import app.openbill.ui.res.invd_place_of_supply
import app.openbill.ui.res.invd_tax
import app.openbill.ui.res.invd_cgst_sgst_intra_state
import app.openbill.ui.res.invd_igst_inter_state
import app.openbill.ui.res.invd_reverse_charge
import app.openbill.ui.res.invd_reverse_charge_yes
import app.openbill.ui.res.invd_no_reason_recorded
import app.openbill.ui.res.invd_cancelled_reason
import app.openbill.ui.res.invd_closed_on_rest_not_delivered
import app.openbill.ui.res.invd_line_short_closed
import app.openbill.ui.res.invd_note_prefix
import app.openbill.ui.res.invd_items_count
import app.openbill.ui.res.invd_totals
import app.openbill.ui.res.invd_discount
import app.openbill.ui.res.invd_taxable_value
import app.openbill.ui.res.invd_items_taxable_value
import app.openbill.ui.res.invd_cgst
import app.openbill.ui.res.invd_sgst
import app.openbill.ui.res.invd_igst
import app.openbill.ui.res.invd_cess
import app.openbill.ui.res.invd_less_gst_on_reverse_charge
import app.openbill.ui.res.invd_gst
import app.openbill.ui.res.invd_round_off
import app.openbill.ui.res.invd_total
import app.openbill.ui.res.invd_total_inr
import app.openbill.ui.res.invd_total_in_currency
import app.openbill.ui.res.invd_exchange_rate_note
import app.openbill.ui.res.invd_notes
import app.openbill.ui.res.invd_view_pdf
import app.openbill.ui.res.invd_preparing_pdf
import app.openbill.ui.res.invd_send_by_sms
import app.openbill.ui.res.invd_sms_to
import app.openbill.ui.res.invd_email_with_pdf
import app.openbill.ui.res.invd_edit_draft
import app.openbill.ui.res.invd_cancel_doc
import app.openbill.ui.res.invd_restore_doc
import app.openbill.ui.res.invd_could_not_duplicate
import app.openbill.ui.res.invd_duplicate_as_new_draft
import app.openbill.ui.res.invd_draft_moved_to_recycle_bin
import app.openbill.ui.res.invd_could_not_delete
import app.openbill.ui.res.invd_delete_draft
import app.openbill.ui.res.invd_convert_to_invoice
import app.openbill.ui.res.invd_convert_to_purchase_bill
import app.openbill.ui.res.invd_close_remaining
import app.openbill.ui.res.invd_convert_to_sales_order
import app.openbill.ui.res.invd_converted_to
import app.openbill.ui.res.invd_draft_parentheses
import app.openbill.ui.res.invd_invoices_from_this_order
import app.openbill.ui.res.invd_bills_from_this_order
import app.openbill.ui.res.invd_draft
import app.openbill.ui.res.invd_conversion_headline
import app.openbill.ui.res.invd_conversion_supporting
import app.openbill.ui.res.invd_open_doc
import app.openbill.ui.res.invd_draft_lower
import app.openbill.ui.res.invd_repeat_on_schedule
import app.openbill.ui.res.invd_balance_due
import app.openbill.ui.res.invd_record_payment_received
import app.openbill.ui.res.invd_record_payment_made
import app.openbill.ui.res.invd_return_to_supplier_debit_note
import app.openbill.ui.res.invd_sales_return_credit_note
import app.openbill.ui.res.invd_close_pending_title
import app.openbill.ui.res.invd_invoiced
import app.openbill.ui.res.invd_billed
import app.openbill.ui.res.invd_close_order_warning
import app.openbill.ui.res.invd_line_pending_qty
import app.openbill.ui.res.invd_draft_conversions_warning
import app.openbill.ui.res.invd_note_optional
import app.openbill.ui.res.invd_note_supporting
import app.openbill.ui.res.invd_order_closed
import app.openbill.ui.res.invd_could_not_close_order
import app.openbill.ui.res.invd_keep_open
import app.openbill.ui.res.invd_cancel_doc_title
import app.openbill.ui.res.invd_cancel_doc_message_issue_only
import app.openbill.ui.res.invd_cancel_doc_message_posting
import app.openbill.ui.res.invd_reason_required
import app.openbill.ui.res.invd_reason_is_required
import app.openbill.ui.res.invd_doc_cancelled
import app.openbill.ui.res.invd_could_not_cancel
import app.openbill.ui.res.invd_keep
import app.openbill.ui.res.invd_schedule_saved_message
import app.openbill.ui.res.invd_restore_document_title
import app.openbill.ui.res.invd_restore_document_message
import app.openbill.ui.res.invd_restored
import app.openbill.ui.res.invd_could_not_restore
import app.openbill.ui.res.invd_restore
import app.openbill.ui.res.invd_keep_cancelled
import app.openbill.ui.res.invd_discount_currency
import app.openbill.ui.res.invd_value_in_rupees
import app.openbill.ui.res.invd_free_qty
import app.openbill.ui.res.invd_input_tax_credit
import app.openbill.ui.res.invd_itc_not_claimed
import app.openbill.ui.res.invd_gst_rate_incl
import app.openbill.ui.res.invd_gst_rate
import app.openbill.ui.res.invd_hsn_sac
import app.openbill.ui.res.invd_batch
import app.openbill.ui.res.ied_expiry
import app.openbill.ui.res.item_serial_imei
import app.openbill.ui.res.invd_billed_qty
import app.openbill.ui.res.invd_done
import app.openbill.ui.res.invd_short_closed_qty
import app.openbill.ui.res.invd_pending_qty
import app.openbill.ui.res.invd_could_not_do_that
import app.openbill.ui.res.invd_attachments_count
import app.openbill.ui.res.invd_removed_attachment
import app.openbill.ui.res.invd_remove
import app.openbill.ui.res.invd_remove_attachment_text
import app.openbill.ui.res.invd_remove_attachment_title
import app.openbill.ui.res.invd_attach_image_or_pdf

/** Unit symbol for each catalogue item used on the voucher (custom lines have none). */
suspend fun unitsByItem(container: AppContainer, session: Session, lines: List<VoucherLine>): Map<String, String> {
    val repos = container.repositories
    val units = repos.catalog.observeUnits(session.firm.id).first().associate { it.id to it.symbol }
    return lines.mapNotNull { it.itemId }.distinct().mapNotNull { id ->
        repos.catalog.findItem(id)?.let { item -> units[item.unitId]?.let { id to it } }
    }.toMap()
}

/** Resolves units and party for a stored voucher and builds the printable document. */
suspend fun buildInvoiceDocument(container: AppContainer, session: Session, voucher: Voucher): InvoiceDocument {
    val repos = container.repositories
    val party = voucher.partyId?.let { repos.parties.findParty(it) }
    val firm = repos.firms.findFirm(session.firm.id) ?: session.firm
    // Custom item fields print after the line description when the business turns it on.
    val printed = if (!session.settings.printItemFields) voucher else voucher.copy(
        lines = voucher.lines.map { line ->
            val fields = line.itemId?.let { repos.catalog.findItem(it) }?.customFields.orEmpty()
                .filter { it.label in session.settings.itemFieldLabels && it.value.isNotBlank() }
            if (fields.isEmpty()) line else line.copy(description = line.description + " (" + fields.joinToString("; ") { "${it.label}: ${it.value}" } + ")")
        },
    )
    val upi = container.invoiceStyles.style(firm.id).value.options.upiId.trim()
    val payable = voucher.type in setOf(VoucherType.SALE, VoucherType.PROFORMA) && voucher.status != VoucherStatus.CANCELLED && voucher.currency == null
    val built = InvoiceDocument.build(printed, firm, session.settings, party, unitsByItem(container, session, voucher.lines)).let { d ->
        // The link and QR ask for what is still due, not the total.
        val due = if (voucher.type == VoucherType.SALE && voucher.status == VoucherStatus.POSTED) repos.payments.invoiceOutstanding(voucher.id).paise else d.grandTotalPaise
        if (payable) d.withUpiLink(upi, due) else d
    }
    // A short-closed order prints when and what was closed, and why.
    val doc = voucher.shortClosedAt?.let { at ->
        val closed = Orders.shortClosed(voucher, repos.vouchers.observeConversions(voucher.id).first())
        built.copy(
            details = built.details + listOfNotNull(
                "Short-closed on" to Fmt.date(at.toLocalDateTime(container.timeZone).date),
                closed.takeIf { it.isNotEmpty() }?.let { c -> "Not delivered" to voucher.lines.filter { it.id in c }.joinToString("; ") { "${it.description} ${Fmt.qty(c.getValue(it.id))}" } },
                voucher.shortCloseNote?.let { "Close note" to it },
            ),
        )
    } ?: built
    if (party == null || voucher.status != VoucherStatus.POSTED || !container.invoiceStyles.style(firm.id).value.options.showPartyBalance) return doc
    val current = repos.ledger.partyBalance(firm.id, party.id, voucher.date).net
    // This voucher's own receivable/payable lines, not the firm's whole movement history.
    val control = listOfNotNull(repos.ledger.findAccount(firm.id, AccountCode.AR), repos.ledger.findAccount(firm.id, AccountCode.AP)).map { it.id }.toSet()
    val effect = repos.ledger.journalEntriesForVoucher(voucher.id)
        .filter { it.accountId in control }.fold(Money.ZERO) { a, e -> a + e.debit - e.credit }
    fun drCr(m: Money) = Fmt.inr(if (m < Money.ZERO) -m else m) + if (m < Money.ZERO) " Cr" else " Dr"
    return doc.copy(partyBalance = "Previous balance ${drCr(current - effect)} · Current balance ${drCr(current)}")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvoiceDetailScreen(
    container: AppContainer,
    session: Session,
    voucherId: String,
    onBack: () -> Unit,
    onEditDraft: (String) -> Unit,
    onViewPdf: (String) -> Unit = {},
    onReturn: (String) -> Unit = {},
    /** Quotation/proforma/challan/order to a new document of the given type. */
    onConvert: (String, VoucherType) -> Unit = { _, _ -> },
    onRecordPayment: (Voucher) -> Unit = {},
    onOpen: (String) -> Unit = {},
    onRecurring: () -> Unit = {},
) {
    val outstanding by remember(voucherId) { container.repositories.payments.observeInvoiceOutstanding(voucherId) }
        .collectAsState(initial = null)
    val voucher by remember(voucherId) { container.repositories.vouchers.observeVoucher(voucherId) }.collectAsState(initial = null)
    val conversions by remember(voucherId) { container.repositories.vouchers.observeConversions(voucherId) }.collectAsState(initial = emptyList())
    val converted = conversions.firstOrNull { it.status != VoucherStatus.CANCELLED && it.type != VoucherType.CREDIT_NOTE && it.type != VoucherType.DEBIT_NOTE }
    var recurringOpen by remember { mutableStateOf(false) }
    var party by remember { mutableStateOf<Party?>(null) }
    var units by remember { mutableStateOf(emptyMap<String, String>()) }
    var cancelOpen by remember { mutableStateOf(false) }
    var shortCloseOpen by remember { mutableStateOf(false) }
    var restoreOf by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    LaunchedEffect(voucher?.partyId) {
        party = voucher?.partyId?.let { container.repositories.parties.findParty(it) }
    }
    LaunchedEffect(voucher?.lines) {
        voucher?.let { v -> units = runCatching { unitsByItem(container, session, v.lines) }.getOrDefault(emptyMap()) }
    }

    fun share(v: Voucher) {
        busy = true
        scope.launch {
            runCatching { InvoicePdf.share(container, session.firm.id, buildInvoiceDocument(container, session, v)) }.recorded(container, ErrorCode.EXPORT_PDF)
                .onSuccess { msg -> msg?.let { messages?.show(it) } }
                .onFailure { messages?.show(getString(Res.string.invd_could_not_create_pdf, it.message.orEmpty())) }
            busy = false
        }
    }

    // SMS or email in the user's own app: amount, balance still due, due date and a UPI link for that balance.
    fun send(v: Voucher, email: Boolean) {
        busy = true
        scope.launch {
            runCatching {
                val doc = buildInvoiceDocument(container, session, v)
                val due = outstanding?.takeIf { v.type == VoucherType.SALE && v.status == VoucherStatus.POSTED }
                val balance = due?.takeIf { it.paise != doc.grandTotalPaise }?.let { if (it.paise <= 0) getString(Res.string.invd_paid_in_full) else Fmt.inr(it) }
                val pdf = if (email) doc.fileStem to InvoicePdf.layout(container, session.firm.id, doc) else null
                container.platform.composeMessage(email, if (email) party?.email else party?.phone, "${doc.title} ${doc.number}", doc.messageText(balance), pdf)
            }.onSuccess { msg -> msg?.let { messages?.show(it) } }
                .onFailure { messages?.show(getString(Res.string.invd_could_not_prepare_message, it.message.orEmpty())) }
            busy = false
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            AppTopBar(voucher?.number ?: stringResource(Res.string.invd_draft_doc, stringResource(docLabels(voucher?.type ?: app.openbill.core.domain.model.VoucherType.SALE).noun)), onBack = onBack, scrollBehavior = scrollBehavior) {
                voucher?.let { v ->
                    IconButton(onClick = { share(v) }, enabled = !busy) { Icon(Icons.Filled.Share, contentDescription = stringResource(Res.string.invd_share_pdf)) }
                }
            }
        },
        snackbarHost = { AppSnackbarHost() },
    ) { padding ->
        val v = voucher
        if (v == null) {
            LoadingState(Modifier.padding(padding))
            return@Scaffold
        }
        val summary = remember(v) {
            runCatching {
                InvoiceMath.summarizeStored(v.lines, session.firm.stateCode, v.placeOfSupplyStateCode, v.roundOff, v.total, session.settings.roundingMode, v.charges, v.reverseCharge, v.export != null, v.exchangeRate)
            }.getOrNull()
        }
        val foreign = remember(v) { InvoiceMath.foreignSummary(v, session.firm.stateCode, session.settings.roundingMode) }
        CenteredContent(Modifier.padding(padding)) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = pageGutter),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                ElevatedCard(Modifier.fillMaxWidth().padding(top = Spacing.sm)) {
                    Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        Row(verticalAlignment = Alignment.Top) {
                            Text(
                                party?.name ?: stringResource(Res.string.invd_no_party),
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.weight(1f).padding(end = Spacing.sm),
                            )
                            StatusChip(v.status, issued = v.type.isIssueOnly(), postedLabel = stringResource(Orders.status(v).labelRes()).takeIf { v.type.isOrder() })
                        }
                        Text(
                            party?.gstin?.let { stringResource(Res.string.invd_gstin_value, it) } ?: stringResource(Res.string.invd_unregistered_no_gstin),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        HorizontalDivider(Modifier.padding(vertical = Spacing.xs))
                        MetaRow(stringResource(Res.string.invd_date), Fmt.dateLong(v.date))
                        MetaRow(stringResource(Res.string.invd_place_of_supply), Fmt.stateName(v.placeOfSupplyStateCode))
                        MetaRow(stringResource(Res.string.invd_tax), if (summary?.isIntraState != false) stringResource(Res.string.invd_cgst_sgst_intra_state) else stringResource(Res.string.invd_igst_inter_state))
                        if (v.reverseCharge) MetaRow(stringResource(Res.string.invd_reverse_charge), stringResource(Res.string.invd_reverse_charge_yes))
                        v.detailRows { Fmt.date(it) }.forEach { (k, value) -> MetaRow(k, value) }
                    }
                }
                if (v.status == VoucherStatus.CANCELLED) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(Modifier.padding(Spacing.md), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            Icon(Icons.Filled.Warning, contentDescription = null, modifier = Modifier.size(20.dp))
                            Text(stringResource(Res.string.invd_cancelled_reason, v.cancellationReason.orEmpty().ifBlank { stringResource(Res.string.invd_no_reason_recorded) }), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                v.shortClosedAt?.let { at ->
                    val closed = Orders.shortClosed(v, conversions)
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                            Text(stringResource(Res.string.invd_closed_on_rest_not_delivered, Fmt.dateLong(at.toLocalDateTime(container.timeZone).date)), style = MaterialTheme.typography.bodyMedium)
                            v.lines.filter { it.id in closed }.forEach { l ->
                                Text(stringResource(Res.string.invd_line_short_closed, l.description, Fmt.qty(closed.getValue(l.id))), style = MaterialTheme.typography.bodySmall)
                            }
                            v.shortCloseNote?.let { Text(stringResource(Res.string.invd_note_prefix, it), style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }

                SectionHeader(stringResource(Res.string.invd_items_count, v.lines.size))
                // Issued orders show how much of each line is already invoiced or billed.
                val showBilled = v.type.isOrder() && v.status != VoucherStatus.DRAFT
                val billed = if (showBilled) Orders.converted(conversions) else emptyMap()
                v.lines.forEach { line ->
                    LineCard(line, line.itemId?.let { units[it] }, if (showBilled) billed[line.id] ?: Quantity.of(0) else null, v.currency, v.exchangeRate, shortClosed = v.shortClosedAt != null)
                }

                SectionHeader(stringResource(Res.string.invd_totals))
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(Spacing.lg)) {
                        if (summary != null) {
                            AmountRow(summary.grossLabel, summary.gross)
                            if (summary.discount.paise != 0L) AmountRow(stringResource(Res.string.invd_discount), summary.discount, negative = true)
                            AmountRow(if (v.charges.isEmpty()) stringResource(Res.string.invd_taxable_value) else stringResource(Res.string.invd_items_taxable_value), summary.taxable)
                            v.charges.sortedBy { it.sortOrder }.forEach { AmountRow(it.name, it.taxableValue) }
                            if (summary.isIntraState) {
                                AmountRow(stringResource(Res.string.invd_cgst), summary.cgst)
                                AmountRow(stringResource(Res.string.invd_sgst), summary.sgst)
                            } else {
                                AmountRow(stringResource(Res.string.invd_igst), summary.igst)
                            }
                            if (summary.cess.paise != 0L) AmountRow(stringResource(Res.string.invd_cess), summary.cess)
                            if (v.reverseCharge && summary.totalTax.paise != 0L) AmountRow(stringResource(Res.string.invd_less_gst_on_reverse_charge), summary.totalTax, negative = true)
                        } else {
                            AmountRow(stringResource(Res.string.invd_taxable_value), v.taxable)
                            AmountRow(stringResource(Res.string.invd_gst), v.tax)
                        }
                        if (v.roundOff.paise != 0L) AmountRow(stringResource(Res.string.invd_round_off), Fmt.inrSigned(v.roundOff))
                        HorizontalDivider(Modifier.padding(vertical = Spacing.sm))
                        AmountRow(if (v.currency == null) stringResource(Res.string.invd_total) else stringResource(Res.string.invd_total_inr), v.total, emphasize = true)
                        Text(
                            AmountInWords.rupees(v.total),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = Spacing.xs),
                        )
                        if (foreign != null && v.currency != null) {
                            HorizontalDivider(Modifier.padding(vertical = Spacing.sm))
                            AmountRow(stringResource(Res.string.invd_total_in_currency, v.currency!!), Fmt.money(foreign.grandTotal, v.currency))
                            Text(
                                stringResource(Res.string.invd_exchange_rate_note, Fmt.qty(v.exchangeRate!!), v.currency!!),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = Spacing.xs),
                            )
                        }
                    }
                }
                v.notes?.let {
                    SectionHeader(stringResource(Res.string.invd_notes))
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
                if (container.platform.supportsAttachments) AttachmentsSection(container, v.id, app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.CREATE_VOUCHERS))
                Spacer(Modifier.height(Spacing.sm))
                PrimaryButton(stringResource(Res.string.invd_view_pdf), { onViewPdf(v.id) }, Modifier.fillMaxWidth())
                OutlinedButton(onClick = { share(v) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                    Text(if (busy) stringResource(Res.string.invd_preparing_pdf) else stringResource(Res.string.invd_share_pdf))
                }
                if (v.status != VoucherStatus.CANCELLED && v.type in setOf(VoucherType.SALE, VoucherType.PROFORMA, VoucherType.QUOTATION, VoucherType.CREDIT_NOTE, VoucherType.SALES_ORDER)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        if (container.platform.supportsSms) OutlinedButton(onClick = { send(v, email = false) }, enabled = !busy, modifier = Modifier.weight(1f)) {
                            Text(if (party?.phone.isNullOrBlank()) stringResource(Res.string.invd_send_by_sms) else stringResource(Res.string.invd_sms_to, party?.phone!!), maxLines = 1)
                        }
                        OutlinedButton(onClick = { send(v, email = true) }, enabled = !busy, modifier = Modifier.weight(1f)) {
                            Text(stringResource(Res.string.invd_email_with_pdf), maxLines = 1)
                        }
                    }
                }
                val canCreate = app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.CREATE_VOUCHERS)
                val canCancel = app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.CANCEL_DELETE)
                if (if (v.status == VoucherStatus.DRAFT) canCreate else canCancel) when (v.status) {
                    VoucherStatus.DRAFT -> OutlinedButton(onClick = { onEditDraft(v.id) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                        Text(stringResource(Res.string.invd_edit_draft))
                    }
                    VoucherStatus.POSTED -> OutlinedButton(
                        onClick = { cancelOpen = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(Res.string.invd_cancel_doc, stringResource(docLabels(v.type).noun))) }
                    VoucherStatus.CANCELLED -> OutlinedButton(onClick = { restoreOf = v.cancellationReason.orEmpty() }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(Res.string.invd_restore_doc, stringResource(docLabels(v.type).noun)))
                    }
                }
                // A return is made again from its invoice, with what is left there; an old one without a link has no limit at all.
                if (canCreate && v.type != VoucherType.CREDIT_NOTE && v.type != VoucherType.DEBIT_NOTE) OutlinedButton(onClick = {
                    scope.launch {
                        runCatching {
                            val today = container.today()
                            val fy = session.financialYearFor(today) ?: error("No financial year covers $today")
                            val copy = v.duplicateAsDraft(container.newId(), today, fy.id, { container.newId() }, container.now())
                            container.repositories.vouchers.saveDraft(copy)
                            copy.id
                        }.onSuccess(onEditDraft).onFailure { messages?.show(it.message ?: getString(Res.string.invd_could_not_duplicate)) }
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.invd_duplicate_as_new_draft)) }
                if (v.status == VoucherStatus.DRAFT && canCreate) {
                    TextButton(
                        onClick = {
                            scope.launch {
                                runCatching { container.repositories.vouchers.softDeleteDraft(v.id, container.now()) }
                                    .onSuccess { messages?.show(getString(Res.string.invd_draft_moved_to_recycle_bin)); onBack() }
                                    .onFailure { messages?.show(it.message ?: getString(Res.string.invd_could_not_delete)) }
                            }
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(Res.string.invd_delete_draft)) }
                }
                if (!canCreate) {
                    // Read-only roles (accountant/CA): view and share only.
                } else if (v.status == VoucherStatus.POSTED && v.type.isOrder()) {
                    val target = v.type.orderTarget()!!
                    if (v.fulfilment != OrderFulfilment.COMPLETE && v.shortClosedAt == null) {
                        PrimaryButton(if (target == VoucherType.SALE) stringResource(Res.string.invd_convert_to_invoice) else stringResource(Res.string.invd_convert_to_purchase_bill), { onConvert(v.id, target) }, Modifier.fillMaxWidth())
                    }
                    if (canCancel && Orders.canShortClose(v)) {
                        OutlinedButton(onClick = { shortCloseOpen = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.invd_close_remaining)) }
                    }
                } else if (v.status == VoucherStatus.POSTED && v.type.isIssueOnly()) {
                    val inv = converted
                    if (inv == null) {
                        PrimaryButton(stringResource(Res.string.invd_convert_to_invoice), { onConvert(v.id, VoucherType.SALE) }, Modifier.fillMaxWidth())
                        if (v.type == VoucherType.QUOTATION) {
                            OutlinedButton(onClick = { onConvert(v.id, VoucherType.SALES_ORDER) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.invd_convert_to_sales_order)) }
                        }
                    } else {
                        Text(stringResource(Res.string.invd_converted_to, stringResource(docLabels(inv.type).noun), inv.number ?: stringResource(Res.string.invd_draft_parentheses)), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (v.type.isOrder() && conversions.isNotEmpty()) {
                    SectionHeader(if (v.type == VoucherType.SALES_ORDER) stringResource(Res.string.invd_invoices_from_this_order) else stringResource(Res.string.invd_bills_from_this_order))
                    conversions.forEach { c ->
                        val qty = c.lines.filter { it.sourceLineId != null }.fold(0L) { a, l -> a + l.quantity.scaledUnits }
                        ListItem(
                            headlineContent = { Text(stringResource(Res.string.invd_conversion_headline, c.number ?: stringResource(Res.string.invd_draft), Fmt.date(c.date))) },
                            supportingContent = { Text(stringResource(Res.string.invd_conversion_supporting, Fmt.qty(Quantity.ofScaledUnits(qty)), Fmt.inr(c.total))) },
                            trailingContent = { StatusChip(c.status) },
                            modifier = Modifier.clickable(onClickLabel = stringResource(Res.string.invd_open_doc, c.number ?: stringResource(Res.string.invd_draft_lower))) { onOpen(c.id) },
                        )
                    }
                }
                if (v.type == VoucherType.SALE && v.status != VoucherStatus.CANCELLED && app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.MANAGE_MASTERS)) {
                    OutlinedButton(onClick = { recurringOpen = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.invd_repeat_on_schedule)) }
                }
                val due = outstanding
                if (v.status == VoucherStatus.POSTED && due != null && due > app.openbill.core.model.Money.ZERO &&
                    (v.type == app.openbill.core.domain.model.VoucherType.PURCHASE || v.type == app.openbill.core.domain.model.VoucherType.SALE)
                ) {
                    AmountRow(stringResource(Res.string.invd_balance_due), due, emphasize = true)
                    if (canCreate) OutlinedButton(onClick = { onRecordPayment(v) }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (v.type == app.openbill.core.domain.model.VoucherType.SALE) stringResource(Res.string.invd_record_payment_received) else stringResource(Res.string.invd_record_payment_made))
                    }
                }
                if (canCreate && v.status == VoucherStatus.POSTED && (v.type == app.openbill.core.domain.model.VoucherType.PURCHASE || v.type == app.openbill.core.domain.model.VoucherType.SALE)) {
                    OutlinedButton(onClick = { onReturn(v.id) }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (v.type == app.openbill.core.domain.model.VoucherType.PURCHASE) stringResource(Res.string.invd_return_to_supplier_debit_note) else stringResource(Res.string.invd_sales_return_credit_note))
                    }
                }
                Spacer(Modifier.height(Spacing.xl))
            }
        }
    }

    if (shortCloseOpen) voucher?.let { order ->
        var note by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        var closing by remember { mutableStateOf(false) }
        val pending = Orders.pending(order, conversions).filterValues { it.scaledUnits > 0L }
        val drafts = conversions.count { it.status == VoucherStatus.DRAFT && it.deletedAt == null }
        AlertDialog(
            onDismissRequest = { if (!closing) shortCloseOpen = false },
            icon = { Icon(Icons.Filled.Warning, contentDescription = null) },
            title = { Text(stringResource(Res.string.invd_close_pending_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text(stringResource(Res.string.invd_close_order_warning, if (order.type == VoucherType.SALES_ORDER) stringResource(Res.string.invd_invoiced) else stringResource(Res.string.invd_billed)))
                    order.lines.filter { it.id in pending }.forEach { l ->
                        Text(stringResource(Res.string.invd_line_pending_qty, l.description, Fmt.qty(pending.getValue(l.id))), style = MaterialTheme.typography.bodyMedium)
                    }
                    if (drafts > 0) Text(pluralStringResource(Res.plurals.invd_draft_conversions_warning, drafts, drafts), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    FormField(
                        stringResource(Res.string.invd_note_optional), note, { note = it.take(Orders.SHORT_CLOSE_NOTE_MAX); error = null }, error = error,
                        supporting = stringResource(Res.string.invd_note_supporting), singleLine = false,
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = !closing, onClick = {
                    closing = true
                    scope.launch {
                        runCatching { container.repositories.vouchers.shortCloseOrder(order.id, note, container.now()) }
                            .onSuccess { shortCloseOpen = false; messages?.show(getString(Res.string.invd_order_closed)) }
                            .onFailure { error = it.message ?: getString(Res.string.invd_could_not_close_order) }
                        closing = false
                    }
                }) { Text(stringResource(Res.string.invd_close_remaining)) }
            },
            dismissButton = { TextButton(enabled = !closing, onClick = { shortCloseOpen = false }) { Text(stringResource(Res.string.invd_keep_open)) } },
        )
    }

    if (cancelOpen) {
        var reason by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        var cancelling by remember { mutableStateOf(false) }
        val filing = voucher?.let { FilingPeriod.warning(it.type, it.date, container.today()) }
        val noun = stringResource(docLabels(voucher?.type ?: VoucherType.SALE).noun)
        val reasonRequired = stringResource(Res.string.invd_reason_is_required)
        AlertDialog(
            onDismissRequest = { if (!cancelling) cancelOpen = false },
            icon = { Icon(Icons.Filled.Warning, contentDescription = null) },
            title = { Text(stringResource(Res.string.invd_cancel_doc_title, noun)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text(
                        stringResource(
                            if (voucher?.type?.isIssueOnly() == true) Res.string.invd_cancel_doc_message_issue_only
                            else Res.string.invd_cancel_doc_message_posting,
                            noun,
                        ),
                    )
                    filing?.let { Text(it.text(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                    FormField(stringResource(Res.string.invd_reason_required), reason, { reason = it; error = null }, error = error)
                }
            },
            confirmButton = {
                TextButton(enabled = !cancelling, onClick = {
                    if (reason.isBlank()) {
                        error = reasonRequired
                        return@TextButton
                    }
                    cancelling = true
                    scope.launch {
                        runCatching {
                            container.cancelVoucher(voucherId, reason.trim(), container.now())
                            if (filing != null) {
                                container.repositories.audit.record(
                                    app.openbill.core.domain.model.AuditEvent(
                                        id = container.newId(), firmId = session.firm.id, entityType = "voucher", entityId = voucherId, voucherId = voucherId,
                                        action = "filing_period_warning_acknowledged", detailsJson = "{\"action\":\"cancel\"}", createdAt = container.now(),
                                    ),
                                )
                            }
                        }
                            .onSuccess {
                                cancelOpen = false
                                messages?.show(getString(Res.string.invd_doc_cancelled, noun.replaceFirstChar { it.uppercase() }))
                            }
                            .onFailure { error = it.message ?: getString(Res.string.invd_could_not_cancel) }
                        cancelling = false
                    }
                }) { Text(stringResource(Res.string.invd_cancel_doc, noun), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { cancelOpen = false }, enabled = !cancelling) { Text(stringResource(Res.string.invd_keep)) } },
        )
    }

    voucher?.takeIf { recurringOpen }?.let { v ->
        val msgScheduleSaved = stringResource(Res.string.invd_schedule_saved_message)
        RecurringScheduleDialog(
            container = container,
            session = session,
            template = v,
            partyName = party?.name,
            onDismiss = { recurringOpen = false },
            onSaved = {
                recurringOpen = false
                messages?.show(msgScheduleSaved)
                onRecurring()
            },
        )
    }

    restoreOf?.let { cancellationReason ->
        var reason by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        val reasonRequired = stringResource(Res.string.invd_reason_is_required)
        AlertDialog(
            onDismissRequest = { restoreOf = null },
            title = { Text(stringResource(Res.string.invd_restore_document_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text(stringResource(Res.string.invd_restore_document_message))
                    FormField(stringResource(Res.string.invd_reason_required), reason, { reason = it; error = null }, error = error)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (reason.isBlank()) { error = reasonRequired; return@TextButton }
                    scope.launch {
                        runCatching { container.restoreVoucher(voucherId, cancellationReason, reason.trim(), container.now()) }
                            .onSuccess { restoreOf = null; messages?.show(getString(Res.string.invd_restored)) }
                            .onFailure { error = it.message ?: getString(Res.string.invd_could_not_restore) }
                    }
                }) { Text(stringResource(Res.string.invd_restore)) }
            },
            dismissButton = { TextButton(onClick = { restoreOf = null }) { Text(stringResource(Res.string.invd_keep_cancelled)) } },
        )
    }
}

@Composable
private fun MetaRow(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.4f))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.6f))
    }
}

/** One invoice line: name and amount on top, then a label/value grid that never breaks mid-figure. */
@Composable
private fun LineCard(line: VoucherLine, unit: String?, billed: Quantity? = null, currency: String? = null, exchangeRate: Quantity? = null, shortClosed: Boolean = false) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.md)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Text(
                    line.description,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(Fmt.inr(line.total), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
            }
            Spacer(Modifier.height(Spacing.xs))
            val foreignRate = line.foreignRate
            if (currency != null && foreignRate != null) {
                AmountRow("${Fmt.qtyUnit(line.quantity, unit)} × ${Fmt.money(foreignRate, currency)}", Fmt.money(InvoiceMath.gross(line.quantity, foreignRate), currency))
                line.foreignDiscount?.takeIf { it.paise != 0L }?.let { AmountRow(stringResource(Res.string.invd_discount_currency, currency), "−" + Fmt.money(it, currency)) }
            }
            val gross = InvoiceMath.storedGross(line, exchangeRate)
            // Foreign lines: the rupee value is the converted line value, not quantity times the rounded rupee rate.
            AmountRow(if (currency != null && foreignRate != null) stringResource(Res.string.invd_value_in_rupees) else "${Fmt.qtyUnit(line.quantity, unit)} × ${Fmt.inr(line.rate)}", Fmt.inr(gross))
            if (line.freeQuantity.scaledUnits > 0) AmountRow(stringResource(Res.string.invd_free_qty, Fmt.qtyUnit(line.freeQuantity, unit)), Fmt.inr(Money.ZERO))
            if (!line.itcEligible) AmountRow(stringResource(Res.string.invd_input_tax_credit), stringResource(Res.string.invd_itc_not_claimed))
            if (line.discount.paise != 0L) AmountRow(stringResource(Res.string.invd_discount), Fmt.inrDeduction(line.discount))
            AmountRow(stringResource(Res.string.invd_taxable_value), Fmt.inr(line.taxable))
            AmountRow(stringResource(if (line.taxMode.name == "INCLUSIVE") Res.string.invd_gst_rate_incl else Res.string.invd_gst_rate, Fmt.percent(line.taxRate)), Fmt.inr(line.tax))
            line.hsnSac?.let { AmountRow(stringResource(Res.string.invd_hsn_sac), it) }
            line.batchNumber?.let { MetaRow(stringResource(Res.string.invd_batch), it) }
            line.expiryDate?.let { MetaRow(stringResource(Res.string.ied_expiry), Fmt.date(it)) }
            if (line.serialNumbers.isNotEmpty()) MetaRow(stringResource(Res.string.item_serial_imei), line.serialNumbers.joinToString(", "))
            billed?.let {
                val pending = Quantity.ofScaledUnits(maxOf(0L, line.quantity.scaledUnits - it.scaledUnits))
                val status = if (pending.scaledUnits == 0L) stringResource(Res.string.invd_done) else if (shortClosed) stringResource(Res.string.invd_short_closed_qty, Fmt.qtyUnit(pending, unit)) else stringResource(Res.string.invd_pending_qty, Fmt.qtyUnit(pending, unit))
                AmountRow(stringResource(Res.string.invd_billed_qty, Fmt.qtyUnit(it, unit)), status)
            }
        }
    }
}

/** Images and PDFs attached to a voucher or party; stored beside the database and carried in backups. */
@Composable
internal fun AttachmentsSection(container: AppContainer, voucherId: String, canEdit: Boolean) {
    val platform = container.platform
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    var version by remember { mutableStateOf(0) }
    var removing by remember { mutableStateOf<String?>(null) }
    val names by produceState(emptyList<String>(), voucherId, version) { value = runCatching { platform.attachments(voucherId) }.getOrDefault(emptyList()) }
    fun run(block: suspend () -> String?) {
        scope.launch {
            runCatching { block() }.onSuccess { it?.let { m -> messages?.show(m) } }.onFailure { messages?.show(it.message ?: getString(Res.string.invd_could_not_do_that)) }
            version++
        }
    }
    SectionHeader(stringResource(Res.string.invd_attachments_count, names.size))
    names.forEach { name ->
        ListItem(
            headlineContent = { Text(name) },
            trailingContent = if (canEdit) { { TextButton(onClick = { removing = name }) { Text(stringResource(Res.string.invd_remove)) } } } else null,
            modifier = Modifier.clickable(role = Role.Button) { run { platform.openAttachment(voucherId, name) } },
        )
    }
    if (canEdit) OutlinedButton(onClick = { run { container.addAttachment(voucherId) } }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.invd_attach_image_or_pdf)) }
    removing?.let { name ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(Res.string.invd_remove_attachment_title, name)) },
            text = { Text(stringResource(Res.string.invd_remove_attachment_text)) },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    run { container.deleteAttachment(voucherId, name); getString(Res.string.invd_removed_attachment, name) }
                }) { Text(stringResource(Res.string.invd_remove), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(Res.string.invd_keep)) } },
        )
    }
}
