package app.openbill.ui.parties

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import app.openbill.core.domain.model.AddressKind
import app.openbill.core.domain.model.ExportDetails
import app.openbill.core.domain.model.OpeningBalanceType
import app.openbill.core.domain.model.Party
import app.openbill.core.domain.model.PartyAddress
import app.openbill.core.domain.model.PartyType
import app.openbill.core.model.Money
import app.openbill.core.tax.IndianState
import app.openbill.ui.AppContainer
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.components.LocalWidthClass
import app.openbill.ui.BackHandlerSlot
import app.openbill.ui.Session
import app.openbill.ui.components.AppSearchBar
import app.openbill.ui.components.AppSnackbarHost
import app.openbill.ui.components.AppTopBar
import app.openbill.ui.components.CenteredContent
import app.openbill.ui.components.CollapsingTopBar
import app.openbill.ui.components.DiscardChangesDialog
import app.openbill.ui.nav.AskBeforeLeaving
import app.openbill.ui.components.EmptyState
import app.openbill.ui.components.FormColumn
import app.openbill.ui.components.FormField
import app.openbill.ui.components.LoadingState
import app.openbill.ui.components.LocalAppMessages
import app.openbill.ui.components.PickerField
import app.openbill.ui.components.PrimaryButton
import app.openbill.ui.components.SectionHeader
import app.openbill.ui.components.SelectableChip
import app.openbill.ui.components.pageGutter
import app.openbill.ui.format.Fmt
import app.openbill.ui.format.Parse
import app.openbill.ui.forms.Validation
import app.openbill.ui.invoice.Monogram
import app.openbill.ui.setup.StatePickerSheet
import app.openbill.ui.theme.LocalReducedMotion
import app.openbill.ui.theme.Motion
import app.openbill.ui.theme.Spacing
import app.openbill.ui.theme.motionTween
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.flatMapLatest
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshotFlow
import app.openbill.ui.components.GrowLimitOnScroll
import app.openbill.ui.components.PAGE_SIZE
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import app.openbill.ui.UiText
import app.openbill.ui.res.Res
import app.openbill.ui.res.val_party_name_required
import app.openbill.ui.res.val_party_credit_days
import app.openbill.ui.res.val_party_category_length
import app.openbill.ui.res.val_party_currency_code
import app.openbill.ui.res.val_party_address_street_or_clear
import app.openbill.ui.res.val_party_city_with_address
import app.openbill.ui.res.val_party_state_for_address
import app.openbill.ui.res.val_party_ship_address_required
import app.openbill.ui.res.val_party_ship_city_required
import app.openbill.ui.res.val_party_ship_state_required
import app.openbill.ui.res.val_party_not_found
import app.openbill.ui.res.val_party_could_not_remove
import app.openbill.ui.res.val_party_could_not_save
import app.openbill.ui.res.party_add_shipping_address
import app.openbill.ui.res.party_add_special_rate
import app.openbill.ui.res.party_added
import app.openbill.ui.res.party_amount
import app.openbill.ui.res.party_any_group
import app.openbill.ui.res.party_billing_address
import app.openbill.ui.res.party_blank_for_no_limit
import app.openbill.ui.res.party_cancel
import app.openbill.ui.res.party_change_rate
import app.openbill.ui.res.party_choose_a_state
import app.openbill.ui.res.party_city
import app.openbill.ui.res.party_could_not_read_contact
import app.openbill.ui.res.party_could_not_remove_rate
import app.openbill.ui.res.party_could_not_save_rate
import app.openbill.ui.res.party_cr
import app.openbill.ui.res.party_credit_and_group
import app.openbill.ui.res.party_credit_days
import app.openbill.ui.res.party_credit_limit
import app.openbill.ui.res.party_currency_placeholder
import app.openbill.ui.res.party_days
import app.openbill.ui.res.party_default_currency
import app.openbill.ui.res.party_default_currency_supporting
import app.openbill.ui.res.party_default_delivery_site
import app.openbill.ui.res.party_delivery_site_n
import app.openbill.ui.res.party_discard_changes_message
import app.openbill.ui.res.party_dr
import app.openbill.ui.res.party_edit_party
import app.openbill.ui.res.party_email
import app.openbill.ui.res.party_export
import app.openbill.ui.res.party_fill_from_contacts
import app.openbill.ui.res.party_filter_all
import app.openbill.ui.res.party_filter_customers
import app.openbill.ui.res.party_filter_suppliers
import app.openbill.ui.res.party_group
import app.openbill.ui.res.party_group_supporting
import app.openbill.ui.res.party_group_title
import app.openbill.ui.res.party_gstin
import app.openbill.ui.res.party_gstin_offline_supporting
import app.openbill.ui.res.party_gstin_optional_supporting
import app.openbill.ui.res.party_i_owe_them_cr
import app.openbill.ui.res.party_item_price
import app.openbill.ui.res.party_keep
import app.openbill.ui.res.party_ledger
import app.openbill.ui.res.party_leave_blank_unregistered
import app.openbill.ui.res.party_name_required
import app.openbill.ui.res.party_new_party
import app.openbill.ui.res.party_no_items_special_rate
import app.openbill.ui.res.party_no_match
import app.openbill.ui.res.party_no_match_description
import app.openbill.ui.res.party_no_parties_description
import app.openbill.ui.res.party_no_parties_yet
import app.openbill.ui.res.party_notes
import app.openbill.ui.res.party_open_party_ledger
import app.openbill.ui.res.party_opening_balance
import app.openbill.ui.res.party_parties
import app.openbill.ui.res.party_phone
import app.openbill.ui.res.party_pin_code
import app.openbill.ui.res.party_quick_add_description
import app.openbill.ui.res.party_rate_for_this_party
import app.openbill.ui.res.party_rate_supporting
import app.openbill.ui.res.party_remove
import app.openbill.ui.res.party_remove_confirm_message
import app.openbill.ui.res.party_remove_confirm_title
import app.openbill.ui.res.party_remove_delivery_site
import app.openbill.ui.res.party_remove_party
import app.openbill.ui.res.party_removed
import app.openbill.ui.res.party_save
import app.openbill.ui.res.party_save_party
import app.openbill.ui.res.party_saved
import app.openbill.ui.res.party_saving
import app.openbill.ui.res.party_search_placeholder
import app.openbill.ui.res.party_set_by_owner_or_manager
import app.openbill.ui.res.party_sets_invoice_due_date
import app.openbill.ui.res.party_ship_to_gstin
import app.openbill.ui.res.party_shipping_addresses
import app.openbill.ui.res.party_special_rate_for
import app.openbill.ui.res.party_special_rate_removed
import app.openbill.ui.res.party_special_rates
import app.openbill.ui.res.party_special_rates_description
import app.openbill.ui.res.party_state
import app.openbill.ui.res.party_state_place_of_supply
import app.openbill.ui.res.party_street_address
import app.openbill.ui.res.party_they_owe_me_dr
import app.openbill.ui.res.party_type_both
import app.openbill.ui.res.party_type_customer
import app.openbill.ui.res.party_type_supplier
import app.openbill.ui.res.party_undo
import app.openbill.ui.res.party_unknown_state

/** List filter by party role; "Both" parties appear under customers and suppliers. */
enum class PartyFilter(val labelRes: StringResource) {
    ALL(Res.string.party_filter_all),
    CUSTOMERS(Res.string.party_filter_customers),
    SUPPLIERS(Res.string.party_filter_suppliers);

    val types: Set<PartyType> get() = when (this) {
        ALL -> PartyType.entries.toSet()
        CUSTOMERS -> setOf(PartyType.CUSTOMER, PartyType.BOTH)
        SUPPLIERS -> setOf(PartyType.SUPPLIER, PartyType.BOTH)
    }

    fun matches(party: Party): Boolean = party.type in types
}

/** One-line summary for list rows and pickers: "Retail · 98xxxxxx · 29AAGFN… · Karnataka". */
fun Party.summaryLine(): String =
    listOfNotNull(category, phone, gstin, stateCode?.let { IndianState.fromCode(it)?.displayName ?: it })
        .joinToString(" · ")
        .ifEmpty { "No contact details" }

@OptIn(ExperimentalMaterial3Api::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@Composable
fun PartyListScreen(
    container: AppContainer,
    session: Session,
    onOpen: (String?) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var filterName by rememberSaveable { mutableStateOf(PartyFilter.ALL.name) }
    val filter = PartyFilter.valueOf(filterName)
    // Paged by name, searched in SQL; grows as the list scrolls.
    val limit = remember(session.firm.id) { mutableIntStateOf(PAGE_SIZE) }
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    var pickGroup by remember { mutableStateOf(false) }
    val groups by remember(session.firm.id) { container.repositories.parties.observeCategories(session.firm.id) }.collectAsState(initial = emptyList())
    val parties by remember(session.firm.id) {
        snapshotFlow { listOf(query, filterName, limit.intValue, group) }
            .flatMapLatest { _ -> container.repositories.parties.observePartyPage(session.firm.id, PartyFilter.valueOf(filterName).types, query, limit.intValue, group) }
    }.collectAsState(initial = null)
    val anyParty by remember(session.firm.id) {
        container.repositories.parties.observePartyPage(session.firm.id, PartyType.entries.toSet(), "", 1)
    }.collectAsState(initial = null)
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val listState = rememberLazyListState()
    val reduced = LocalReducedMotion.current
    val canEdit = app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.EDIT_PARTIES)
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = { CollapsingTopBar(stringResource(Res.string.party_parties), scrollBehavior) },
        snackbarHost = { AppSnackbarHost() },
        floatingActionButton = {
            // With a navigation rail, its header FAB is the screen's one create action.
            if (!LocalWidthClass.current.usesRail && canEdit) ExtendedFloatingActionButton(
                onClick = { onOpen(null) },
                expanded = !listState.lastScrolledForward || !listState.canScrollBackward,
                icon = { Icon(Icons.Filled.Add, contentDescription = stringResource(Res.string.party_new_party)) }, // Material hides the text from screen readers
                text = { Text(stringResource(Res.string.party_new_party)) },
            )
        },
    ) { padding ->
        CenteredContent(Modifier.padding(padding)) {
            val filtered = parties
            if (filtered == null || anyParty == null) {
                LoadingState()
                return@CenteredContent
            }
            if (anyParty.isNullOrEmpty()) {
                EmptyState(
                    Icons.Outlined.Person,
                    stringResource(Res.string.party_no_parties_yet),
                    stringResource(Res.string.party_no_parties_description),
                    Modifier.align(androidx.compose.ui.Alignment.Center),
                )
                return@CenteredContent
            }
            GrowLimitOnScroll(listState, filtered.size, limit)
            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = Spacing.fabClearance)) {
                item(key = "search") { AppSearchBar(query, { query = it; limit.intValue = PAGE_SIZE }, stringResource(Res.string.party_search_placeholder)) }
                item(key = "filters") {
                    val anyGroupLabel = stringResource(Res.string.party_any_group)
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = pageGutter),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        PartyFilter.entries.forEach { f -> SelectableChip(stringResource(f.labelRes), filter == f, { filterName = f.name; limit.intValue = PAGE_SIZE }) }
                        if (groups.isNotEmpty() || group != null) SelectableChip(group ?: anyGroupLabel, group != null, { pickGroup = true })
                    }
                }
                if (filtered.isEmpty()) {
                    item(key = "empty") { EmptyState(Icons.Outlined.Search, stringResource(Res.string.party_no_match), stringResource(Res.string.party_no_match_description)) }
                }
                items(filtered, key = { it.id }) { party ->
                    ListItem(
                        leadingContent = { Monogram(party.name) },
                        headlineContent = { Text(party.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(party.summaryLine(), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        trailingContent = if (party.openingBalance.paise != 0L) {
                            {
                                Text(
                                    Fmt.inr(party.openingBalance) + " " +
                                        stringResource(if (party.openingBalanceType == OpeningBalanceType.DEBIT) Res.string.party_dr else Res.string.party_cr),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        } else {
                            null
                        },
                        modifier = Modifier
                            .animateItem(
                                fadeInSpec = if (reduced) null else motionTween(false, Motion.SHORT4),
                                placementSpec = if (reduced) null else motionTween(false, Motion.MEDIUM1, Motion.Emphasized),
                                fadeOutSpec = if (reduced) null else motionTween(false, Motion.SHORT3),
                            )
                            .clickable(onClickLabel = stringResource(if (canEdit) Res.string.party_edit_party else Res.string.party_open_party_ledger)) { onOpen(party.id) },
                    )
                }
            }
        }
    }
    if (pickGroup) {
        val anyGroupLabel = stringResource(Res.string.party_any_group)
        app.openbill.ui.components.PickerSheet(
            title = stringResource(Res.string.party_group_title),
            options = listOf<String?>(null) + groups,
            label = { it ?: anyGroupLabel },
            selected = { it == group },
            onSelect = { group = it; pickGroup = false; limit.intValue = PAGE_SIZE },
            onDismiss = { pickGroup = false },
        )
    }
}

data class PartyForm(
    val loaded: Boolean = false,
    val name: String = "",
    val type: PartyType = PartyType.CUSTOMER,
    val phone: String = "",
    val email: String = "",
    val gstin: String = "",
    val stateCode: String? = null,
    /** True while [stateCode] was derived from the GSTIN rather than picked by hand. */
    val stateFromGstin: Boolean = false,
    val addressLine1: String = "",
    val city: String = "",
    val pincode: String = "",
    val openingBalance: String = "",
    val openingType: OpeningBalanceType = OpeningBalanceType.DEBIT,
    val notes: String = "",
    /** ISO code prefilled on new export/SEZ invoices for this party; blank for none. */
    val defaultCurrency: String = "",
    /** Credit limit in rupees; blank for none. */
    val creditLimit: String = "",
    /** Credit terms in days; blank for none (cash or due on receipt). */
    val creditDays: String = "",
    /** Party group for filters and reports; blank for none. */
    val category: String = "",
    /** Delivery sites; the first is the default ship-to on documents. */
    val shipping: List<ShipForm> = emptyList(),
    val errors: Map<String, UiText> = emptyMap(),
    val saving: Boolean = false,
    val failure: String? = null,
    /** Bumped on each rejected save so the screen can scroll the first error into view. */
    val rejectedSaves: Int = 0,
)

/** One shipping address with its own GSTIN (blank = unregistered site). */
data class ShipForm(
    val id: String? = null,
    val line1: String = "",
    val city: String = "",
    val pincode: String = "",
    val stateCode: String? = null,
    val gstin: String = "",
)

object PartyRules {
    /** The user-editable part of the form, for "unsaved changes" checks. */
    fun content(form: PartyForm): PartyForm =
        form.copy(loaded = true, stateFromGstin = false, errors = emptyMap(), saving = false, failure = null, rejectedSaves = 0)

    fun hasChanges(baseline: PartyForm?, current: PartyForm): Boolean =
        baseline != null && content(baseline) != content(current)

    fun validate(form: PartyForm): Map<String, UiText> = buildMap {
        if (form.name.isBlank()) put("name", UiText(Res.string.val_party_name_required))
        Validation.phoneError(form.phone)?.let { put("phone", it) }
        Validation.gstinError(form.gstin)?.let { put("gstin", it) }
            ?: Validation.gstinStateMismatch(form.gstin, form.stateCode)?.let { put("gstin", it) }
        Validation.moneyError(form.openingBalance)?.let { put("opening", it) }
        Validation.moneyError(form.creditLimit)?.let { put("creditLimit", it) }
        form.creditDays.takeIf { it.isNotBlank() && (it.trim().toIntOrNull() ?: -1) !in 0..365 }?.let { put("creditDays", UiText(Res.string.val_party_credit_days)) }
        if (form.category.trim().length > 40) put("category", UiText(Res.string.val_party_category_length))
        form.defaultCurrency.takeIf { it.isNotEmpty() && (!ExportDetails.isCurrencyCode(it) || it == "INR") }
            ?.let { put("currency", UiText(Res.string.val_party_currency_code)) }
        val anyAddress = form.addressLine1.isNotBlank() || form.city.isNotBlank()
        if (anyAddress) {
            if (form.addressLine1.isBlank()) put("address", UiText(Res.string.val_party_address_street_or_clear))
            if (form.city.isBlank()) put("city", UiText(Res.string.val_party_city_with_address))
            if (form.stateCode == null) put("state", UiText(Res.string.val_party_state_for_address))
        }
        form.shipping.forEachIndexed { i, s ->
            if (s.line1.isBlank()) put("ship$i.address", UiText(Res.string.val_party_ship_address_required))
            if (s.city.isBlank()) put("ship$i.city", UiText(Res.string.val_party_ship_city_required))
            Validation.gstinError(s.gstin)?.let { put("ship$i.gstin", it) }
                ?: Validation.gstinStateMismatch(s.gstin, s.stateCode)?.let { put("ship$i.gstin", it) }
            if (s.stateCode == null) put("ship$i.state", UiText(Res.string.val_party_ship_state_required))
        }
    }
}

class PartyEditorModel(
    private val container: AppContainer,
    private val firmId: String,
    private val partyId: String?,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(PartyForm(loaded = partyId == null))
    val state: StateFlow<PartyForm> = _state
    private var existing: Party? = null

    /** The form as loaded (or blank for a new party); compared against to detect unsaved edits. */
    var baseline: PartyForm? = if (partyId == null) PartyForm(loaded = true) else null
        private set

    fun hasChanges(): Boolean = PartyRules.hasChanges(baseline, _state.value)

    init {
        if (partyId != null) {
            scope.launch {
                val p = container.repositories.parties.findParty(partyId)
                existing = p
                if (p != null) {
                    val a = p.addresses.firstOrNull { it.kind == AddressKind.BILLING } ?: p.addresses.firstOrNull()
                    _state.value = PartyForm(
                        loaded = true,
                        name = p.name,
                        type = p.type,
                        phone = p.phone.orEmpty(),
                        email = p.email.orEmpty(),
                        gstin = p.gstin.orEmpty(),
                        stateCode = p.stateCode,
                        stateFromGstin = p.stateCode != null && p.stateCode == Validation.stateFromGstin(p.gstin.orEmpty()),
                        addressLine1 = a?.line1.orEmpty(),
                        city = a?.city.orEmpty(),
                        pincode = a?.pincode.orEmpty(),
                        openingBalance = if (p.openingBalance.paise == 0L) "" else p.openingBalance.format(),
                        openingType = p.openingBalanceType,
                        notes = p.notes.orEmpty(),
                        defaultCurrency = p.defaultCurrency.orEmpty(),
                        creditLimit = p.creditLimit?.format().orEmpty(),
                        creditDays = p.creditDays?.toString().orEmpty(),
                        category = p.category.orEmpty(),
                        shipping = p.addresses.filter { it.kind == AddressKind.SHIPPING }.sortedByDescending { it.isDefault }.map {
                            ShipForm(it.id, it.line1, it.city, it.pincode.orEmpty(), it.stateCode, it.gstin.orEmpty())
                        },
                    )
                    baseline = _state.value
                } else {
                    _state.update { it.copy(loaded = true, failure = getString(Res.string.val_party_not_found)) }
                }
            }
        }
    }

    fun edit(transform: (PartyForm) -> PartyForm) {
        _state.update { old ->
            val next = transform(old)
            val withState = Validation.syncStateWithGstin(old.stateCode, next.stateCode, old.stateFromGstin, next.gstin)
                .let { (state, derived) -> next.copy(stateCode = state, stateFromGstin = derived) }
            withState.copy(errors = if (old.errors.isEmpty()) emptyMap() else PartyRules.validate(withState))
        }
    }

    /**
     * Moves the party to the recycle bin. Invoices that already use it keep their copy of its
     * details. [onDone] receives the party as it was, so the caller can offer an undo.
     */
    fun archive(onDone: (Party?) -> Unit) {
        val id = partyId ?: return
        _state.update { it.copy(saving = true, failure = null) }
        scope.launch {
            runCatching { container.repositories.parties.archiveParty(id, container.now()) }
                .onSuccess { onDone(existing) }
                .onFailure { e -> _state.update { it.copy(saving = false, failure = e.message ?: getString(Res.string.val_party_could_not_remove)) } }
        }
    }

    fun save(onSaved: (Party) -> Unit) {
        val form = _state.value
        val errors = PartyRules.validate(form)
        if (errors.isNotEmpty()) {
            _state.update { it.copy(errors = errors, rejectedSaves = it.rejectedSaves + 1) }
            return
        }
        _state.update { it.copy(saving = true, failure = null) }
        scope.launch {
            runCatching {
                val now = container.now()
                val old = existing
                val oldAddress = old?.addresses?.firstOrNull { it.kind == AddressKind.BILLING }
                val address = if (form.addressLine1.isNotBlank()) {
                    PartyAddress(
                        id = oldAddress?.id ?: container.newId(),
                        kind = AddressKind.BILLING,
                        line1 = form.addressLine1.trim(),
                        city = form.city.trim(),
                        stateCode = form.stateCode!!,
                        pincode = form.pincode.trim().ifBlank { null },
                        isDefault = true,
                    )
                } else {
                    null
                }
                val shipping = form.shipping.mapIndexed { i, s ->
                    PartyAddress(
                        id = s.id ?: container.newId(),
                        kind = AddressKind.SHIPPING,
                        line1 = s.line1.trim(),
                        city = s.city.trim(),
                        stateCode = s.stateCode!!,
                        pincode = s.pincode.trim().ifBlank { null },
                        isDefault = i == 0,
                        gstin = Validation.normalizedGstin(s.gstin),
                    )
                }
                val otherAddresses = shipping + old?.addresses.orEmpty().filter { it.kind == AddressKind.OTHER }
                    .map { it.copy(isDefault = false) }
                val party = Party(
                    id = old?.id ?: container.newId(),
                    firmId = firmId,
                    name = form.name.trim(),
                    type = form.type,
                    phone = form.phone.trim().ifBlank { null },
                    email = form.email.trim().ifBlank { null },
                    gstin = Validation.normalizedGstin(form.gstin),
                    stateCode = form.stateCode,
                    openingBalance = Parse.money(form.openingBalance) ?: Money.ZERO,
                    openingBalanceType = form.openingType,
                    addresses = listOfNotNull(address) + otherAddresses,
                    notes = form.notes.trim().ifBlank { null },
                    creditLimit = form.creditLimit.takeIf { it.isNotBlank() }?.let { Parse.money(it) },
                    creditDays = form.creditDays.trim().toIntOrNull(),
                    category = form.category.trim().ifBlank { null },
                    defaultCurrency = form.defaultCurrency.ifBlank { null },
                    createdAt = old?.createdAt ?: now,
                    updatedAt = now,
                )
                container.repositories.parties.saveParty(party)
                party
            }.onSuccess { saved ->
                baseline = _state.value
                onSaved(saved)
            }
                .onFailure { e -> _state.update { it.copy(saving = false, failure = e.message ?: getString(Res.string.val_party_could_not_save)) } }
        }
    }
}

/** Shows "Party removed" with an undo that restores the party exactly as it was. */
@Composable
fun rememberPartyRemovedMessage(container: AppContainer): (Party?) -> Unit {
    val messages = LocalAppMessages.current
    val scope = rememberCoroutineScope()
    val undoLabel = stringResource(Res.string.party_undo)
    return { removed ->
        if (removed != null && messages != null) {
            scope.launch {
                messages.show(getString(Res.string.party_removed, removed.name), actionLabel = undoLabel) {
                    container.repositories.parties.saveParty(removed.copy(deletedAt = null, updatedAt = container.now()))
                }
            }
        }
    }
}

@Composable
fun PartyEditScreen(
    container: AppContainer,
    session: Session,
    partyId: String?,
    onDone: () -> Unit,
    backHandler: BackHandlerSlot = { _, _ -> },
    onLedger: ((String) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val model = remember(partyId) { PartyEditorModel(container, session.firm.id, partyId, scope) }
    val form by model.state.collectAsState()
    var confirmRemove by remember { mutableStateOf(false) }
    /** How the user is leaving while the discard question is open. */
    var leaving by remember { mutableStateOf<(() -> Unit)?>(null) }
    val scroll = rememberScrollState()
    LaunchedEffect(form.rejectedSaves) { if (form.rejectedSaves > 0) scroll.animateScrollTo(0) }
    var pickState by remember { mutableStateOf(false) }
    var pickShipState by remember { mutableStateOf<Int?>(null) }
    val messages = LocalAppMessages.current
    val onRemoved = rememberPartyRemovedMessage(container)
    val dirty = PartyRules.hasChanges(model.baseline, form) && !form.saving
    val requestClose = { if (dirty) leaving = onDone else onDone() }
    backHandler(dirty) { leaving = onDone }
    AskBeforeLeaving(dirty) { go -> leaving = { onDone(); go() } }
    fun save(leave: () -> Unit = onDone) = model.save { saved ->
        scope.launch {
            messages?.show(getString(if (partyId == null) Res.string.party_added else Res.string.party_saved, saved.name))
        }
        leave()
    }

    Scaffold(
        snackbarHost = { AppSnackbarHost() },
        topBar = {
            AppTopBar(stringResource(if (partyId == null) Res.string.party_new_party else Res.string.party_edit_party), onBack = requestClose) {
                if (partyId != null && onLedger != null) {
                    androidx.compose.material3.TextButton(onClick = { if (dirty) leaving = { onLedger(partyId) } else onLedger(partyId) }) { Text(stringResource(Res.string.party_ledger)) }
                }
                if (partyId != null && app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.CANCEL_DELETE)) {
                    IconButton(onClick = { confirmRemove = true }, enabled = !form.saving) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(Res.string.party_remove_party))
                    }
                }
            }
        },
    ) { padding ->
        if (!form.loaded) {
            LoadingState(Modifier.padding(padding))
            return@Scaffold
        }
        CenteredContent(Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) {
            FormColumn(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = pageGutter, vertical = Spacing.sm)) {
                if (partyId == null && container.platform.supportsContactPicker) {
                    androidx.compose.material3.OutlinedButton(onClick = {
                        scope.launch {
                            runCatching { container.platform.pickContact() }
                                .onSuccess { c -> if (c != null) model.edit { it.copy(name = it.name.ifBlank { c.name }, phone = c.phone ?: it.phone) } }
                                .onFailure { messages?.show(getString(Res.string.party_could_not_read_contact, it.message.orEmpty())) }
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.party_fill_from_contacts)) }
                }
                PartyCoreFields(form, model::edit, onPickState = { pickState = true })

                SectionHeader(stringResource(Res.string.party_billing_address))
                FormField(stringResource(Res.string.party_street_address), form.addressLine1, { v -> model.edit { it.copy(addressLine1 = v) } }, error = form.errors["address"]?.text())
                FormField(stringResource(Res.string.party_city), form.city, { v -> model.edit { it.copy(city = v) } }, error = form.errors["city"]?.text(), capitalization = KeyboardCapitalization.Words)
                FormField(stringResource(Res.string.party_pin_code), form.pincode, { v -> model.edit { it.copy(pincode = v.filter(Char::isDigit).take(6)) } }, keyboardType = KeyboardType.Number)

                SectionHeader(stringResource(Res.string.party_shipping_addresses))
                form.shipping.forEachIndexed { i, s ->
                    fun ship(change: (ShipForm) -> ShipForm) = model.edit { f -> f.copy(shipping = f.shipping.toMutableList().also { it[i] = change(it[i]) }) }
                    Text(if (i == 0) stringResource(Res.string.party_default_delivery_site) else stringResource(Res.string.party_delivery_site_n, i + 1), style = MaterialTheme.typography.labelLarge)
                    FormField(stringResource(Res.string.party_street_address), s.line1, { v -> ship { it.copy(line1 = v) } }, error = form.errors["ship$i.address"]?.text())
                    FormField(stringResource(Res.string.party_city), s.city, { v -> ship { it.copy(city = v) } }, error = form.errors["ship$i.city"]?.text(), capitalization = KeyboardCapitalization.Words)
                    FormField(stringResource(Res.string.party_pin_code), s.pincode, { v -> ship { it.copy(pincode = v.filter(Char::isDigit).take(6)) } }, keyboardType = KeyboardType.Number)
                    FormField(
                        stringResource(Res.string.party_ship_to_gstin), s.gstin,
                        { v -> ship { it.copy(gstin = v.uppercase(), stateCode = Validation.stateFromGstin(v.uppercase()) ?: it.stateCode) } },
                        error = form.errors["ship$i.gstin"]?.text(), capitalization = KeyboardCapitalization.Characters,
                        supporting = stringResource(Res.string.party_leave_blank_unregistered),
                    )
                    PickerField(stringResource(Res.string.party_state), s.stateCode?.let { Fmt.stateName(it) } ?: "", { pickShipState = i }, error = form.errors["ship$i.state"]?.text(), placeholder = stringResource(Res.string.party_choose_a_state))
                    TextButton(onClick = { model.edit { f -> f.copy(shipping = f.shipping.filterIndexed { j, _ -> j != i }) } }) { Text(stringResource(Res.string.party_remove_delivery_site)) }
                }
                androidx.compose.material3.OutlinedButton(
                    onClick = { model.edit { it.copy(shipping = it.shipping + ShipForm(stateCode = it.stateCode)) } },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(Res.string.party_add_shipping_address)) }

                // The opening balance, credit terms and special prices are controls, not contact details.
                val canSetCredit = app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.MANAGE_MASTERS)
                SectionHeader(stringResource(Res.string.party_opening_balance))
                FormField(
                    stringResource(Res.string.party_amount),
                    form.openingBalance,
                    { v -> model.edit { it.copy(openingBalance = v) } },
                    error = form.errors["opening"]?.text(),
                    keyboardType = KeyboardType.Decimal,
                    prefix = "₹",
                    imeAction = ImeAction.Done,
                    readOnly = !canSetCredit,
                    supporting = if (canSetCredit) null else stringResource(Res.string.party_set_by_owner_or_manager),
                )
                if (canSetCredit) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    SelectableChip(stringResource(Res.string.party_they_owe_me_dr), form.openingType == OpeningBalanceType.DEBIT, { model.edit { it.copy(openingType = OpeningBalanceType.DEBIT) } })
                    SelectableChip(stringResource(Res.string.party_i_owe_them_cr), form.openingType == OpeningBalanceType.CREDIT, { model.edit { it.copy(openingType = OpeningBalanceType.CREDIT) } })
                }
                SectionHeader(stringResource(Res.string.party_credit_and_group))
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    FormField(
                        stringResource(Res.string.party_credit_limit), form.creditLimit, { v -> model.edit { it.copy(creditLimit = v) } }, Modifier.weight(1f),
                        error = form.errors["creditLimit"]?.text(), keyboardType = KeyboardType.Decimal, prefix = "₹", readOnly = !canSetCredit,
                        supporting = stringResource(if (canSetCredit) Res.string.party_blank_for_no_limit else Res.string.party_set_by_owner_or_manager),
                    )
                    FormField(
                        stringResource(Res.string.party_credit_days), form.creditDays, { v -> model.edit { it.copy(creditDays = v.filter(Char::isDigit).take(3)) } }, Modifier.weight(1f),
                        error = form.errors["creditDays"]?.text(), keyboardType = KeyboardType.Number, suffix = stringResource(Res.string.party_days), readOnly = !canSetCredit,
                        supporting = stringResource(Res.string.party_sets_invoice_due_date),
                    )
                }
                val groups by remember { container.repositories.parties.observeCategories(session.firm.id) }.collectAsState(initial = emptyList())
                FormField(
                    stringResource(Res.string.party_group), form.category, { v -> model.edit { it.copy(category = v.take(40)) } },
                    error = form.errors["category"]?.text(), capitalization = KeyboardCapitalization.Words,
                    supporting = stringResource(Res.string.party_group_supporting),
                )
                val suggestions = groups.filter { it != form.category.trim() && (form.category.isBlank() || it.contains(form.category.trim(), true)) }
                if (suggestions.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        suggestions.take(8).forEach { g -> SelectableChip(g, false, { model.edit { it.copy(category = g) } }) }
                    }
                }
                if (partyId != null && canSetCredit && form.type != PartyType.SUPPLIER) PartyPricesSection(container, session, partyId)
                SectionHeader(stringResource(Res.string.party_export))
                FormField(
                    stringResource(Res.string.party_default_currency),
                    form.defaultCurrency,
                    { v -> model.edit { it.copy(defaultCurrency = v.filter(Char::isLetter).take(3).uppercase()) } },
                    error = form.errors["currency"]?.text(),
                    capitalization = KeyboardCapitalization.Characters,
                    placeholder = stringResource(Res.string.party_currency_placeholder),
                    supporting = stringResource(Res.string.party_default_currency_supporting),
                )
                SectionHeader(stringResource(Res.string.party_notes))
                FormField(stringResource(Res.string.party_notes), form.notes, { v -> model.edit { it.copy(notes = v) } }, singleLine = false)
                if (partyId != null && container.platform.supportsAttachments) app.openbill.ui.invoice.AttachmentsSection(container, partyId, canEdit = true)
                form.failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Spacer(Modifier.height(Spacing.sm))
                PrimaryButton(stringResource(Res.string.party_save_party), { save() }, Modifier.fillMaxWidth(), busy = form.saving, busyText = stringResource(Res.string.party_saving))
                Spacer(Modifier.height(Spacing.xl))
            }
        }
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(stringResource(Res.string.party_remove_confirm_title)) },
            text = { Text(stringResource(Res.string.party_remove_confirm_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    model.archive { removed ->
                        onRemoved(removed)
                        onDone()
                    }
                }) {
                    Text(stringResource(Res.string.party_remove), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(stringResource(Res.string.party_keep)) } },
        )
    }
    leaving?.let { leave ->
        DiscardChangesDialog(
            message = stringResource(Res.string.party_discard_changes_message),
            onDiscard = { leaving = null; leave() },
            onKeepEditing = { leaving = null },
            onSave = { leaving = null; save(leave) },
            saveLabel = stringResource(Res.string.party_save_party),
        )
    }
    if (pickState) {
        StatePickerSheet(
            selected = form.stateCode,
            onPick = { code -> model.edit { it.copy(stateCode = code) }; pickState = false },
            onDismiss = { pickState = false },
        )
    }
    pickShipState?.let { i ->
        StatePickerSheet(
            selected = form.shipping.getOrNull(i)?.stateCode,
            onPick = { code -> model.edit { f -> f.copy(shipping = f.shipping.mapIndexed { j, s -> if (j == i) s.copy(stateCode = code) else s }) }; pickShipState = null },
            onDismiss = { pickShipState = null },
        )
    }
}

/** A customer's special rates per item: new sale lines for this party start at them (owner/manager only). */
@Composable
private fun PartyPricesSection(container: AppContainer, session: Session, partyId: String) {
    val repos = container.repositories
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    val prices by remember(partyId) { repos.parties.observePrices(partyId) }.collectAsState(initial = emptyList())
    val items by remember { repos.catalog.observeItems(session.firm.id) }.collectAsState(initial = emptyList())
    val byId = items.associateBy { it.id }
    var picking by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Pair<app.openbill.core.domain.model.Item, String>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    SectionHeader(stringResource(Res.string.party_special_rates))
    Text(
        stringResource(Res.string.party_special_rates_description),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    prices.forEach { p ->
        val item = byId[p.itemId] ?: return@forEach
        androidx.compose.material3.ListItem(
            headlineContent = { Text(item.name) },
            supportingContent = { Text(stringResource(Res.string.party_item_price, Fmt.inr(item.salePrice))) },
            trailingContent = { Text(Fmt.inr(p.price), style = MaterialTheme.typography.labelLarge) },
            colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
            modifier = Modifier.clickable(onClickLabel = stringResource(Res.string.party_change_rate)) { error = null; editing = item to p.price.format() },
        )
    }
    androidx.compose.material3.OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.party_add_special_rate)) }
    if (picking) {
        val taken = prices.map { it.itemId }.toSet()
        val itemPriceTemplate = stringResource(Res.string.party_item_price)
        app.openbill.ui.components.PickerSheet(
            title = stringResource(Res.string.party_special_rate_for),
            options = items.filter { it.deletedAt == null && it.id !in taken },
            label = { it.name },
            supporting = { itemPriceTemplate.replace("%1\$s",Fmt.inr(it.salePrice)) },
            key = { it.id },
            searchable = true,
            emptyText = stringResource(Res.string.party_no_items_special_rate),
            onSelect = { picking = false; error = null; editing = it to it.salePrice.format() },
            onDismiss = { picking = false },
        )
    }
    editing?.let { (item, text) ->
        val existing = prices.any { it.itemId == item.id }
        val moneyErrorMsg = Validation.moneyError(text, required = true)?.text()
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(item.name) },
            text = {
                FormField(
                    stringResource(Res.string.party_rate_for_this_party), text, { editing = item to it }, error = error,
                    keyboardType = KeyboardType.Decimal, prefix = "₹", supporting = stringResource(Res.string.party_rate_supporting, Fmt.inr(item.salePrice)),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val price = Parse.money(text)
                    error = moneyErrorMsg
                    if (error == null && price != null) {
                        scope.launch {
                            runCatching { repos.parties.savePrice(session.firm.id, app.openbill.core.domain.model.PartyItemPrice(partyId, item.id, price)) }
                                .onSuccess { editing = null }
                                .onFailure { error = it.message ?: getString(Res.string.party_could_not_save_rate) }
                        }
                    }
                }) { Text(stringResource(Res.string.party_save)) }
            },
            dismissButton = {
                Row {
                    if (existing) TextButton(onClick = {
                        scope.launch {
                            runCatching { repos.parties.deletePrice(partyId, item.id) }
                                .onSuccess { editing = null; messages?.show(getString(Res.string.party_special_rate_removed)) }
                                .onFailure { error = it.message ?: getString(Res.string.party_could_not_remove_rate) }
                        }
                    }) { Text(stringResource(Res.string.party_remove), color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = { editing = null }) { Text(stringResource(Res.string.party_cancel)) }
                }
            },
        )
    }
}

/** Name, role, phone, email, GSTIN and state: shared by the full form and the quick add. */
@Composable
fun PartyCoreFields(
    form: PartyForm,
    edit: ((PartyForm) -> PartyForm) -> Unit,
    onPickState: () -> Unit,
    compact: Boolean = false,
) {
    FormField(stringResource(Res.string.party_name_required), form.name, { v -> edit { it.copy(name = v) } }, error = form.errors["name"]?.text(), capitalization = KeyboardCapitalization.Words)
    FormField(stringResource(Res.string.party_phone), form.phone, { v -> edit { it.copy(phone = v) } }, error = form.errors["phone"]?.text(), keyboardType = KeyboardType.Phone)
    if (!compact) {
        FormField(stringResource(Res.string.party_email), form.email, { v -> edit { it.copy(email = v) } }, keyboardType = KeyboardType.Email, capitalization = KeyboardCapitalization.None)
    }
    FormField(
        stringResource(Res.string.party_gstin),
        form.gstin,
        { v -> edit { it.copy(gstin = v.uppercase()) } },
        error = form.errors["gstin"]?.text(),
        capitalization = KeyboardCapitalization.Characters,
        // Offline: the state code and PAN are read from the GSTIN itself; there is no GST portal lookup.
        supporting = Validation.normalizedGstin(form.gstin)?.takeIf { Validation.gstinError(form.gstin) == null }?.let { g ->
            stringResource(
                Res.string.party_gstin_offline_supporting,
                g.substring(2, 12),
                Validation.stateFromGstin(g)?.let { Fmt.stateName(it) } ?: stringResource(Res.string.party_unknown_state),
            )
        } ?: stringResource(Res.string.party_gstin_optional_supporting),
    )
    PickerField(
        stringResource(Res.string.party_state_place_of_supply),
        form.stateCode?.let { Fmt.stateName(it) } ?: "",
        onPickState,
        error = form.errors["state"]?.text(),
        placeholder = stringResource(Res.string.party_choose_a_state),
    )
    // Role chips come after the text fields so Tab goes Name -> Phone -> ... without detours.
    if (!compact) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            PartyType.entries.forEach { t ->
                val label = when (t) {
                    PartyType.CUSTOMER -> stringResource(Res.string.party_type_customer)
                    PartyType.SUPPLIER -> stringResource(Res.string.party_type_supplier)
                    PartyType.BOTH -> stringResource(Res.string.party_type_both)
                }
                SelectableChip(label, form.type == t, { edit { it.copy(type = t) } })
            }
        }
    }
}

/**
 * Quick "new party" form used from the invoice party picker. Saves a customer with just the
 * essentials and hands it back so the invoice can use it straight away.
 */
@Composable
fun QuickAddPartyEditor(
    container: AppContainer,
    session: Session,
    visible: Boolean,
    initialName: String,
    onClose: () -> Unit,
    onCreated: (Party) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val model = remember(visible) { PartyEditorModel(container, session.firm.id, null, scope) }
    LaunchedEffect(model, initialName) { if (initialName.isNotBlank()) model.edit { it.copy(name = initialName) } }
    val form by model.state.collectAsState()
    var pickState by remember { mutableStateOf(false) }
    app.openbill.ui.components.FullScreenEditor(
        visible = visible,
        title = stringResource(Res.string.party_new_party),
        confirmLabel = stringResource(Res.string.party_save),
        onConfirm = { if (!form.saving) model.save(onCreated) },
        onClose = onClose,
    ) {
        FormColumn {
            Text(
                stringResource(Res.string.party_quick_add_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PartyCoreFields(form, model::edit, onPickState = { pickState = true }, compact = true)
            form.failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
    if (pickState) {
        StatePickerSheet(
            selected = form.stateCode,
            onPick = { code -> model.edit { it.copy(stateCode = code) }; pickState = false },
            onDismiss = { pickState = false },
        )
    }
}
