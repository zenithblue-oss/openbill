package app.openbill.ui.pos

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusable
import app.openbill.ui.nav.AskBeforeLeaving
import app.openbill.ui.nav.LocalKeyRootFocus
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.openbill.core.domain.model.Account
import app.openbill.core.domain.model.AccountType
import app.openbill.core.domain.model.Batch
import app.openbill.core.domain.model.Item
import app.openbill.core.domain.model.Party
import app.openbill.core.domain.model.PaymentMethod
import app.openbill.core.domain.model.Voucher
import app.openbill.core.domain.model.needsReference
import app.openbill.core.domain.service.StockPosition
import app.openbill.core.domain.usecase.PosCheckout
import app.openbill.ui.labelRes
import app.openbill.core.domain.usecase.PosSettlement
import app.openbill.core.domain.usecase.PosTender
import app.openbill.core.model.Money
import app.openbill.core.model.Quantity
import app.openbill.ui.AppContainer
import app.openbill.ui.BackHandlerSlot
import app.openbill.ui.Session
import app.openbill.ui.barcode.BarcodeScanButton
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.components.AmountRow
import app.openbill.ui.components.AppSnackbarHost
import app.openbill.ui.components.AppTopBar
import app.openbill.ui.components.LoadingState
import app.openbill.ui.components.LocalAppMessages
import app.openbill.ui.components.PickerSheet
import app.openbill.ui.components.PrimaryButton
import app.openbill.ui.components.SelectableChip
import app.openbill.ui.format.Fmt
import app.openbill.ui.format.Parse
import app.openbill.ui.inventory.Inventory
import app.openbill.ui.invoice.DraftLine
import app.openbill.ui.invoice.InvoiceEditorModel
import app.openbill.ui.invoice.InvoiceMath
import app.openbill.ui.invoice.KeepUnsavedBill
import app.openbill.ui.invoice.LineEditor
import app.openbill.ui.invoice.LineForm
import app.openbill.ui.invoice.LineRules
import app.openbill.ui.items.gstSlabsOn
import app.openbill.ui.money.refLabel
import app.openbill.ui.nav.LocalSearchFocus
import app.openbill.ui.parties.summaryLine
import app.openbill.ui.theme.Spacing
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import app.openbill.ui.res.Res
import app.openbill.ui.res.pos_shortcut_f2_key
import app.openbill.ui.res.pos_shortcut_f2_desc
import app.openbill.ui.res.pos_shortcut_f3_key
import app.openbill.ui.res.pos_shortcut_f3_desc
import app.openbill.ui.res.pos_shortcut_f4_key
import app.openbill.ui.res.pos_shortcut_f4_desc
import app.openbill.ui.res.pos_shortcut_f6_key
import app.openbill.ui.res.pos_shortcut_f6_desc
import app.openbill.ui.res.pos_shortcut_f8_key
import app.openbill.ui.res.pos_shortcut_f8_desc
import app.openbill.ui.res.pos_shortcut_f9_key
import app.openbill.ui.res.pos_shortcut_f9_desc
import app.openbill.ui.res.pos_shortcut_f12_key
import app.openbill.ui.res.pos_shortcut_f12_desc
import app.openbill.ui.res.pos_shortcut_enter_key
import app.openbill.ui.res.pos_shortcut_enter_desc
import app.openbill.ui.res.pos_shortcut_esc_key
import app.openbill.ui.res.pos_shortcut_esc_desc
import app.openbill.ui.res.pos_shortcut_f1_key
import app.openbill.ui.res.pos_shortcut_f1_desc
import app.openbill.ui.res.pos_keyboard_shortcuts_title
import app.openbill.ui.res.pos_shortcuts_device_hint
import app.openbill.ui.res.pos_title
import app.openbill.ui.res.pos_title_held_bill
import app.openbill.ui.res.pos_held_bills_count
import app.openbill.ui.res.pos_keys
import app.openbill.ui.res.pos_start_a_new_bill
import app.openbill.ui.res.pos_search_items_placeholder
import app.openbill.ui.res.pos_no_items_yet
import app.openbill.ui.res.pos_no_item_matches
import app.openbill.ui.res.pos_add_item_cd
import app.openbill.ui.res.pos_add_item_with_stock_cd
import app.openbill.ui.res.pos_set_price
import app.openbill.ui.res.pos_customer
import app.openbill.ui.res.pos_customer_choose
import app.openbill.ui.res.pos_customer_name
import app.openbill.ui.res.pos_scan_or_tap_to_start
import app.openbill.ui.res.pos_edit_line_cd
import app.openbill.ui.res.pos_line_discount
import app.openbill.ui.res.pos_one_less_cd
import app.openbill.ui.res.pos_one_more_cd
import app.openbill.ui.res.pos_party_rate_hint
import app.openbill.ui.res.pos_discount
import app.openbill.ui.res.pos_taxable_value
import app.openbill.ui.res.pos_cgst_sgst
import app.openbill.ui.res.pos_igst
import app.openbill.ui.res.pos_round_off
import app.openbill.ui.res.pos_total_n_items
import app.openbill.ui.res.pos_hold
import app.openbill.ui.res.pos_new
import app.openbill.ui.res.pos_pay_amount
import app.openbill.ui.res.pos_saving
import app.openbill.ui.res.pos_could_not_set_up_cash_sale_customer
import app.openbill.ui.res.pos_add_item_before_holding
import app.openbill.ui.res.pos_bill_held_resume_f6
import app.openbill.ui.res.pos_add_item_first
import app.openbill.ui.res.pos_total_must_be_above_zero
import app.openbill.ui.res.pos_walk_in_customer_summary
import app.openbill.ui.res.pos_sale_complete
import app.openbill.ui.res.pos_sale_complete_number
import app.openbill.ui.res.pos_change_due
import app.openbill.ui.res.pos_paid
import app.openbill.ui.res.pos_on_customer_account
import app.openbill.ui.res.pos_new_bill
import app.openbill.ui.res.pos_open_invoice
import app.openbill.ui.res.pos_print_receipt
import app.openbill.ui.res.pos_held_bills_title
import app.openbill.ui.res.pos_no_bills_on_hold
import app.openbill.ui.res.pos_no_customer
import app.openbill.ui.res.pos_held_bill_headline
import app.openbill.ui.res.pos_held_bill_supporting
import app.openbill.ui.res.pos_held_bill_supporting_open
import app.openbill.ui.res.pos_discard_held_bill_cd
import app.openbill.ui.res.pos_resume
import app.openbill.ui.res.pos_close
import app.openbill.ui.res.pos_discard_held_bill_title
import app.openbill.ui.res.pos_discard_held_bill_text
import app.openbill.ui.res.pos_held_bill_discarded
import app.openbill.ui.res.pos_could_not_discard
import app.openbill.ui.res.pos_discard
import app.openbill.ui.res.pos_keep
import app.openbill.ui.res.pos_hold_bill_title
import app.openbill.ui.res.pos_hold_bill_text
import app.openbill.ui.res.pos_hold_action
import app.openbill.ui.res.pos_cancel
import app.openbill.ui.res.pos_discard_changes
import app.openbill.ui.res.pos_enter_amount_above_zero
import app.openbill.ui.res.pos_add_cash_account_first
import app.openbill.ui.res.pos_add_bank_account_to_take
import app.openbill.ui.res.pos_pay_total_title
import app.openbill.ui.res.pos_remove_payment_cd
import app.openbill.ui.res.pos_no_cash_account
import app.openbill.ui.res.pos_no_bank_account_to_take
import app.openbill.ui.res.pos_method_amount
import app.openbill.ui.res.pos_optional
import app.openbill.ui.res.pos_add_payment_method
import app.openbill.ui.res.pos_tendered
import app.openbill.ui.res.pos_on_party_account
import app.openbill.ui.res.pos_still_to_pay
import app.openbill.ui.res.pos_complete_sale
import app.openbill.ui.res.pos_posting
import app.openbill.ui.UiText
import app.openbill.ui.labelRes
import app.openbill.ui.res.misc_pos_stock_out_with_qty
import app.openbill.ui.res.misc_pos_stock_out
import app.openbill.ui.res.misc_pos_stock_low
import app.openbill.ui.res.misc_pos_stock_in
import app.openbill.ui.res.pos_back

/** Keys of the POS counter, shown by F1 and the keyboard button. */
internal val POS_SHORTCUTS = listOf(
    Res.string.pos_shortcut_f2_key to Res.string.pos_shortcut_f2_desc,
    Res.string.pos_shortcut_f3_key to Res.string.pos_shortcut_f3_desc,
    Res.string.pos_shortcut_f4_key to Res.string.pos_shortcut_f4_desc,
    Res.string.pos_shortcut_f6_key to Res.string.pos_shortcut_f6_desc,
    Res.string.pos_shortcut_f8_key to Res.string.pos_shortcut_f8_desc,
    Res.string.pos_shortcut_f9_key to Res.string.pos_shortcut_f9_desc,
    Res.string.pos_shortcut_f12_key to Res.string.pos_shortcut_f12_desc,
    Res.string.pos_shortcut_enter_key to Res.string.pos_shortcut_enter_desc,
    Res.string.pos_shortcut_esc_key to Res.string.pos_shortcut_esc_desc,
    Res.string.pos_shortcut_f1_key to Res.string.pos_shortcut_f1_desc,
)

/** One payment line in the pay dialog, as typed. */
private data class TenderRow(val method: PaymentMethod, val accountId: String?, val amount: String, val reference: String = "")

/**
 * Stock on hand for a POS item tile in the bill's [godownId] (all godowns when none is set), as
 * text plus whether it is short (out of stock or at/below the low-stock level). Null for services
 * and items without stock tracking. The words carry the state, so it is not colour-only.
 */
internal fun posStockLabel(item: Item, position: StockPosition?, godownId: String?, unit: String?): Pair<UiText, Boolean>? {
    if (!item.trackInventory || item.isService) return null
    val byGodown = position?.byGodown.orEmpty()
    val onHand = if (godownId != null) byGodown[godownId] ?: Quantity.of(0)
    else Quantity.ofScaledUnits(byGodown.values.sumOf { it.scaledUnits })
    return when {
        onHand <= Quantity.of(0) -> (if (onHand < Quantity.of(0)) UiText(Res.string.misc_pos_stock_out_with_qty, Fmt.qtyUnit(onHand, unit)) else UiText(Res.string.misc_pos_stock_out)) to true
        item.lowStockLevel?.let { onHand <= it } == true -> UiText(Res.string.misc_pos_stock_low, Fmt.qtyUnit(onHand, unit)) to true
        else -> UiText(Res.string.misc_pos_stock_in, Fmt.qtyUnit(onHand, unit)) to false
    }
}

private data class SaleDone(val voucherId: String, val number: String?, val settlement: PosSettlement)

/**
 * POS counter billing. The bill is an ordinary sale invoice edited through [InvoiceEditorModel]
 * (same tax engine, validation and posting), entered item-first with the "Cash sale" customer
 * by default. Pay splits the total across tenders via [PosCheckout]; held bills are drafts with
 * [Voucher.heldAt], so they survive restarts and are in backups.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PosScreen(
    container: AppContainer,
    session: Session,
    voucherId: String?,
    onClose: () -> Unit,
    onReceipt: (voucherId: String) -> Unit,
    onOpenInvoice: (voucherId: String) -> Unit,
    backHandler: BackHandlerSlot = { _, _ -> },
) {
    val firm = session.firm
    val repos = container.repositories
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    // A bill is a draft id (resumed) or null (new); the counter starts a fresh model per bill.
    var billId by rememberSaveable { mutableStateOf(voucherId) }
    var billSeq by rememberSaveable { mutableIntStateOf(0) }
    val model = remember(billId, billSeq) { InvoiceEditorModel(container, session, billId, scope, pos = true) }
    KeepUnsavedBill(model)
    val state by model.state.collectAsState()
    val items by remember { repos.catalog.observeItems(firm.id) }.collectAsState(initial = emptyList())
    val units by remember { repos.catalog.observeUnits(firm.id) }.collectAsState(initial = emptyList())
    val parties by remember { repos.parties.observeParties(firm.id) }.collectAsState(initial = emptyList())
    val accounts by remember { repos.ledger.observeAccounts(firm.id) }.collectAsState(initial = emptyList())
    val held by remember { repos.vouchers.observeHeldBills(firm.id) }.collectAsState(initial = emptyList())
    val positions by remember { repos.stock.observeStockPositions(firm.id) }.collectAsState(initial = emptyMap())
    val unitSymbol = units.associate { it.id to it.symbol }
    LaunchedEffect(firm.id) { runCatching { repos.ledger.ensureSystemAccounts(firm.id, container.now()) } }

    var query by remember(billId, billSeq) { mutableStateOf("") }
    var searchError by remember { mutableStateOf<String?>(null) }
    var selectedKey by remember(billId, billSeq) { mutableStateOf<String?>(null) }
    var lineForm by remember { mutableStateOf<LineForm?>(null) }
    var pickParty by remember { mutableStateOf(false) }
    var showHeld by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var paying by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<SaleDone?>(null) }
    var discarding by remember { mutableStateOf<Voucher?>(null) }
    /** What to do once the user decides about the unsaved bill (hold, discard or cancel). */
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }

    val unsaved = state.loaded && state.dirty && state.lines.isNotEmpty()
    val cashParty = PosCheckout.isCashSale(state.party)
    val total = state.summary?.grandTotal
    // The chosen customer's special rates, applied to lines added after choosing them.
    val partyPrices: Map<String, app.openbill.core.model.Money> by remember(state.party?.id) {
        val id = state.party?.id
        if (id == null) kotlinx.coroutines.flow.flowOf(emptyMap<String, app.openbill.core.model.Money>())
        else container.repositories.parties.observePrices(id).map { l -> l.associate { p -> p.itemId to p.price } }
    }.collectAsState(initial = emptyMap<String, app.openbill.core.model.Money>())

    val msgAddItemBeforeHolding = stringResource(Res.string.pos_add_item_before_holding)
    val msgBillHeldResumeF6 = stringResource(Res.string.pos_bill_held_resume_f6)
    val partyRateHints = partyPrices.mapNotNull { (itemId, special) ->
        val item = items.firstOrNull { it.id == itemId }
        if (item != null) itemId to stringResource(Res.string.pos_party_rate_hint, Fmt.inr(special), Fmt.inr(item.salePrice))
        else null
    }.toMap()
    val msgAddItemFirst = stringResource(Res.string.pos_add_item_first)
    val msgTotalMustBeAboveZero = stringResource(Res.string.pos_total_must_be_above_zero)
    val walkInCustomerSummary = stringResource(Res.string.pos_walk_in_customer_summary)
    val msgHeldBillDiscarded = stringResource(Res.string.pos_held_bill_discarded)
    val msgCouldNotDiscard = stringResource(Res.string.pos_could_not_discard)

    // New bills start on the walk-in "Cash sale" customer.
    LaunchedEffect(model) {
        // A restored bill keeps its customer.
        if (billId != null || (model.restored.await() && model.state.value.party != null)) return@LaunchedEffect
        runCatching {
            val (party, isNew) = PosCheckout.cashSaleParty(repos.parties.observeParties(firm.id).first(), firm.id, firm.stateCode, container.now())
            if (isNew) repos.parties.saveParty(party)
            party
        }.onSuccess { model.setParty(it) }.onFailure { messages?.show(getString(Res.string.pos_could_not_set_up_cash_sale_customer, it.message ?: "")) }
    }

    fun newBill() {
        billId = null
        billSeq++
        searchError = null
    }

    fun guarded(action: () -> Unit) {
        if (unsaved) pending = action else action()
    }

    /** The counter shows no date: a bill opened before midnight, or held on an earlier day, is sold today. */
    fun useToday() = model.setDate(container.today().toString())

    fun hold(then: () -> Unit = ::newBill) {
        if (state.lines.isEmpty()) {
            messages?.show(msgAddItemBeforeHolding)
            return
        }
        useToday()
        model.save(post = false, hold = true) { _, _ ->
            messages?.show(msgBillHeldResumeF6)
            then()
        }
    }

    fun bump(line: DraftLine, delta: Int) {
        selectedKey = line.key
        if (line.serialNumbers.isNotEmpty()) {
            // Serial-tracked units are picked one by one in the line editor.
            lineForm = LineRules.fromDraft(line, items.firstOrNull { it.id == line.itemId })
            return
        }
        val units = line.quantity.scaledUnits + delta * 10_000L
        if (units <= 0L) {
            model.removeLine(line.key)
            return
        }
        val qty = Quantity.ofScaledUnits(units)
        val gross = InvoiceMath.gross(qty, line.rate)
        val discount = line.discountPercent?.let { InvoiceMath.percentOf(gross, it) } ?: if (line.discount > gross) gross else line.discount
        model.upsertLine(line.copy(quantity = qty, discount = discount))
    }

    fun addItem(item: Item) {
        searchError = null
        query = ""
        val alt = item.alternateUnitId?.let { unitSymbol[it] }
        val special = partyPrices[item.id]
        val form = LineRules.fromItem(
            item,
            unitSymbol[item.unitId],
            false,
            alt,
            special,
            partyRateHints[item.id],
        )
        if (item.trackInventory && !item.isService && (item.trackBatch || item.trackSerial)) {
            lineForm = form
            return
        }
        state.lines.lastOrNull { it.itemId == item.id && it.serialNumbers.isEmpty() }?.let { bump(it, 1); return }
        val (line, _) = LineRules.validate(form, model::newKey)
        if (line == null) {
            lineForm = form // e.g. no sale price yet: type the rate
        } else {
            model.upsertLine(line)
            selectedKey = line.key
        }
    }

    fun matching(q: String) = if (q.isEmpty()) items else items.filter {
        it.name.contains(q, true) || it.sku?.contains(q, true) == true || it.barcode?.equals(q, true) == true || it.hsnSac?.startsWith(q) == true ||
            it.customFields.any { f -> f.value.contains(q, true) }
    }
    val q = query.trim()
    val shown = matching(q)

    fun enter() {
        // Read now, not at the last composition: a scanner sets the query and enters it at once.
        val code = query.trim()
        if (code.isEmpty()) return
        scope.launch {
            val item = items.firstOrNull { it.barcode.equals(code, true) || it.sku.equals(code, true) }
                ?: runCatching { repos.catalog.findItemByBarcode(firm.id, code) }.getOrNull()
                ?: matching(code).firstOrNull()
            if (item == null) searchError = getString(Res.string.pos_no_item_matches, code) else addItem(item)
        }
    }

    fun selectedLine(): DraftLine? = state.lines.firstOrNull { it.key == selectedKey } ?: state.lines.lastOrNull()

    fun editSelected() {
        val line = selectedLine() ?: run { messages?.show(msgAddItemFirst); return }
        val item = items.firstOrNull { it.id == line.itemId }
        lineForm = LineRules.fromDraft(line, item, item?.alternateUnitId?.let { unitSymbol[it] })
    }

    fun pay() {
        if (state.lines.isEmpty()) {
            messages?.show(msgAddItemFirst)
            return
        }
        if (total == null || total <= Money.ZERO) {
            messages?.show(state.calcError ?: msgTotalMustBeAboveZero)
            return
        }
        paying = true
    }

    val requestClose = { guarded(onClose) }
    backHandler(unsaved) { pending = onClose }
    AskBeforeLeaving(unsaved) { go -> pending = { onClose(); go() } }
    backHandler(lineForm != null) { lineForm = null }

    val searchFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val sharedSearch = LocalSearchFocus.current
    DisposableEffect(sharedSearch) {
        val unregister = sharedSearch?.register(searchFocus)
        onDispose { unregister?.invoke() }
    }
    val overlay = lineForm != null || pickParty || showHeld || showHelp || paying || done != null || pending != null || discarding != null
    // Keyboard users (desktop, or a tablet with a keyboard or scanner) get the search field
    // focused. Touch users get a focused root instead, so the on-screen keyboard does not cover
    // the counter; typing or scanning there still lands in the search field (see [keys]).
    val rootFocus = remember { FocusRequester() }
    var searchFocused by remember { mutableStateOf(false) }
    val keyboardFirst = LocalKeyRootFocus.current != null || LocalInputModeManager.current.inputMode == InputMode.Keyboard
    LaunchedEffect(overlay, state.loaded, billSeq, billId) {
        if (!overlay && state.loaded) {
            runCatching { if (keyboardFirst) searchFocus.requestFocus() else rootFocus.requestFocus() }
            if (!keyboardFirst) keyboard?.hide()
        }
    }

    val keys = Modifier.onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown || overlay) return@onPreviewKeyEvent false
        val mod = e.isCtrlPressed || e.isMetaPressed
        val ch = e.utf16CodePoint
        when {
            !mod && !searchFocused && ch >= 32 && ch != 127 && e.key != Key.Spacebar -> {
                // A scanner or keyboard typing while the search field is not focused.
                query += ch.toChar()
                searchError = null
                runCatching { searchFocus.requestFocus() }
                true
            }
            !mod && !searchFocused && (e.key == Key.Enter || e.key == Key.NumPadEnter) && query.isNotBlank() -> { enter(); true }
            e.key == Key.F1 -> { showHelp = true; true }
            e.key == Key.F2 || (mod && e.key == Key.F) -> { runCatching { searchFocus.requestFocus() }; true }
            e.key == Key.F3 || e.key == Key.F4 -> { editSelected(); true }
            e.key == Key.F6 -> { showHeld = true; true }
            e.key == Key.F8 -> { hold(); true }
            e.key == Key.F9 || (mod && e.key == Key.N) -> { guarded(::newBill); true }
            e.key == Key.F12 || (mod && (e.key == Key.Enter || e.key == Key.NumPadEnter)) -> { pay(); true }
            else -> false
        }
    }

    Scaffold(
        modifier = keys.focusRequester(rootFocus).focusable(),
        topBar = {
            AppTopBar(
                if (billId == null) stringResource(Res.string.pos_title) else stringResource(Res.string.pos_title_held_bill),
                onBack = requestClose,
                actions = {
                    TextButton(onClick = { showHeld = true }) { Text(stringResource(Res.string.pos_held_bills_count, held.size)) }
                    TextButton(onClick = { showHelp = true }) { Text(stringResource(Res.string.pos_keys)) }
                },
            )
        },
        snackbarHost = { AppSnackbarHost() },
    ) { padding ->
        if (!state.loaded) {
            LoadingState(Modifier.padding(padding))
            return@Scaffold
        }
        if (state.failure != null && billId != null && state.voucherId == null) {
            // A held bill that can no longer be opened (posted or deleted elsewhere).
            Column(Modifier.padding(padding).padding(Spacing.lg)) {
                Text(state.failure!!, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = ::newBill) { Text(stringResource(Res.string.pos_start_a_new_bill)) }
            }
            return@Scaffold
        }
        BoxWithConstraints(Modifier.padding(padding).consumeWindowInsets(padding).imePadding().fillMaxSize()) {
            val landscape = maxWidth > maxHeight && maxWidth >= 600.dp
            val itemsPane: @Composable (Modifier) -> Unit = { m ->
                Column(m.padding(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it; searchError = null },
                            label = { Text(stringResource(Res.string.pos_search_items_placeholder)) },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            singleLine = true,
                            isError = searchError != null,
                            supportingText = searchError?.let { { Text(it) } },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { enter() }),
                            modifier = Modifier.weight(1f).focusRequester(searchFocus).onFocusChanged { searchFocused = it.isFocused }.onPreviewKeyEvent { e ->
                                // Hardware Enter (and HID barcode scanners) add the match.
                                if (e.type == KeyEventType.KeyDown && !e.isCtrlPressed && (e.key == Key.Enter || e.key == Key.NumPadEnter)) { enter(); true } else false
                            },
                        )
                        BarcodeScanButton(onScanned = { code -> query = code; enter() })
                    }
                    if (items.isEmpty()) {
                        Text(stringResource(Res.string.pos_no_items_yet), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else if (shown.isEmpty()) {
                        Text(stringResource(Res.string.pos_no_item_matches, q), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LazyVerticalGrid(
                        GridCells.Adaptive(150.dp),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                        modifier = Modifier.weight(1f),
                    ) {
                        items(shown, key = { it.id }) { item ->
                            val stock = posStockLabel(item, positions[item.id], state.godownId, unitSymbol[item.unitId])
                            val addCd = if (stock != null) {
                                stringResource(Res.string.pos_add_item_with_stock_cd, item.name, Fmt.inr(item.salePrice), stock.first.text())
                            } else {
                                stringResource(Res.string.pos_add_item_cd, item.name, Fmt.inr(item.salePrice))
                            }
                            OutlinedCard(
                                onClick = { addItem(item) },
                                modifier = Modifier.heightIn(min = 76.dp).semantics { contentDescription = addCd },
                            ) {
                                Column(Modifier.padding(Spacing.sm)) {
                                    app.openbill.ui.items.ItemThumbnail(container, item.id, item.name, Modifier.padding(bottom = Spacing.xs), size = 56.dp, monogram = false)
                                    Text(item.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        if (item.salePrice.paise == 0L) stringResource(Res.string.pos_set_price) else Fmt.inr(item.salePrice),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    stock?.let { (text, short) ->
                                        Text(
                                            text.text(),
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = if (short) FontWeight.Bold else null,
                                            color = if (short) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            val cartPane: @Composable (Modifier) -> Unit = { m ->
                Column(m.padding(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    OutlinedButton(onClick = { pickParty = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(stringResource(Res.string.pos_customer_name, state.party?.name ?: stringResource(Res.string.pos_customer_choose)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val listState = rememberLazyListState()
                    LaunchedEffect(state.lines.size) { if (state.lines.isNotEmpty()) listState.animateScrollToItem(state.lines.lastIndex) }
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
                        if (state.lines.isEmpty()) {
                            item { Text(stringResource(Res.string.pos_scan_or_tap_to_start), Modifier.padding(Spacing.md), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        items(state.lines, key = { it.key }) { line ->
                            val idx = state.lines.indexOf(line)
                            val lineTotal = state.summary?.lineResults?.getOrNull(idx)?.totalAmount
                            val selected = line.key == (selectedLine()?.key)
                            Row(
                                Modifier.fillMaxWidth()
                                    .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
                                    .clickable(onClickLabel = stringResource(Res.string.pos_edit_line_cd, line.description)) {
                                        selectedKey = line.key
                                        val item = items.firstOrNull { it.id == line.itemId }
                                        lineForm = LineRules.fromDraft(line, item, item?.alternateUnitId?.let { unitSymbol[it] })
                                    }
                                    .padding(horizontal = Spacing.xs, vertical = Spacing.xxs),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(line.description, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${Fmt.qtyUnit(line.quantity, line.unit)} × ${Fmt.inr(line.rate)}" +
                                            if (line.discount.paise != 0L) " " + stringResource(Res.string.pos_line_discount, Fmt.inr(line.discount)) else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = { bump(line, -1) }) {
                                    val oneLessCd = stringResource(Res.string.pos_one_less_cd, line.description)
                                    Text("−", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { contentDescription = oneLessCd })
                                }
                                Text(line.quantity.format(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.widthIn(min = 28.dp))
                                IconButton(onClick = { bump(line, 1) }) {
                                    Icon(Icons.Filled.Add, contentDescription = stringResource(Res.string.pos_one_more_cd, line.description))
                                }
                                Text(lineTotal?.let { Fmt.inr(it) } ?: "", style = MaterialTheme.typography.titleSmall, modifier = Modifier.widthIn(min = 88.dp))
                            }
                            HorizontalDivider()
                        }
                    }
                    val errors = (state.errors.values + listOfNotNull(state.calcError, state.failure)).distinct()
                    errors.forEach { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    state.summary?.let { s ->
                        if (s.discount.paise != 0L) AmountRow(stringResource(Res.string.pos_discount), s.discount, negative = true)
                        AmountRow(stringResource(Res.string.pos_taxable_value), s.taxable + s.chargesTaxable)
                        if (s.isIntraState) AmountRow(stringResource(Res.string.pos_cgst_sgst), s.cgst + s.sgst) else AmountRow(stringResource(Res.string.pos_igst), s.igst)
                        if (s.roundOff.paise != 0L) AmountRow(stringResource(Res.string.pos_round_off), Fmt.inrSigned(s.roundOff))
                        AmountRow(pluralStringResource(Res.plurals.pos_total_n_items, state.lines.size, state.lines.size), s.grandTotal, emphasize = true)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        OutlinedButton(onClick = { hold() }, enabled = !state.saving, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(stringResource(Res.string.pos_hold)) }
                        OutlinedButton(onClick = { guarded(::newBill) }, enabled = !state.saving, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(stringResource(Res.string.pos_new)) }
                        PrimaryButton(
                            stringResource(Res.string.pos_pay_amount, total?.let { Fmt.inr(it) } ?: ""), ::pay,
                            Modifier.weight(1.6f).heightIn(min = 56.dp),
                            enabled = state.lines.isNotEmpty(), busy = state.saving, busyText = stringResource(Res.string.pos_saving),
                        )
                    }
                }
            }
            if (landscape) {
                Row(Modifier.fillMaxSize()) {
                    itemsPane(Modifier.weight(1.1f).fillMaxHeight())
                    VerticalDivider()
                    cartPane(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    itemsPane(Modifier.weight(1f).fillMaxWidth())
                    HorizontalDivider()
                    cartPane(Modifier.weight(1.3f).fillMaxWidth())
                }
            }
        }
    }

    // Line editor (quantity, discount, rate, batch, serials) shared with the invoice editor.
    val batchItemId = lineForm?.takeIf { it.trackBatch }?.itemId
    val batches by produceState(emptyList<Pair<Batch, Quantity>>(), batchItemId, state.godownId) {
        value = if (batchItemId == null) emptyList() else runCatching {
            Inventory.fefo(repos.stock.observeBatches(batchItemId).first(), repos.stock.observeItemMovements(firm.id, batchItemId).first(), state.godownId)
        }.getOrDefault(emptyList())
    }
    val today = container.today()
    LineEditor(
        form = lineForm,
        batches = batches,
        slabs = remember(today) { gstSlabsOn(today) },
        slabDate = today,
        purchase = false,
        preview = { f -> runCatching { model.previewTotal(f) }.getOrNull() },
        onSave = { f ->
            val (line, errors) = LineRules.validate(f, model::newKey)
            if (line != null) {
                model.upsertLine(line)
                selectedKey = line.key
                lineForm = null
            }
            errors
        },
        onDelete = { key -> model.removeLine(key); lineForm = null },
        onDismiss = { lineForm = null },
    )

    if (pickParty) {
        PickerSheet(
            title = stringResource(Res.string.pos_customer),
            options = parties.filter { it.deletedAt == null },
            label = { it.name },
            supporting = { if (PosCheckout.isCashSale(it)) walkInCustomerSummary else it.summaryLine() },
            selected = { it.id == state.party?.id },
            key = { it.id },
            searchable = true,
            onSelect = { model.setParty(it); pickParty = false },
            onDismiss = { pickParty = false },
        )
    }

    if (paying && total != null) {
        PayDialog(
            total = total,
            accounts = accounts,
            creditParty = state.party?.takeIf { !cashParty },
            referenceRequired = session.settings.requirePaymentReference,
            busy = state.saving,
            failure = (state.errors.values + listOfNotNull(state.failure)).firstOrNull(),
            onDismiss = { if (!state.saving) paying = false },
            onComplete = { tenders, settlement ->
                // Posting and payments are one transaction: a failure leaves the bill an unposted draft.
                var number: String? = null
                useToday()
                model.save(
                    post = true,
                    poster = { id ->
                        number = PosCheckout.postAndSettle(repos, container.postVoucher, id, firm.stateCode, tenders, settlement, container::newId, container.now()).first.number
                    },
                ) { id, posted ->
                    if (!posted) return@save
                    paying = false
                    done = SaleDone(id, number, settlement)
                }
            },
        )
    }

    done?.let { d ->
        val finish = { done = null; newBill() }
        AlertDialog(
            onDismissRequest = finish,
            title = {
                Text(
                    if (d.number != null) stringResource(Res.string.pos_sale_complete_number, d.number)
                    else stringResource(Res.string.pos_sale_complete),
                )
            },
            text = {
                Column(Modifier.onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter)) { finish(); true } else false }) {
                    if (d.settlement.change > Money.ZERO) {
                        Text(stringResource(Res.string.pos_change_due), style = MaterialTheme.typography.titleMedium)
                        Text(Fmt.inr(d.settlement.change), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                    }
                    AmountRow(stringResource(Res.string.pos_paid), d.settlement.paid)
                    if (d.settlement.credit > Money.ZERO) AmountRow(stringResource(Res.string.pos_on_customer_account), d.settlement.credit)
                }
            },
            confirmButton = { Button(onClick = finish) { Text(stringResource(Res.string.pos_new_bill)) } },
            dismissButton = {
                Row {
                    TextButton(onClick = { done = null; newBill(); onOpenInvoice(d.voucherId) }) { Text(stringResource(Res.string.pos_open_invoice)) }
                    TextButton(onClick = { done = null; newBill(); onReceipt(d.voucherId) }) { Text(stringResource(Res.string.pos_print_receipt)) }
                }
            },
        )
    }

    if (showHeld) {
        AlertDialog(
            onDismissRequest = { showHeld = false },
            title = { Text(stringResource(Res.string.pos_held_bills_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (held.isEmpty()) Text(stringResource(Res.string.pos_no_bills_on_hold))
                    held.forEach { v ->
                        val at = v.heldAt!!.toLocalDateTime(container.timeZone)
                        val time = "${at.hour.toString().padStart(2, '0')}:${at.minute.toString().padStart(2, '0')}" + if (at.date != today) " ${Fmt.date(at.date)}" else ""
                        val who = parties.firstOrNull { it.id == v.partyId }?.name ?: stringResource(Res.string.pos_no_customer)
                        ListItem(
                            headlineContent = { Text(pluralStringResource(Res.plurals.pos_held_bill_headline, v.lines.size, Fmt.inr(v.total), v.lines.size)) },
                            supportingContent = {
                                Text(
                                    if (v.id == billId) stringResource(Res.string.pos_held_bill_supporting_open, who, time)
                                    else stringResource(Res.string.pos_held_bill_supporting, who, time),
                                )
                            },
                            trailingContent = {
                                IconButton(onClick = { discarding = v }) { Icon(Icons.Filled.Delete, contentDescription = stringResource(Res.string.pos_discard_held_bill_cd, Fmt.inr(v.total))) }
                            },
                            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                            modifier = Modifier.clickable(role = Role.Button, onClickLabel = stringResource(Res.string.pos_resume)) {
                                showHeld = false
                                if (v.id != billId) guarded { billId = v.id; billSeq++ }
                            },
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showHeld = false }) { Text(stringResource(Res.string.pos_close)) } },
        )
    }

    discarding?.let { v ->
        AlertDialog(
            onDismissRequest = { discarding = null },
            title = { Text(stringResource(Res.string.pos_discard_held_bill_title)) },
            text = { Text(stringResource(Res.string.pos_discard_held_bill_text, Fmt.inr(v.total))) },
            confirmButton = {
                TextButton(onClick = {
                    discarding = null
                    scope.launch {
                        runCatching { repos.vouchers.softDeleteDraft(v.id, container.now()) }
                            .onSuccess {
                                messages?.show(msgHeldBillDiscarded)
                                if (v.id == billId) newBill()
                            }
                            .onFailure { messages?.show(it.message ?: msgCouldNotDiscard) }
                    }
                }) { Text(stringResource(Res.string.pos_discard), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { discarding = null }) { Text(stringResource(Res.string.pos_keep)) } },
        )
    }

    pending?.let { action ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(Res.string.pos_hold_bill_title)) },
            text = { Text(stringResource(Res.string.pos_hold_bill_text, state.lines.size)) },
            confirmButton = { TextButton(onClick = { pending = null; hold(then = action) }) { Text(stringResource(Res.string.pos_hold_action)) } },
            dismissButton = {
                Row {
                    TextButton(onClick = { pending = null }) { Text(stringResource(Res.string.pos_cancel)) }
                    TextButton(onClick = { pending = null; action() }) { Text(stringResource(Res.string.pos_discard_changes), color = MaterialTheme.colorScheme.error) }
                }
            },
        )
    }

    if (showHelp) {
        AlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text(stringResource(Res.string.pos_keyboard_shortcuts_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    POS_SHORTCUTS.forEach { (k, what) -> AmountRow(stringResource(what), stringResource(k)) }
                    Text(stringResource(Res.string.pos_shortcuts_device_hint), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { showHelp = false }) { Text(stringResource(Res.string.pos_close)) } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PayDialog(
    total: Money,
    accounts: List<Account>,
    creditParty: Party?,
    referenceRequired: Boolean,
    busy: Boolean,
    failure: String?,
    onDismiss: () -> Unit,
    onComplete: (List<PosTender>, PosSettlement) -> Unit,
) {
    val cash = accounts.filter { it.type == AccountType.CASH }
    val bank = accounts.filter { it.type == AccountType.BANK }
    fun accountsFor(m: PaymentMethod) = if (m == PaymentMethod.CASH) cash else bank
    val rows = remember { mutableStateListOf(TenderRow(PaymentMethod.CASH, cash.firstOrNull()?.id, total.format())) }
    var error by remember { mutableStateOf<String?>(null) }
    val firstField = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstField.requestFocus() } }

    val msgEnterAmountAboveZero = stringResource(Res.string.pos_enter_amount_above_zero)
    val msgAddCashAccountFirst = stringResource(Res.string.pos_add_cash_account_first)
    val msgAddBankAccountByMethod = PaymentMethod.entries.associateWith { m ->
        stringResource(Res.string.pos_add_bank_account_to_take, stringResource(m.labelRes()))
    }

    val amounts = rows.map { Parse.money(it.amount) }
    val tendered = amounts.fold(Money.ZERO) { t, a -> t + (a ?: Money.ZERO) }

    fun add(m: PaymentMethod) {
        val left = total - tendered
        rows.add(TenderRow(m, accountsFor(m).firstOrNull()?.id, if (left > Money.ZERO) left.format() else ""))
        error = null
    }

    fun submit() {
        if (busy) return
        error = null
        val tenders = rows.mapIndexed { i, r ->
            val amount = amounts[i]?.takeIf { it > Money.ZERO } ?: run { error = msgEnterAmountAboveZero; return }
            val account = r.accountId ?: run {
                error = if (r.method == PaymentMethod.CASH) msgAddCashAccountFirst else msgAddBankAccountByMethod[r.method]
                return
            }
            PosTender(r.method, account, amount, r.reference.trim().ifEmpty { null })
        }
        runCatching { PosCheckout.settle(total, tenders, creditAllowed = creditParty != null, referenceRequired = referenceRequired) }
            .onSuccess { onComplete(tenders, it) }
            .onFailure { error = it.message }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.pos_pay_total_title, Fmt.inr(total))) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()).onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter)) { submit(); true } else false
                },
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                rows.forEachIndexed { i, r ->
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.Center) {
                            listOf(PaymentMethod.CASH, PaymentMethod.UPI, PaymentMethod.CARD, PaymentMethod.BANK).forEach { m ->
                                SelectableChip(stringResource(m.labelRes()), r.method == m, {
                                    rows[i] = r.copy(method = m, accountId = accountsFor(m).firstOrNull()?.id)
                                    error = null
                                })
                            }
                            if (rows.size > 1) {
                                IconButton(onClick = { rows.removeAt(i) }) { Icon(Icons.Filled.Delete, contentDescription = stringResource(Res.string.pos_remove_payment_cd, stringResource(r.method.labelRes()))) }
                            }
                        }
                        val choices = accountsFor(r.method)
                        if (choices.size > 1) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                choices.forEach { a -> SelectableChip(a.name, r.accountId == a.id, { rows[i] = r.copy(accountId = a.id) }) }
                            }
                        } else if (choices.isEmpty()) {
                            Text(
                                if (r.method == PaymentMethod.CASH) stringResource(Res.string.pos_no_cash_account)
                                else stringResource(Res.string.pos_no_bank_account_to_take, stringResource(r.method.labelRes())),
                                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            OutlinedTextField(
                                r.amount, { v -> rows[i] = r.copy(amount = v); error = null },
                                label = { Text(stringResource(Res.string.pos_method_amount, stringResource(r.method.labelRes()))) },
                                prefix = { Text("₹") },
                                singleLine = true,
                                isError = amounts[i] == null && r.amount.isNotBlank(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f).let { if (i == 0) it.focusRequester(firstField) else it },
                            )
                            if (r.method != PaymentMethod.CASH) {
                                OutlinedTextField(
                                    r.reference, { v -> rows[i] = r.copy(reference = v.take(40)); error = null },
                                    label = { Text(stringResource(refLabel(r.method)) + if (r.method.needsReference(referenceRequired)) " *" else " " + stringResource(Res.string.pos_optional)) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    HorizontalDivider()
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    listOf(PaymentMethod.CASH, PaymentMethod.UPI, PaymentMethod.CARD, PaymentMethod.BANK).forEach { m ->
                        TextButton(onClick = { add(m) }) { Text(stringResource(Res.string.pos_add_payment_method, stringResource(m.labelRes()))) }
                    }
                }
                AmountRow(stringResource(Res.string.pos_tendered), tendered)
                when {
                    tendered > total -> AmountRow(stringResource(Res.string.pos_change_due), tendered - total, emphasize = true)
                    tendered < total && creditParty != null -> AmountRow(stringResource(Res.string.pos_on_party_account, creditParty.name), total - tendered, emphasize = true)
                    tendered < total -> AmountRow(stringResource(Res.string.pos_still_to_pay), total - tendered, emphasize = true)
                }
                (error ?: failure)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            PrimaryButton(stringResource(Res.string.pos_complete_sale), ::submit, busy = busy, busyText = stringResource(Res.string.pos_posting))
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(Res.string.pos_back)) } },
    )
}
