package app.openbill.ui.invoice

import app.openbill.ui.docLabels
import kotlinx.coroutines.launch

import app.openbill.ui.barcode.BarcodeScanButton

import app.openbill.core.domain.model.VoucherType
import app.openbill.core.domain.model.Batch
import app.openbill.core.domain.model.isOrder
import app.openbill.core.model.Quantity
import app.openbill.ui.inventory.Inventory
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.components.SelectableChip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.produceState
import kotlinx.coroutines.flow.first

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.openbill.core.domain.model.Party
import app.openbill.core.model.Money
import app.openbill.core.model.Rate
import app.openbill.core.tax.TaxMode
import app.openbill.core.tax.TaxTreatment
import app.openbill.ui.AppContainer
import app.openbill.ui.BackHandlerSlot
import app.openbill.ui.Session
import app.openbill.ui.UiText
import app.openbill.ui.components.AmountRow
import app.openbill.ui.components.AnimatedMoney
import app.openbill.ui.components.AppTopBar
import app.openbill.ui.components.CenteredContent
import app.openbill.ui.components.DateField
import app.openbill.ui.components.DiscardChangesDialog
import app.openbill.ui.components.FormColumn
import app.openbill.ui.components.FormField
import app.openbill.ui.components.FullScreenEditor
import app.openbill.ui.components.LoadingState
import app.openbill.ui.components.LocalAppMessages
import app.openbill.ui.components.LocalWidthClass
import app.openbill.ui.components.PickerField
import app.openbill.ui.components.PickerSheet
import app.openbill.ui.components.PrimaryButton
import app.openbill.ui.components.SectionHeader
import app.openbill.ui.components.pageGutter
import app.openbill.ui.format.Fmt
import app.openbill.ui.format.Parse
import app.openbill.ui.items.GstRateSheet
import app.openbill.ui.items.gstSlabsOn
import app.openbill.ui.nav.AskBeforeLeaving
import app.openbill.ui.nav.WidthClass
import app.openbill.ui.parties.QuickAddPartyEditor
import app.openbill.ui.parties.summaryLine
import app.openbill.ui.setup.StatePickerSheet
import app.openbill.ui.theme.LocalReducedMotion
import app.openbill.ui.theme.Motion
import app.openbill.ui.theme.Spacing
import app.openbill.ui.theme.motionTween
import app.openbill.ui.res.Res
import app.openbill.ui.res.ied_add_customer_without_leaving
import app.openbill.ui.res.ied_add_item
import app.openbill.ui.res.ied_add_line
import app.openbill.ui.res.ied_add_supplier_without_leaving
import app.openbill.ui.res.ied_added_party
import app.openbill.ui.res.ied_alt_unit_conversion
import app.openbill.ui.res.ied_as_printed_on_supplier_invoice
import app.openbill.ui.res.ied_batch_exp
import app.openbill.ui.res.ied_batch_fefo
import app.openbill.ui.res.ied_batch_number_required
import app.openbill.ui.res.ied_bill_to
import app.openbill.ui.res.ied_bill_to_required
import app.openbill.ui.res.ied_bonus_units_supporting
import app.openbill.ui.res.ied_breakdown_hidden
import app.openbill.ui.res.ied_breakdown_shown
import app.openbill.ui.res.ied_cess
import app.openbill.ui.res.ied_change
import app.openbill.ui.res.ied_check_gst_rates
import app.openbill.ui.res.ied_choose_a_party
import app.openbill.ui.res.ied_could_not_update_item
import app.openbill.ui.res.ied_credit_limit_warning_invoice
import app.openbill.ui.res.ied_credit_limit_warning_sale
import app.openbill.ui.res.ied_customer_this_doc_is_for
import app.openbill.ui.res.ied_custom_line
import app.openbill.ui.res.ied_debit_note_against
import app.openbill.ui.res.ied_description_required
import app.openbill.ui.res.ied_discard_changes_message
import app.openbill.ui.res.ied_discount
import app.openbill.ui.res.ied_discount_supporting
import app.openbill.ui.res.ied_discount_supporting_in_currency
import app.openbill.ui.res.ied_doc_date
import app.openbill.ui.res.ied_doc_issued
import app.openbill.ui.res.ied_doc_posted
import app.openbill.ui.res.ied_done
import app.openbill.ui.res.ied_draft_saved
import app.openbill.ui.res.ied_due_date_with_credit
import app.openbill.ui.res.ied_edit_draft
import app.openbill.ui.res.ied_edit_line
import app.openbill.ui.res.ied_expiry
import app.openbill.ui.res.ied_export_sez_igst
import app.openbill.ui.res.ied_export_sez_igst_zero_rated
import app.openbill.ui.res.ied_free_quantity
import app.openbill.ui.res.ied_go_back
import app.openbill.ui.res.ied_godown
import app.openbill.ui.res.ied_gst_on_reverse_charge
import app.openbill.ui.res.ied_gst_rate
import app.openbill.ui.res.ied_gst_rate_incl
import app.openbill.ui.res.ied_gst_rate_label
import app.openbill.ui.res.ied_gst_zero_rated
import app.openbill.ui.res.ied_gstin_value
import app.openbill.ui.res.ied_hide_tax_breakdown
import app.openbill.ui.res.ied_hsn_code
import app.openbill.ui.res.ied_hsn_sac
import app.openbill.ui.res.ied_igst
import app.openbill.ui.res.ied_incl_gst
import app.openbill.ui.res.ied_in_rupees_at_rate
import app.openbill.ui.res.ied_input_tax_credit
import app.openbill.ui.res.ied_inter_state_igst
import app.openbill.ui.res.ied_intra_state_cgst_sgst
import app.openbill.ui.res.ied_issue_anyway
import app.openbill.ui.res.ied_itc_claimed
import app.openbill.ui.res.ied_itc_not_claimable
import app.openbill.ui.res.ied_items
import app.openbill.ui.res.ied_items_count
import app.openbill.ui.res.ied_items_taxable_value
import app.openbill.ui.res.ied_last_charged
import app.openbill.ui.res.ied_less_gst_on_reverse_charge
import app.openbill.ui.res.ied_line_total
import app.openbill.ui.res.ied_new_doc
import app.openbill.ui.res.ied_new_party
import app.openbill.ui.res.ied_no_item_has_barcode
import app.openbill.ui.res.ied_no_items_picker
import app.openbill.ui.res.ied_no_items_on_return
import app.openbill.ui.res.ied_no_items_yet
import app.openbill.ui.res.ied_no_input_credit
import app.openbill.ui.res.ied_no_parties_yet
import app.openbill.ui.res.ied_not_a_gst_slab_on_date
import app.openbill.ui.res.ied_not_now
import app.openbill.ui.res.ied_notes
import app.openbill.ui.res.ied_notes_terms_printed
import app.openbill.ui.res.ied_number_assigned_when_issue
import app.openbill.ui.res.ied_number_assigned_when_post
import app.openbill.ui.res.ied_does_not_affect_stock_or_accounts
import app.openbill.ui.res.ied_ok
import app.openbill.ui.res.ied_party_rate_hint
import app.openbill.ui.res.ied_past_gst_filing_period
import app.openbill.ui.res.ied_place_of_supply
import app.openbill.ui.res.ied_post_anyway
import app.openbill.ui.res.ied_posting_blocked_credit_limit
import app.openbill.ui.res.ied_posting_updates_stock
import app.openbill.ui.res.ied_purchase_price_updated
import app.openbill.ui.res.ied_qty_free
import app.openbill.ui.res.ied_qty_left
import app.openbill.ui.res.ied_quantity
import app.openbill.ui.res.ied_rate
import app.openbill.ui.res.ied_rate_includes_gst
import app.openbill.ui.res.ied_rate_includes_gst_supporting
import app.openbill.ui.res.party_set_by_owner_or_manager
import app.openbill.ui.res.ied_rate_not_a_slab_on_date
import app.openbill.ui.res.ied_rate_on_date
import app.openbill.ui.res.ied_remove_line
import app.openbill.ui.res.ied_round_off
import app.openbill.ui.res.ied_sale_price_updated
import app.openbill.ui.res.ied_save_and_issue
import app.openbill.ui.res.ied_save_and_post
import app.openbill.ui.res.ied_save_draft
import app.openbill.ui.res.ied_saving
import app.openbill.ui.res.ied_scan_or_type_barcode
import app.openbill.ui.res.ied_serials_required
import app.openbill.ui.res.ied_serials_supporting
import app.openbill.ui.res.ied_cgst
import app.openbill.ui.res.ied_sgst
import app.openbill.ui.res.ied_show_tax_breakdown
import app.openbill.ui.res.ied_stock_is_received_here
import app.openbill.ui.res.ied_stock_moves_from_here
import app.openbill.ui.res.ied_supplier
import app.openbill.ui.res.ied_supplier_bill_number
import app.openbill.ui.res.ied_supplier_required
import app.openbill.ui.res.ied_supplier_you_are_buying_from
import app.openbill.ui.res.ied_taxable_value
import app.openbill.ui.res.ied_total
import app.openbill.ui.res.ied_unregistered_no_gstin
import app.openbill.ui.res.ied_update_item
import app.openbill.ui.res.ied_update_item_price_title
import app.openbill.ui.res.ied_update_purchase_price_prompt
import app.openbill.ui.res.ied_update_sale_price_prompt
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

@Composable
fun InvoiceEditorScreen(
    container: AppContainer,
    session: Session,
    voucherId: String?,
    onClose: () -> Unit,
    onFinished: (voucherId: String, posted: Boolean) -> Unit,
    backHandler: BackHandlerSlot = { _, _ -> },
    newType: VoucherType = VoucherType.SALE,
    returnOf: String? = null,
) {
    val scope = rememberCoroutineScope()
    val model = remember(voucherId) { InvoiceEditorModel(container, session, voucherId, scope, newType, returnOf) }
    KeepUnsavedBill(model)
    val state by model.state.collectAsState()
    val doc = docLabels(state.type)
    val docTitle = stringResource(doc.title)
    val docNoun = stringResource(doc.noun)
    val purchaseSide = state.type.isPurchaseSide()
    val godowns by remember { container.repositories.catalog.observeGodowns(session.firm.id) }.collectAsState(initial = emptyList())
    var pickGodown by remember { mutableStateOf(false) }
    var scanText by remember { mutableStateOf("") }
    var scanError by remember { mutableStateOf<String?>(null) }
    val parties by remember { container.repositories.parties.observeParties(session.firm.id) }.collectAsState(initial = emptyList())
    val items by remember { container.repositories.catalog.observeItems(session.firm.id) }.collectAsState(initial = emptyList())
    val units by remember { container.repositories.catalog.observeUnits(session.firm.id) }.collectAsState(initial = emptyList())
    val unitSymbol = units.associate { it.id to it.symbol }
    val messages = LocalAppMessages.current
    // Foreign-currency invoice: rates are typed in [currency]; an item's rupee price starts converted.
    val currency = state.currency
    val fxRate = state.fields.takeIf { currency != null }?.let { DocFieldRules.exchange(it)?.second }
    // Sales to a known party start at its special rate (if any) and show the last rates it was charged.
    suspend fun itemForm(item: app.openbill.core.domain.model.Item): LineForm {
        val partyId = state.party?.id?.takeIf { !purchaseSide }
        val special = partyId?.let { runCatching { container.repositories.parties.findPrice(it, item.id) }.getOrNull()?.price }
        val last = partyId?.let { runCatching { container.repositories.vouchers.lastSaleRates(it, item.id) }.getOrNull() }.orEmpty()
        val hint = listOfNotNull(
            special?.let { getString(Res.string.ied_party_rate_hint, Fmt.inr(it), Fmt.inr(item.salePrice)) },
            last.takeIf { it.isNotEmpty() }?.map { (d, r) -> getString(Res.string.ied_rate_on_date, Fmt.inr(r), Fmt.date(d)) }
                ?.joinToString(", ", prefix = getString(Res.string.ied_last_charged) + " "),
        ).joinToString("\n").ifEmpty { null }
        val form = LineRules.fromItem(item, unitSymbol[item.unitId], purchaseSide, item.alternateUnitId?.let { unitSymbol[it] }, special, hint)
        return if (fxRate == null) form else LineRules.inCurrency(form, fxRate)
    }

    var pickParty by remember { mutableStateOf(false) }
    var pickItem by remember { mutableStateOf(false) }
    var pickPos by remember { mutableStateOf(false) }
    var quickAddName by remember { mutableStateOf<String?>(null) }
    var lineForm by remember { mutableStateOf<LineForm?>(null) }
    var chargeForm by remember { mutableStateOf<ChargeForm?>(null) }
    var confirmDiscard by remember { mutableStateOf(false) }
    /** Where the user is heading when something outside this screen asked to leave; null for a plain close. */
    var leaveTo by remember { mutableStateOf<(() -> Unit)?>(null) }
    var filingWarning by remember { mutableStateOf<UiText?>(null) }
    /** Item and the line rate that differs from its master price, offered as an update. */
    var priceChange by remember { mutableStateOf<Pair<app.openbill.core.domain.model.Item, Money>?>(null) }
    var totalsOpen by rememberSaveable { mutableStateOf(false) }
    val requestClose = { if (state.dirty && !state.saving) confirmDiscard = true else onClose() }
    backHandler(state.dirty && !state.saving) { confirmDiscard = true }
    AskBeforeLeaving(state.dirty && !state.saving) { go -> leaveTo = go; confirmDiscard = true }
    val scroll = rememberScrollState()
    LaunchedEffect(state.rejectedSaves) {
        // Party, date and item errors are near the top; document-detail errors sit above the notes.
        if (state.rejectedSaves > 0) {
            val top = state.errors.keys.any { it == "party" || it == "date" || it == "lines" }
            scroll.animateScrollTo(if (top) 0 else scroll.maxValue)
        }
    }
    // Nothing to return, not a draft, not posted: the form cannot be saved, so only the reason is shown.
    val unusable = state.failure != null && !model.canSave(state)
    LaunchedEffect(state.failure) {
        // Save/post failures render below the notes, off-screen on most windows.
        if (state.failure != null && !unusable) scroll.animateScrollTo(scroll.maxValue)
    }
    val docIssuedText = stringResource(Res.string.ied_doc_issued, docTitle)
    val docPostedText = stringResource(Res.string.ied_doc_posted, docTitle)
    val draftSavedText = stringResource(Res.string.ied_draft_saved)
    val finished: (String, Boolean) -> Unit = { id, posted ->
        messages?.show(if (posted) (if (state.type.isIssueOnly()) docIssuedText else docPostedText) else draftSavedText)
        onFinished(id, posted)
    }
    val wide = LocalWidthClass.current != WidthClass.COMPACT

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            topBar = { AppTopBar(if (voucherId == null) stringResource(Res.string.ied_new_doc, docNoun) else stringResource(Res.string.ied_edit_draft), onBack = requestClose) },
            bottomBar = {
                if (state.loaded && !unusable) {
                    TotalsBar(
                        state = state,
                        open = totalsOpen,
                        onToggle = { totalsOpen = !totalsOpen },
                        canSave = !state.saving && model.canSave(state),
                        onSaveDraft = { model.save(post = false, onDone = finished) },
                        onPost = {
                            val warn = model.parsedDate()?.let { FilingPeriod.warning(state.type, it, container.today()) }
                            if (warn != null && model.validateForSave(post = true).isEmpty()) filingWarning = warn
                            else model.save(post = true, onDone = finished)
                        },
                    )
                }
            },
        ) { padding ->
            if (!state.loaded) {
                LoadingState(Modifier.padding(padding))
                return@Scaffold
            }
            CenteredContent(Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) {
                if (unusable) {
                    Text(state.failure.orEmpty(), Modifier.fillMaxWidth().padding(horizontal = pageGutter, vertical = Spacing.lg), style = MaterialTheme.typography.bodyLarge)
                    return@CenteredContent
                }
                FormColumn(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = pageGutter, vertical = Spacing.sm)) {
                    // Set on opening, not by a rejected save: what is still left to credit on a return.
                    val notice = state.errors["lines"].takeIf { state.rejectedSaves == 0 }
                    notice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    PartyCard(
                        state.party,
                        state.errors["party"],
                        if (purchaseSide) stringResource(Res.string.ied_supplier_required) else stringResource(Res.string.ied_bill_to_required),
                        if (purchaseSide) stringResource(Res.string.ied_supplier_you_are_buying_from) else stringResource(Res.string.ied_customer_this_doc_is_for, docNoun),
                    ) { pickParty = true }
                    if (state.type == VoucherType.SALE) CreditTermsNote(container, session, state.party, model.parsedDate(), state.summary?.grandTotal)
                    if (purchaseSide && state.type != VoucherType.PURCHASE_ORDER) {
                        FormField(
                            if (state.type == VoucherType.PURCHASE) stringResource(Res.string.ied_supplier_bill_number) else stringResource(Res.string.ied_debit_note_against),
                            state.referenceNumber,
                            model::setReferenceNumber,
                            supporting = if (state.type == VoucherType.PURCHASE) stringResource(Res.string.ied_as_printed_on_supplier_invoice) else null,
                        )
                    }
                    if (godowns.size > 1 && !state.type.isIssueOnly()) {
                        PickerField(
                            stringResource(Res.string.ied_godown),
                            godowns.firstOrNull { it.id == state.godownId }?.name.orEmpty(),
                            { pickGodown = true },
                            supporting = if (purchaseSide && state.type == VoucherType.PURCHASE) stringResource(Res.string.ied_stock_is_received_here) else stringResource(Res.string.ied_stock_moves_from_here),
                        )
                    }

                    val date = Parse.date(state.dateText)
                    val supplyNote = when {
                        state.fields.exportType != null && DocFieldRules.supportsExport(state.type) -> if (state.fields.exportType?.withTax == false) stringResource(Res.string.ied_export_sez_igst_zero_rated) else stringResource(Res.string.ied_export_sez_igst)
                        state.placeOfSupply == session.firm.stateCode -> stringResource(Res.string.ied_intra_state_cgst_sgst)
                        else -> stringResource(Res.string.ied_inter_state_igst)
                    }
                    if (wide) {
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            DateField(stringResource(Res.string.ied_doc_date, docTitle), date, { model.setDate(it.toString()) }, Modifier.weight(1f), error = state.errors["date"])
                            PickerField(stringResource(Res.string.ied_place_of_supply), Fmt.stateName(state.placeOfSupply), { pickPos = true }, Modifier.weight(1f), supporting = supplyNote)
                        }
                    } else {
                        // Stacked on phones so a long state name never wraps inside a half-width field.
                        DateField(stringResource(Res.string.ied_doc_date, docTitle), date, { model.setDate(it.toString()) }, error = state.errors["date"])
                        PickerField(stringResource(Res.string.ied_place_of_supply), Fmt.stateName(state.placeOfSupply), { pickPos = true }, supporting = supplyNote)
                    }

                    // On a return, a line that is not the invoice's own needs price rights; the repository refuses it otherwise.
                    val canAddItem = state.type != VoucherType.CREDIT_NOTE ||
                        app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.MANAGE_MASTERS)
                    SectionHeader(if (state.lines.isEmpty()) stringResource(Res.string.ied_items) else stringResource(Res.string.ied_items_count, state.lines.size))
                    Column(Modifier.animateContentSize(motionTween(Motion.MEDIUM1, Motion.Emphasized)), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        if (state.lines.isEmpty()) {
                            Text(
                                stringResource(if (canAddItem) Res.string.ied_no_items_yet else Res.string.ied_no_items_on_return),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        state.lines.forEachIndexed { index, line ->
                            val result = state.summary?.lineResults?.getOrNull(index)
                            val zeroRated = result?.treatment == TaxTreatment.ZERO_RATED
                            DraftLineCard(line, result?.totalAmount, !zeroRated && date?.let { d -> line.gstRate !in gstSlabsOn(d) } == true, zeroRated, currency) {
                                val item = items.firstOrNull { it.id == line.itemId }
                                val form = model.returnForm(LineRules.fromDraft(line, item, item?.alternateUnitId?.let { unitSymbol[it] }), line)
                                lineForm = form
                                // Editing keeps the item's list prices (party rate included) and the rate hint.
                                if (item != null) scope.launch { itemForm(item).let { f -> if (lineForm?.key == form.key) lineForm = form.copy(listPrices = f.listPrices, rateHint = f.rateHint) } }
                            }
                        }
                    }
                    if (notice == null) state.errors["lines"]?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    state.calcError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    if (canAddItem) {
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            FilledTonalButton(onClick = { pickItem = true }) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                                Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                                Text(stringResource(Res.string.ied_add_item))
                            }
                            OutlinedButton(onClick = { lineForm = LineForm() }) { Text(stringResource(Res.string.ied_custom_line)) }
                        }
                        // Barcode entry: HID scanners type the code and press Enter here; on Android the
                        // camera button scans with ZXing.
                        val lookup: (String) -> Unit = { code ->
                            scope.launch {
                                val item = container.repositories.catalog.findItemByBarcode(session.firm.id, code)
                                if (item == null) {
                                    scanError = getString(Res.string.ied_no_item_has_barcode, code.trim())
                                } else {
                                    scanError = null
                                    scanText = ""
                                    lineForm = itemForm(item)
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FormField(
                                stringResource(Res.string.ied_scan_or_type_barcode),
                                scanText,
                                { scanText = it; scanError = null },
                                Modifier.weight(1f),
                                error = scanError,
                                imeAction = ImeAction.Done,
                                onImeAction = { if (scanText.isNotBlank()) lookup(scanText) },
                            )
                            BarcodeScanButton(onScanned = lookup)
                        }
                    }

                    ChargesSection(state, onAdd = { chargeForm = model.newCharge() }, onEdit = { chargeForm = ChargeRules.fromDraft(it) })

                    DocumentFieldsSection(state.type, state.fields, state.errors, model::setFields, model::setCustomLabels)

                    SectionHeader(stringResource(Res.string.ied_notes))
                    FormField(stringResource(Res.string.ied_notes_terms_printed, docNoun), state.notes, model::setNotes, singleLine = false)
                    state.failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Text(
                        (if (state.type.isIssueOnly()) stringResource(Res.string.ied_number_assigned_when_issue, docNoun) else stringResource(Res.string.ied_number_assigned_when_post, docNoun)) +
                            when {
                                state.type.isIssueOnly() -> " " + stringResource(Res.string.ied_does_not_affect_stock_or_accounts)
                                state.type != VoucherType.SALE || godowns.isNotEmpty() -> " " + stringResource(Res.string.ied_posting_updates_stock)
                                else -> ""
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(Spacing.lg))
                }
            }
        }

        // Full-screen line editor drawn over the form; Done is in its top bar, never under the keyboard.
        // Outward lines pick an existing batch, first-expiring first, instead of typing one.
        val batchItemId = lineForm?.takeIf { it.trackBatch && (state.type == VoucherType.SALE || state.type == VoucherType.DEBIT_NOTE) }?.itemId
        val batches by produceState(emptyList<Pair<Batch, Quantity>>(), batchItemId, state.godownId) {
            value = if (batchItemId == null) emptyList() else runCatching {
                val repos = container.repositories
                Inventory.fefo(repos.stock.observeBatches(batchItemId).first(), repos.stock.observeItemMovements(session.firm.id, batchItemId).first(), state.godownId)
            }.getOrDefault(emptyList())
        }
        val docDate = Parse.date(state.dateText) ?: container.today()
        LineEditor(
            // Batches and serials are picked when goods move, not on a quotation or order.
            form = lineForm?.let { if (state.type.isIssueOnly()) it.copy(trackBatch = false, trackSerial = false) else it },
            batches = batches,
            slabs = remember(docDate) { gstSlabsOn(docDate) },
            slabDate = docDate,
            purchase = purchaseSide,
            preview = { line -> runCatching { model.previewTotal(line) }.getOrNull() },
            onSave = { form2 ->
                val (line, errors) = LineRules.validate(form2, model::newKey)
                if (line != null) {
                    model.upsertLine(line)
                    lineForm = null
                    // Offer to update the item master when the billed rate differs (not on returns).
                    val item = items.firstOrNull { it.id == line.itemId }
                    // A party's special rate (in the list prices) is not an item price change.
                    val newPrice = item?.let { LineRules.changedItemPrice(line, it, purchaseSide, form2.listPrices) }
                    // Not on foreign-currency invoices: their rates are not rupee prices.
                    if (item != null && newPrice != null && currency == null &&
                        app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.MANAGE_MASTERS) &&
                        state.type != VoucherType.CREDIT_NOTE && state.type != VoucherType.DEBIT_NOTE
                    ) {
                        priceChange = item to newPrice
                    }
                }
                errors
            },
            onDelete = { key ->
                model.removeLine(key)
                lineForm = null
            },
            onDismiss = { lineForm = null },
            currency = currency,
        )
        ChargeEditor(
            form = chargeForm,
            slabs = remember { gstSlabsOn(container.today()) },
            onSave = { f ->
                val (charge, errors) = ChargeRules.validate(f, model::newKey)
                if (charge != null) {
                    model.upsertCharge(charge)
                    chargeForm = null
                }
                errors
            },
            onDelete = { key ->
                model.removeCharge(key)
                chargeForm = null
            },
            onDismiss = { chargeForm = null },
            currency = currency,
        )
        QuickAddPartyEditor(
            container = container,
            session = session,
            visible = quickAddName != null,
            initialName = quickAddName.orEmpty(),
            onClose = { quickAddName = null },
            onCreated = { party ->
                model.setParty(party)
                quickAddName = null
                scope.launch { messages?.show(getString(Res.string.ied_added_party, party.name)) }
            },
        )
    }
    // Registered after the screen's own handler so an open overlay closes first.
    backHandler(lineForm != null) { lineForm = null }
    backHandler(chargeForm != null) { chargeForm = null }
    backHandler(quickAddName != null) { quickAddName = null }

    if (confirmDiscard) {
        DiscardChangesDialog(
            message = stringResource(Res.string.ied_discard_changes_message, docNoun),
            onDiscard = { confirmDiscard = false; onClose(); leaveTo?.invoke() },
            onKeepEditing = { confirmDiscard = false; leaveTo = null },
            onSave = {
                confirmDiscard = false
                val go = leaveTo
                leaveTo = null
                model.save(post = false) { id, posted ->
                    if (go == null) {
                        finished(id, posted)
                    } else {
                        messages?.show(draftSavedText)
                        onClose()
                        go()
                    }
                }
            },
            saveLabel = stringResource(Res.string.ied_save_draft),
        )
    }
    filingWarning?.let { text ->
        AlertDialog(
            onDismissRequest = { filingWarning = null },
            title = { Text(stringResource(Res.string.ied_past_gst_filing_period)) },
            text = { Text(text.text()) },
            confirmButton = {
                TextButton(onClick = {
                    filingWarning = null
                    model.acknowledgeFilingPeriod(state.voucherId, "post")
                    model.save(post = true, onDone = finished)
                }) { Text(if (state.type.isIssueOnly()) stringResource(Res.string.ied_issue_anyway) else stringResource(Res.string.ied_post_anyway)) }
            },
            dismissButton = { TextButton(onClick = { filingWarning = null }) { Text(stringResource(Res.string.ied_go_back)) } },
        )
    }
    state.rateNotice?.let { text ->
        AlertDialog(
            onDismissRequest = model::dismissRateNotice,
            title = { Text(stringResource(Res.string.ied_check_gst_rates)) },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = model::dismissRateNotice) { Text(stringResource(Res.string.ied_ok)) } },
        )
    }
    priceChange?.let { (item, rate) ->
        val which = if (purchaseSide) "purchase" else "sale"
        val priceUpdatedMsg = if (purchaseSide) stringResource(Res.string.ied_purchase_price_updated, item.name) else stringResource(Res.string.ied_sale_price_updated, item.name)
        AlertDialog(
            onDismissRequest = { priceChange = null },
            title = { Text(stringResource(Res.string.ied_update_item_price_title)) },
            text = {
                Text(if (purchaseSide) stringResource(Res.string.ied_update_purchase_price_prompt, item.name, Fmt.inr(item.purchasePrice), Fmt.inr(rate)) else stringResource(Res.string.ied_update_sale_price_prompt, item.name, Fmt.inr(item.salePrice), Fmt.inr(rate)))
            },
            confirmButton = {
                TextButton(onClick = {
                    priceChange = null
                    scope.launch {
                        runCatching {
                            val fresh = container.repositories.catalog.findItem(item.id) ?: error("Item not found")
                            val now = container.now()
                            val old = if (purchaseSide) fresh.purchasePrice else fresh.salePrice
                            container.repositories.catalog.saveItem(if (purchaseSide) fresh.copy(purchasePrice = rate, updatedAt = now) else fresh.copy(salePrice = rate, updatedAt = now))
                            container.repositories.audit.record(
                                app.openbill.core.domain.model.AuditEvent(
                                    id = container.newId(), firmId = session.firm.id, entityType = "item", entityId = fresh.id,
                                    action = "${which}_price_changed", detailsJson = "{\"from\":\"${old.format()}\",\"to\":\"${rate.format()}\"}", createdAt = now,
                                ),
                            )
                        }.onSuccess { messages?.show(priceUpdatedMsg) }
                            .onFailure { err -> scope.launch { messages?.show(getString(Res.string.ied_could_not_update_item, err.message.orEmpty())) } }
                    }
                }) { Text(stringResource(Res.string.ied_update_item)) }
            },
            dismissButton = { TextButton(onClick = { priceChange = null }) { Text(stringResource(Res.string.ied_not_now)) } },
        )
    }
    if (pickParty) {
        PickerSheet(
            title = if (purchaseSide) stringResource(Res.string.ied_supplier) else stringResource(Res.string.ied_bill_to),
            options = parties,
            label = { it.name },
            supporting = { it.summaryLine() },
            selected = { it.id == state.party?.id },
            key = { it.id },
            searchable = true,
            emptyText = stringResource(Res.string.ied_no_parties_yet),
            onSelect = { model.setParty(it); pickParty = false },
            onDismiss = { pickParty = false },
            header = {
                ListItem(
                    headlineContent = { Text(stringResource(Res.string.ied_new_party)) },
                    supportingContent = { Text(if (purchaseSide) stringResource(Res.string.ied_add_supplier_without_leaving, docNoun) else stringResource(Res.string.ied_add_customer_without_leaving, docNoun)) },
                    leadingContent = { Icon(Icons.Filled.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.clickable(role = Role.Button) {
                        pickParty = false
                        quickAddName = ""
                    },
                )
            },
        )
    }
    if (pickItem) {
        PickerSheet(
            title = stringResource(Res.string.ied_add_item),
            options = items,
            label = { it.name },
            supporting = { "${Fmt.inr(if (purchaseSide) it.purchasePrice else it.salePrice)} · GST ${Fmt.percent(it.taxRate)}%" + (it.hsnSac?.let { h -> " · HSN $h" } ?: "") },
            key = { it.id },
            searchable = true,
            emptyText = stringResource(Res.string.ied_no_items_picker),
            leading = { app.openbill.ui.items.ItemThumbnail(container, it.id, it.name) },
            onSelect = { item ->
                pickItem = false
                scope.launch { lineForm = itemForm(item) }
            },
            onDismiss = { pickItem = false },
        )
    }
    if (pickGodown) {
        PickerSheet(
            title = stringResource(Res.string.ied_godown),
            options = godowns,
            label = { it.name },
            selected = { it.id == state.godownId },
            key = { it.id },
            onSelect = { model.setGodown(it.id); pickGodown = false },
            onDismiss = { pickGodown = false },
        )
    }
    if (pickPos) {
        StatePickerSheet(state.placeOfSupply, onPick = { model.setPlaceOfSupply(it); pickPos = false }, onDismiss = { pickPos = false })
    }
}

/** The chosen party with its GSTIN and state, or a prompt to choose one. */
@Composable
private fun PartyCard(party: Party?, error: String?, label: String, hint: String, onClick: () -> Unit) {
    val borderColor = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant
    OutlinedCard(
        onClick = onClick,
        border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(borderColor)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        ListItem(
            overlineContent = { Text(label) },
            headlineContent = {
                Text(party?.name ?: stringResource(Res.string.ied_choose_a_party), maxLines = 2, overflow = TextOverflow.Ellipsis)
            },
            supportingContent = {
                if (party != null) {
                    Column {
                        Text(party.gstin?.let { stringResource(Res.string.ied_gstin_value, it) } ?: stringResource(Res.string.ied_unregistered_no_gstin))
                        party.stateCode?.let { Text(Fmt.stateName(it)) }
                    }
                } else {
                    Text(error ?: hint)
                }
            },
            leadingContent = { Icon(Icons.Outlined.Person, contentDescription = null) },
            trailingContent = { if (party != null) Text(stringResource(Res.string.ied_change), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge) },
            colors = ListItemDefaults.colors(
                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                supportingColor = if (error != null && party == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        )
    }
}

@Composable
private fun DraftLineCard(line: DraftLine, total: Money?, retiredRate: Boolean, zeroRated: Boolean, currency: String?, onClick: () -> Unit) {
    OutlinedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.md)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.Top) {
                Text(line.description, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                AnimatedMoney(total, MaterialTheme.typography.titleSmall, currency = currency)
            }
            Text(
                "${Fmt.qtyUnit(line.quantity, line.unit)} × ${Fmt.money(line.rate, currency)}" +
                    if (line.freeQuantity.scaledUnits > 0) " · " + stringResource(Res.string.ied_qty_free, Fmt.qtyUnit(line.freeQuantity, line.unit)) else "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val discountLabel = stringResource(Res.string.ied_discount)
            val gstZeroRatedText = stringResource(Res.string.ied_gst_zero_rated)
            val gstRateInclText = stringResource(Res.string.ied_gst_rate_incl, Fmt.percent(line.gstRate))
            val gstRateText = stringResource(Res.string.ied_gst_rate, Fmt.percent(line.gstRate))
            val noInputCreditText = stringResource(Res.string.ied_no_input_credit)
            Text(
                buildList {
                    if (line.discount.paise != 0L) {
                        add(discountLabel + " " + (line.discountPercent?.let { "${Fmt.percent(it)}% " } ?: "") + if (currency == null) Fmt.inrDeduction(line.discount) else "−" + Fmt.money(line.discount, currency))
                    }
                    add(if (zeroRated) gstZeroRatedText else if (line.taxMode == TaxMode.INCLUSIVE) gstRateInclText else gstRateText)
                    line.hsnSac?.let { add(stringResource(Res.string.ied_hsn_code, it)) }
                    if (!line.itcEligible) add(noInputCreditText)
                }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (retiredRate) {
                Text(
                    stringResource(Res.string.ied_rate_not_a_slab_on_date, Fmt.percent(line.gstRate)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

/** Sticky footer: grand total that rolls on change, an expandable tax breakdown and the save actions. */
@Composable
private fun TotalsBar(
    state: InvoiceEditorState,
    open: Boolean,
    onToggle: () -> Unit,
    canSave: Boolean,
    onSaveDraft: () -> Unit,
    onPost: () -> Unit,
) {
    val s = state.summary
    val cur = state.currency
    val m = { x: Money -> Fmt.money(x, cur) }
    val reduced = LocalReducedMotion.current
    val rotation by animateFloatAsState(if (open) 180f else 0f, motionTween(reduced, Motion.SHORT4), label = "chevron")
    val breakdownShownText = stringResource(Res.string.ied_breakdown_shown)
    val breakdownHiddenText = stringResource(Res.string.ied_breakdown_hidden)
    Surface(tonalElevation = 3.dp, shadowElevation = 3.dp) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = pageGutter, vertical = Spacing.sm)
                .animateContentSize(motionTween(Motion.MEDIUM1, Motion.Emphasized)),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(value = open, role = Role.Button, onValueChange = { onToggle() })
                    .semantics { stateDescription = if (open) breakdownShownText else breakdownHiddenText }
                    .padding(vertical = Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.ied_total), style = MaterialTheme.typography.titleMedium)
                    if (s != null) {
                        Text(
                            (if (s.reverseCharge) stringResource(Res.string.ied_gst_on_reverse_charge, m(s.totalTax)) else stringResource(Res.string.ied_incl_gst, m(s.totalTax))) +
                                (state.inrSummary?.let { " · ${Fmt.inr(it.grandTotal)}" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                AnimatedMoney(s?.grandTotal, MaterialTheme.typography.headlineSmall, currency = cur)
                Icon(
                    Icons.Filled.KeyboardArrowUp,
                    contentDescription = if (open) stringResource(Res.string.ied_hide_tax_breakdown) else stringResource(Res.string.ied_show_tax_breakdown),
                    modifier = Modifier.padding(start = Spacing.xs).rotate(rotation),
                )
            }
            if (open && s != null) {
                Column(Modifier.padding(bottom = Spacing.xs)) {
                    AmountRow(s.grossLabel, m(s.gross))
                    if (s.discount.paise != 0L) AmountRow(stringResource(Res.string.ied_discount), "−" + m(s.discount))
                    AmountRow(if (s.chargeResults.isEmpty()) stringResource(Res.string.ied_taxable_value) else stringResource(Res.string.ied_items_taxable_value), m(s.taxable))
                    state.charges.forEachIndexed { i, c ->
                        s.chargeResults.getOrNull(i)?.let { AmountRow(c.name, m(it.result.totalAmount - it.result.totalTax)) }
                    }
                    if (s.isIntraState) {
                        AmountRow(stringResource(Res.string.ied_cgst), m(s.cgst))
                        AmountRow(stringResource(Res.string.ied_sgst), m(s.sgst))
                    } else {
                        AmountRow(stringResource(Res.string.ied_igst), m(s.igst))
                    }
                    if (s.cess.paise != 0L) AmountRow(stringResource(Res.string.ied_cess), m(s.cess))
                    if (s.reverseCharge && s.totalTax.paise != 0L) AmountRow(stringResource(Res.string.ied_less_gst_on_reverse_charge), "−" + m(s.totalTax))
                    if (s.roundOff.paise != 0L) AmountRow(stringResource(Res.string.ied_round_off), Fmt.inrSigned(s.roundOff))
                    // GST is charged and filed on the rupee value (CGST Rule 34).
                    state.inrSummary?.let { inr ->
                        HorizontalDivider(Modifier.padding(vertical = Spacing.xs))
                        Text(stringResource(Res.string.ied_in_rupees_at_rate, state.fields.exchangeRate.trim(), cur.orEmpty()), style = MaterialTheme.typography.labelMedium)
                        AmountRow(stringResource(Res.string.ied_taxable_value), inr.taxable + inr.chargesTaxable)
                        if (inr.totalTax.paise != 0L) AmountRow(stringResource(Res.string.ied_igst), inr.igst + inr.cgst + inr.sgst)
                        if (inr.cess.paise != 0L) AmountRow(stringResource(Res.string.ied_cess), inr.cess)
                        AmountRow(stringResource(Res.string.ied_total), inr.grandTotal, emphasize = true)
                    }
                    HorizontalDivider(Modifier.padding(top = Spacing.xs))
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = Spacing.xs), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedButton(onClick = onSaveDraft, enabled = canSave, modifier = Modifier.weight(1f)) {
                    Text(stringResource(Res.string.ied_save_draft), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                PrimaryButton(
                    if (state.type.isIssueOnly()) stringResource(Res.string.ied_save_and_issue) else stringResource(Res.string.ied_save_and_post),
                    onPost,
                    Modifier.weight(1f),
                    enabled = canSave || state.saving,
                    busy = state.saving,
                    busyText = stringResource(Res.string.ied_saving),
                )
            }
        }
    }
}

/** The sale's due date from the party's credit terms, and a warning when it takes the party past its credit limit. */
@Composable
private fun CreditTermsNote(container: AppContainer, session: Session, party: app.openbill.core.domain.model.Party?, date: kotlinx.datetime.LocalDate?, total: Money?) {
    party ?: return
    val balance by androidx.compose.runtime.produceState<Money?>(null, party.id, party.creditLimit) {
        value = if (party.creditLimit == null) null
        else runCatching { container.repositories.ledger.partyBalance(session.firm.id, party.id, kotlinx.datetime.LocalDate(9999, 12, 31)).net }.getOrNull()
    }
    val due = date?.let { party.dueDateFor(it) }
    if (due != null) {
        Text(stringResource(Res.string.ied_due_date_with_credit, Fmt.date(due), party.creditDays ?: 0), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val over = balance?.let { party.overCreditLimit(it, total ?: Money.ZERO) }
    if (over != null) {
        val blocks = session.settings.blockOverCreditLimit
        val warningText = if (total == null) {
            stringResource(Res.string.ied_credit_limit_warning_sale, party.name, Fmt.inr(balance!!), Fmt.inr(over), Fmt.inr(party.creditLimit!!))
        } else {
            stringResource(Res.string.ied_credit_limit_warning_invoice, party.name, Fmt.inr(balance!!), Fmt.inr(over), Fmt.inr(party.creditLimit!!))
        }
        Text(
            warningText + if (blocks) " " + stringResource(Res.string.ied_posting_blocked_credit_limit) else "",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
internal fun LineEditor(
    form: LineForm?,
    batches: List<Pair<Batch, Quantity>>,
    slabs: List<Rate>,
    slabDate: kotlinx.datetime.LocalDate,
    purchase: Boolean,
    preview: (LineForm) -> Money?,
    onSave: (LineForm) -> Map<String, UiText>,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
    /** Foreign-currency invoice: rates and discounts are typed in this currency. */
    currency: String? = null,
) {
    // While the editor animates out (form == null) it keeps showing the last edited values.
    val holder = remember { object { var last = LineForm() } }
    var edit by remember(form) { mutableStateOf(form ?: holder.last) }
    var errors by remember(form) { mutableStateOf(emptyMap<String, UiText>()) }
    var pickRate by remember { mutableStateOf(false) }
    if (form != null) holder.last = edit
    val current = edit
    // The repository refuses these changes to an item's selling terms without price rights.
    val termsLocked = !purchase && current.itemId != null &&
        !app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.MANAGE_MASTERS)
    FullScreenEditor(
        visible = form != null,
        title = if (current.key == null) stringResource(Res.string.ied_add_line) else stringResource(Res.string.ied_edit_line),
        confirmLabel = stringResource(Res.string.ied_done),
        onConfirm = { errors = onSave(edit) },
        onClose = onDismiss,
    ) {
        FormColumn {
            FormField(stringResource(Res.string.ied_description_required), current.description, { edit = edit.copy(description = it) }, error = errors["description"]?.text())
            FormField(
                stringResource(Res.string.ied_hsn_sac),
                current.hsnSac.orEmpty(),
                { edit = edit.copy(hsnSac = it.filter(Char::isDigit).take(8)) },
                error = errors["hsn"]?.text(),
                keyboardType = KeyboardType.Number,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                FormField(
                    stringResource(Res.string.ied_quantity),
                    current.quantity,
                    { edit = LineRules.withQuantity(edit, it) },
                    error = errors["quantity"]?.text(),
                    keyboardType = KeyboardType.Decimal,
                    suffix = current.unit,
                    modifier = Modifier.weight(1f),
                )
                FormField(
                    stringResource(Res.string.ied_rate),
                    current.rate,
                    { edit = edit.copy(rate = it) },
                    error = errors["rate"]?.text(),
                    keyboardType = KeyboardType.Decimal,
                    prefix = if (currency == null) "₹" else "$currency ",
                    modifier = Modifier.weight(1f),
                )
            }
            current.rateHint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            val alt = current.altUnit
            val factor = current.altFactor
            if (alt != null && factor != null && !current.altUsed) {
                val converted = LineRules.fromAltUnits(current.quantity, factor)
                TextButton(enabled = converted != null, onClick = { edit = LineRules.useAltUnits(edit) }) {
                    Text(stringResource(Res.string.ied_alt_unit_conversion, current.quantity.ifBlank { "0" }, alt, converted ?: "?", current.unit.orEmpty()))
                }
            }
            FormField(
                stringResource(Res.string.ied_discount),
                current.discount,
                { edit = edit.copy(discount = it) },
                error = errors["discount"]?.text(),
                supporting = if (currency != null) stringResource(Res.string.ied_discount_supporting_in_currency, currency) else stringResource(Res.string.ied_discount_supporting),
                imeAction = ImeAction.Done,
                onImeAction = { errors = onSave(edit) },
            )
            FormField(
                stringResource(Res.string.ied_free_quantity),
                current.freeQuantity,
                { edit = edit.copy(freeQuantity = it) },
                error = errors["free"]?.text(),
                keyboardType = KeyboardType.Decimal,
                suffix = current.unit,
                supporting = stringResource(if (termsLocked) Res.string.party_set_by_owner_or_manager else Res.string.ied_bonus_units_supporting),
                readOnly = termsLocked,
            )
            PickerField(
                stringResource(Res.string.ied_gst_rate_label),
                "${Fmt.percent(current.gstRate)}%",
                { if (!termsLocked) pickRate = true },
                supporting = if (termsLocked) stringResource(Res.string.party_set_by_owner_or_manager) else null,
                trailingIcon = if (termsLocked) null else Icons.Filled.ArrowDropDown,
                // Tax-rate advisory: the versioned slab schedule says this rate is not in force.
                error = if (current.gstRate !in slabs) stringResource(Res.string.ied_not_a_gst_slab_on_date, Fmt.percent(current.gstRate), Fmt.date(slabDate)) else null,
            )
            if (purchase) {
                ListItem(
                    headlineContent = { Text(stringResource(Res.string.ied_input_tax_credit)) },
                    supportingContent = { Text(if (current.itcEligible) stringResource(Res.string.ied_itc_claimed) else stringResource(Res.string.ied_itc_not_claimable)) },
                    trailingContent = { Switch(checked = current.itcEligible, onCheckedChange = null) },
                    colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    modifier = Modifier.toggleable(value = current.itcEligible, role = Role.Switch) { edit = edit.copy(itcEligible = it) },
                )
            }
            LaunchedEffect(batches) {
                val first = batches.firstOrNull()?.first
                if (first != null && edit.batchNumber.isBlank()) edit = edit.copy(batchNumber = first.batchNumber, expiryDate = first.expiryDate)
            }
            if (current.trackBatch && batches.isNotEmpty()) {
                Text(stringResource(Res.string.ied_batch_fefo), style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    batches.forEach { (b, qty) ->
                        val label = listOfNotNull(b.batchNumber, b.expiryDate?.let { stringResource(Res.string.ied_batch_exp, Fmt.date(it)) }, stringResource(Res.string.ied_qty_left, Fmt.qty(qty))).joinToString(" · ")
                        SelectableChip(label, current.batchNumber == b.batchNumber, { edit = edit.copy(batchNumber = b.batchNumber, expiryDate = b.expiryDate) })
                    }
                }
                errors["batch"]?.let { Text(it.text(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            } else if (current.trackBatch) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    FormField(stringResource(Res.string.ied_batch_number_required), current.batchNumber, { edit = edit.copy(batchNumber = it) }, Modifier.weight(1f), error = errors["batch"]?.text())
                    DateField(stringResource(Res.string.ied_expiry), current.expiryDate, { edit = edit.copy(expiryDate = it) }, Modifier.weight(1f), onClear = { edit = edit.copy(expiryDate = null) })
                }
            }
            if (current.trackSerial) {
                FormField(
                    stringResource(Res.string.ied_serials_required),
                    current.serials,
                    { edit = edit.copy(serials = it) },
                    error = errors["serials"]?.text(),
                    singleLine = false,
                    supporting = stringResource(Res.string.ied_serials_supporting, LineRules.serialList(current.serials).size),
                )
                BarcodeScanButton(onScanned = { code -> edit = edit.copy(serials = (edit.serials.trim() + "\n" + code).trim()) })
            }
            ListItem(
                headlineContent = { Text(stringResource(Res.string.ied_rate_includes_gst)) },
                supportingContent = { Text(stringResource(if (termsLocked) Res.string.party_set_by_owner_or_manager else Res.string.ied_rate_includes_gst_supporting)) },
                trailingContent = { Switch(checked = current.inclusive, onCheckedChange = null, enabled = !termsLocked) },
                colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                modifier = Modifier.toggleable(value = current.inclusive, enabled = !termsLocked, role = Role.Switch) { edit = edit.copy(inclusive = it) },
            )
            OutlinedCard(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(Spacing.lg), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.ied_line_total), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    AnimatedMoney(preview(current), MaterialTheme.typography.titleLarge, currency = currency)
                }
            }
            val key = current.key
            if (key != null) {
                TextButton(onClick = { onDelete(key) }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                    Text(stringResource(Res.string.ied_remove_line))
                }
            }
            Spacer(Modifier.height(Spacing.lg))
        }
    }
    if (pickRate) {
        GstRateSheet(slabs, current.gstRate, { r -> edit = edit.copy(gstRate = r); pickRate = false }, { pickRate = false })
    }
}

/** Non-posting documents: numbered when issued, no stock or ledger effect. */
internal fun VoucherType.isIssueOnly(): Boolean =
    this == VoucherType.QUOTATION || this == VoucherType.PROFORMA || this == VoucherType.DELIVERY_CHALLAN || isOrder()

/** Supplier-side documents: party is a supplier, items are priced at purchase price. */
internal fun VoucherType.isPurchaseSide(): Boolean =
    this == VoucherType.PURCHASE || this == VoucherType.DEBIT_NOTE || this == VoucherType.PURCHASE_ORDER
