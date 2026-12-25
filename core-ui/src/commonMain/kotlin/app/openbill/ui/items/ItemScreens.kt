package app.openbill.ui.items

import kotlinx.coroutines.flow.flatMapLatest
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshotFlow
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.components.GrowLimitOnScroll
import app.openbill.ui.components.PAGE_SIZE
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ShoppingCart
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import app.openbill.core.domain.model.Access
import app.openbill.core.domain.model.Item
import app.openbill.core.domain.model.Permission
import app.openbill.core.domain.report.Gstr1
import app.openbill.core.domain.usecase.StockLineInput
import app.openbill.core.domain.usecase.StockVouchers
import app.openbill.ui.barcode.BarcodeScanButton
import app.openbill.ui.components.SectionHeader
import app.openbill.ui.inventory.Inventory
import app.openbill.ui.inventory.SwitchRow
import app.openbill.ui.inventory.StockDashboardCard
import androidx.compose.material3.OutlinedButton
import app.openbill.core.domain.model.UnitOfMeasure
import app.openbill.core.model.Money
import app.openbill.core.model.Rate
import app.openbill.core.model.Ulid
import app.openbill.core.tax.GstRateSchedules
import app.openbill.ui.AppContainer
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
import app.openbill.ui.components.PickerSheet
import app.openbill.ui.components.PrimaryButton
import app.openbill.ui.components.SelectableChip
import app.openbill.ui.components.pageGutter
import app.openbill.ui.format.Fmt
import app.openbill.ui.format.Parse
import app.openbill.ui.forms.Validation
import app.openbill.ui.invoice.Monogram
import app.openbill.ui.theme.LocalReducedMotion
import app.openbill.ui.theme.Motion
import app.openbill.ui.theme.Spacing
import app.openbill.ui.theme.motionTween
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.getString
import app.openbill.ui.UiText
import app.openbill.ui.res.Res
import app.openbill.ui.res.val_item_name_required
import app.openbill.ui.res.val_item_unit_required
import app.openbill.ui.res.val_item_quantity
import app.openbill.ui.res.val_item_quantity_positive
import app.openbill.ui.res.val_item_opening_batch_serial
import app.openbill.ui.res.val_item_barcode_chars
import app.openbill.ui.res.val_item_batch_and_serial
import app.openbill.ui.res.val_item_alt_unit_diff
import app.openbill.ui.res.val_item_alt_factor
import app.openbill.ui.res.val_item_not_found
import app.openbill.ui.res.val_item_could_not_remove
import app.openbill.ui.res.val_item_could_not_save
import app.openbill.ui.res.val_item_sku_used
import app.openbill.ui.res.val_required
import app.openbill.ui.res.val_unit_exists
import app.openbill.ui.res.item_add_unit
import app.openbill.ui.res.item_mrp
import app.openbill.ui.res.item_mrp_supporting
import app.openbill.ui.res.item_new_unit
import app.openbill.ui.res.item_sku
import app.openbill.ui.res.item_sku_supporting
import app.openbill.ui.res.item_unit_gst_code
import app.openbill.ui.res.item_unit_name_placeholder
import app.openbill.ui.res.item_unit_symbol
import app.openbill.ui.res.item_unit_symbol_placeholder
import app.openbill.ui.res.item_wholesale_price
import app.openbill.ui.res.item_wholesale_price_supporting
import app.openbill.ui.res.item_added
import app.openbill.ui.res.item_alt_holds
import app.openbill.ui.res.item_alt_supporting
import app.openbill.ui.res.item_alternate_unit
import app.openbill.ui.res.item_alternate_unit_placeholder
import app.openbill.ui.res.item_any_category
import app.openbill.ui.res.item_barcode
import app.openbill.ui.res.item_barcode_supporting
import app.openbill.ui.res.item_batch_and_expiry
import app.openbill.ui.res.item_batch_and_expiry_supporting
import app.openbill.ui.res.item_category
import app.openbill.ui.res.item_category_placeholder
import app.openbill.ui.res.item_clear
import app.openbill.ui.res.item_close
import app.openbill.ui.res.item_code_or_description
import app.openbill.ui.res.item_cost_per_unit
import app.openbill.ui.res.item_custom_field_removed_supporting
import app.openbill.ui.res.item_discard_changes_message
import app.openbill.ui.res.item_done
import app.openbill.ui.res.item_edit_item
import app.openbill.ui.res.item_edit_n
import app.openbill.ui.res.item_filter_all
import app.openbill.ui.res.item_filter_goods
import app.openbill.ui.res.item_filter_services
import app.openbill.ui.res.item_generate_barcode
import app.openbill.ui.res.item_goods
import app.openbill.ui.res.item_gst_rate
import app.openbill.ui.res.item_gst_rate_label
import app.openbill.ui.res.item_gst_rate_not_current_slab
import app.openbill.ui.res.item_hsn_code
import app.openbill.ui.res.item_hsn_code_label
import app.openbill.ui.res.item_hsn_digits_supporting
import app.openbill.ui.res.item_hsn_sac_codes
import app.openbill.ui.res.item_items
import app.openbill.ui.res.item_keep
import app.openbill.ui.res.item_low_stock_level
import app.openbill.ui.res.item_low_stock_supporting
import app.openbill.ui.res.item_more_details
import app.openbill.ui.res.item_n_selected
import app.openbill.ui.res.item_name_required
import app.openbill.ui.res.item_new_item
import app.openbill.ui.res.item_nil_rated_or_exempt
import app.openbill.ui.res.item_no_alternate_unit
import app.openbill.ui.res.item_no_items_description
import app.openbill.ui.res.item_no_items_yet
import app.openbill.ui.res.item_no_match
import app.openbill.ui.res.item_no_match_description
import app.openbill.ui.res.item_open_item_stock
import app.openbill.ui.res.item_opening_stock
import app.openbill.ui.res.item_photo
import app.openbill.ui.res.item_photo_not_stored
import app.openbill.ui.res.item_photo_supporting
import app.openbill.ui.res.item_purchase_price
import app.openbill.ui.res.item_remove
import app.openbill.ui.res.item_remove_description
import app.openbill.ui.res.item_remove_item
import app.openbill.ui.res.item_remove_title
import app.openbill.ui.res.item_removed
import app.openbill.ui.res.item_reorder_quantity
import app.openbill.ui.res.item_reorder_supporting
import app.openbill.ui.res.item_retired_rate_advisory
import app.openbill.ui.res.item_sac_code
import app.openbill.ui.res.item_sac_code_label
import app.openbill.ui.res.item_sale_price_before_gst
import app.openbill.ui.res.item_sale_price_supporting
import app.openbill.ui.res.item_save_item
import app.openbill.ui.res.item_saved
import app.openbill.ui.res.item_saving
import app.openbill.ui.res.item_search_hsn_offline
import app.openbill.ui.res.item_search_placeholder
import app.openbill.ui.res.item_search_placeholder_with_details
import app.openbill.ui.res.item_select
import app.openbill.ui.res.item_select_shown
import app.openbill.ui.res.item_serial_imei
import app.openbill.ui.res.item_serial_imei_supporting
import app.openbill.ui.res.item_service
import app.openbill.ui.res.item_show_category
import app.openbill.ui.res.item_stock
import app.openbill.ui.res.item_tap_items_to_select
import app.openbill.ui.res.item_track_stock
import app.openbill.ui.res.item_track_stock_supporting
import app.openbill.ui.res.item_undo
import app.openbill.ui.res.item_unit
import app.openbill.ui.res.item_unit_required

/** Selectable GST slabs on a date, from the versioned schedule in core-tax. */
fun gstSlabsOn(date: LocalDate): List<Rate> =
    GstRateSchedules.standard.ratesOn(date).ifEmpty { listOf(Rate.ofPercent(0)) }

/** GST slab picker sheet shared by the item form and the invoice line editor. */
@Composable
fun GstRateSheet(slabs: List<Rate>, selected: Rate, onPick: (Rate) -> Unit, onDismiss: () -> Unit) {
    val nilRatedOrExempt = stringResource(Res.string.item_nil_rated_or_exempt)
    PickerSheet(
        title = stringResource(Res.string.item_gst_rate_label),
        options = (slabs + selected).distinct().sorted(),
        label = { "${Fmt.percent(it)}%" },
        supporting = { if (it == Rate.ofPercent(0)) nilRatedOrExempt else null },
        selected = { it == selected },
        searchable = false,
        onSelect = onPick,
        onDismiss = onDismiss,
    )
}

/** A unit the business adds itself, next to the built-in ones. */
object CustomUnits {
    /** Errors by field ("name", "symbol"). Both stay unique: CSV files and pickers find a unit by either. */
    fun validate(name: String, symbol: String, units: List<UnitOfMeasure>): Map<String, UiText> = buildMap {
        if (name.isBlank()) put("name", UiText(Res.string.val_item_name_required))
        else if (units.any { it.name.equals(name.trim(), true) }) put("name", UiText(Res.string.val_unit_exists))
        if (symbol.isBlank()) put("symbol", UiText(Res.string.val_required))
        else if (units.any { it.symbol.equals(symbol.trim(), true) }) put("symbol", UiText(Res.string.val_unit_exists))
    }

    suspend fun add(container: AppContainer, firmId: String, name: String, symbol: String): UnitOfMeasure {
        val catalog = container.repositories.catalog
        // Same id for the same name on every device, like the built-in units, so two offline devices add one unit.
        val id = Ulid.derived("unit", firmId, name.trim()).toString().takeIf { catalog.findUnit(it) == null } ?: container.newId()
        val now = container.now()
        return UnitOfMeasure(id, firmId, name.trim(), symbol.trim(), decimalPlaces = 3, createdAt = now, updatedAt = now).also { catalog.saveUnit(it) }
    }
}

/** Unit picker sheet of the item form and bulk edit; users who may change masters can add a unit, which is then picked. */
@Composable
fun UnitSheet(container: AppContainer, firmId: String, units: List<UnitOfMeasure>, selectedId: String?, onPick: (UnitOfMeasure) -> Unit, onDismiss: () -> Unit) {
    var adding by remember { mutableStateOf(false) }
    PickerSheet(
        title = stringResource(Res.string.item_unit),
        options = units,
        label = { "${it.name} (${it.symbol})" },
        selected = { it.id == selectedId },
        key = { it.id },
        onSelect = onPick,
        onDismiss = onDismiss,
        header = if (Access.can(Permission.MANAGE_MASTERS)) ({ TextButton(onClick = { adding = true }) { Text(stringResource(Res.string.item_new_unit)) } }) else null,
    )
    if (adding) {
        val scope = rememberCoroutineScope()
        var name by remember { mutableStateOf("") }
        var symbol by remember { mutableStateOf("") }
        var errors by remember { mutableStateOf(emptyMap<String, UiText>()) }
        var failure by remember { mutableStateOf<String?>(null) }
        var saving by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text(stringResource(Res.string.item_new_unit)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    FormField(stringResource(Res.string.item_name_required), name, { name = it.take(30); errors = errors - "name" }, error = errors["name"]?.text(), placeholder = stringResource(Res.string.item_unit_name_placeholder))
                    FormField(
                        stringResource(Res.string.item_unit_symbol), symbol, { symbol = it.take(10); errors = errors - "symbol" }, error = errors["symbol"]?.text(),
                        placeholder = stringResource(Res.string.item_unit_symbol_placeholder),
                        supporting = stringResource(Res.string.item_unit_gst_code, Gstr1.uqcOf(symbol)),
                    )
                    failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = !saving, onClick = {
                    errors = CustomUnits.validate(name, symbol, units)
                    if (errors.isEmpty()) {
                        saving = true
                        scope.launch {
                            runCatching { CustomUnits.add(container, firmId, name, symbol) }
                                .onSuccess { adding = false; onPick(it) }
                                .onFailure { failure = it.message ?: getString(Res.string.val_item_could_not_save) }
                            saving = false
                        }
                    }
                }) { Text(stringResource(Res.string.item_add_unit)) }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text(stringResource(Res.string.item_close)) } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@Composable
fun ItemListScreen(
    container: AppContainer,
    session: Session,
    onOpen: (String?) -> Unit,
    onStock: (lowOnly: Boolean) -> Unit = {},
) {
    val firmId = session.firm.id
    val units by remember(firmId) { container.repositories.catalog.observeUnits(firmId) }.collectAsState(initial = emptyList())
    val unitById = units.associateBy { it.id }
    var query by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf(0) } // 0 all, 1 goods, 2 services
    var categoryFilter by rememberSaveable { mutableStateOf<String?>(null) }
    val categories by remember(firmId) { container.repositories.catalog.observeCategories(firmId) }.collectAsState(initial = emptyList())
    // Paged by name, searched in SQL; grows as the list scrolls.
    val limit = remember(firmId) { mutableIntStateOf(PAGE_SIZE) }
    val items by remember(firmId) {
        snapshotFlow { listOf(query, kind, limit.intValue, categoryFilter) }
            .flatMapLatest { (q, k, n, c) -> container.repositories.catalog.observeItemPage(firmId, if (k == 0) null else k == 2, q as String, n as Int, c as String?) }
    }.collectAsState(initial = null)
    // Bulk edit (owner and manager): ids picked in selection mode.
    var selecting by rememberSaveable { mutableStateOf(false) }
    var picked by remember { mutableStateOf(setOf<String>()) }
    var bulkOpen by remember { mutableStateOf(false) }
    var pickCategory by remember { mutableStateOf(false) }
    val anyItem by remember(firmId) { container.repositories.catalog.observeItemPage(firmId, null, "", 1) }.collectAsState(initial = null)
    val slabsToday = remember { gstSlabsOn(container.today()) }
    // ponytail: whole-catalogue scan for the advisory; a SQL count by rate if catalogues grow past ~50k items.
    val allItems by remember(firmId) { container.repositories.catalog.observeItems(firmId) }.collectAsState(initial = emptyList())
    val retired = remember(allItems, slabsToday) { allItems.filter { it.taxRate !in slabsToday } }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val listState = rememberLazyListState()
    val reduced = LocalReducedMotion.current
    val canEdit = app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.MANAGE_MASTERS)
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            CollapsingTopBar(if (selecting) stringResource(Res.string.item_n_selected, picked.size) else stringResource(Res.string.item_items), scrollBehavior) {
                if (canEdit && selecting) {
                    TextButton(onClick = { picked = picked + items.orEmpty().map { it.id } }) { Text(stringResource(Res.string.item_select_shown)) }
                    TextButton(onClick = { selecting = false; picked = emptySet() }) { Text(stringResource(Res.string.item_done)) }
                } else if (canEdit && anyItem?.isNotEmpty() == true) {
                    TextButton(onClick = { selecting = true }) { Text(stringResource(Res.string.item_select)) }
                }
            }
        },
        bottomBar = {
            if (selecting) androidx.compose.material3.BottomAppBar {
                Text(
                    if (picked.isEmpty()) stringResource(Res.string.item_tap_items_to_select) else stringResource(Res.string.item_n_selected, picked.size),
                    Modifier.weight(1f).padding(horizontal = Spacing.md),
                )
                TextButton(enabled = picked.isNotEmpty(), onClick = { picked = emptySet() }) { Text(stringResource(Res.string.item_clear)) }
                PrimaryButton(stringResource(Res.string.item_edit_n, picked.size), { bulkOpen = true }, enabled = picked.isNotEmpty())
                Spacer(Modifier.padding(end = Spacing.sm))
            }
        },
        snackbarHost = { AppSnackbarHost() },
        floatingActionButton = {
            // With a navigation rail, its header FAB is the screen's one create action.
            if (!LocalWidthClass.current.usesRail && canEdit && !selecting) ExtendedFloatingActionButton(
                onClick = { onOpen(null) },
                expanded = !listState.lastScrolledForward || !listState.canScrollBackward,
                icon = { Icon(Icons.Filled.Add, contentDescription = stringResource(Res.string.item_new_item)) }, // Material hides the text from screen readers
                text = { Text(stringResource(Res.string.item_new_item)) },
            )
        },
    ) { padding ->
        CenteredContent(Modifier.padding(padding)) {
            val filtered = items
            if (filtered == null || anyItem == null) {
                LoadingState()
                return@CenteredContent
            }
            if (anyItem.isNullOrEmpty()) {
                EmptyState(
                    Icons.Outlined.ShoppingCart,
                    stringResource(Res.string.item_no_items_yet),
                    stringResource(Res.string.item_no_items_description),
                    Modifier.align(Alignment.Center),
                )
                return@CenteredContent
            }
            GrowLimitOnScroll(listState, filtered.size, limit)
            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = Spacing.fabClearance)) {
                item(key = "stock") { StockDashboardCard(container, session, onStock) }
                if (retired.isNotEmpty()) {
                    item(key = "rate-advisory") {
                        // Tax-rate change advisory: items still on a rate the current slab schedule dropped.
                        val rates = retired.map { "${Fmt.percent(it.taxRate)}%" }.distinct().joinToString(", ")
                        androidx.compose.material3.Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = pageGutter, vertical = Spacing.xs),
                        ) {
                            Text(
                                pluralStringResource(Res.plurals.item_retired_rate_advisory, retired.size, retired.size, rates),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(Spacing.md),
                            )
                        }
                    }
                }
                item(key = "search") { AppSearchBar(query, { query = it; limit.intValue = PAGE_SIZE }, if (session.settings.itemFieldLabels.isEmpty()) stringResource(Res.string.item_search_placeholder) else stringResource(Res.string.item_search_placeholder_with_details)) }
                item(key = "filters") {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = pageGutter),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        listOf(
                            stringResource(Res.string.item_filter_all),
                            stringResource(Res.string.item_filter_goods),
                            stringResource(Res.string.item_filter_services),
                        ).forEachIndexed { i, label -> SelectableChip(label, kind == i, { kind = i; limit.intValue = PAGE_SIZE }) }
                        if (categories.isNotEmpty() || categoryFilter != null) {
                            SelectableChip(
                                categoryFilter?.let { id -> categories.firstOrNull { it.id == id }?.name ?: stringResource(Res.string.item_category) } ?: stringResource(Res.string.item_any_category),
                                categoryFilter != null,
                                { pickCategory = true },
                            )
                        }
                    }
                }
                if (filtered.isEmpty()) {
                    item(key = "empty") { EmptyState(Icons.Outlined.Search, stringResource(Res.string.item_no_match), stringResource(Res.string.item_no_match_description)) }
                }
                items(filtered, key = { it.id }) { item ->
                    val isPicked = item.id in picked
                    ListItem(
                        leadingContent = {
                            if (selecting) androidx.compose.material3.Checkbox(checked = isPicked, onCheckedChange = null) else ItemThumbnail(container, item.id, item.name)
                        },
                        headlineContent = { Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = {
                            Text(
                                listOfNotNull(
                                    item.categoryId?.let { id -> categories.firstOrNull { it.id == id }?.name },
                                    item.hsnSac?.let { stringResource(if (item.isService) Res.string.item_sac_code else Res.string.item_hsn_code, it) },
                                    if (item.taxRate !in slabsToday) stringResource(Res.string.item_gst_rate_not_current_slab, Fmt.percent(item.taxRate))
                                    else stringResource(Res.string.item_gst_rate, Fmt.percent(item.taxRate)),
                                ).joinToString(" · "),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingContent = {
                            Text(
                                Fmt.inr(item.salePrice) + (unitById[item.unitId]?.let { " / ${it.symbol}" } ?: ""),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                        modifier = Modifier
                            .animateItem(
                                fadeInSpec = if (reduced) null else motionTween(false, Motion.SHORT4),
                                placementSpec = if (reduced) null else motionTween(false, Motion.MEDIUM1, Motion.Emphasized),
                                fadeOutSpec = if (reduced) null else motionTween(false, Motion.SHORT3),
                            )
                            // Without item rights a row opens the read-only stock view, so only stocked goods open.
                            .then(
                                if (selecting) Modifier.toggleable(isPicked, role = Role.Checkbox) { picked = if (it) picked + item.id else picked - item.id }
                                else if (canEdit) Modifier.clickable(onClickLabel = stringResource(Res.string.item_edit_item)) { onOpen(item.id) }
                                else if (item.trackInventory && !item.isService) Modifier.clickable(onClickLabel = stringResource(Res.string.item_open_item_stock)) { onOpen(item.id) }
                                else Modifier,
                            ),
                    )
                }
            }
        }
    }
    if (bulkOpen) {
        BulkItemEditDialog(container, firmId, allItems.filter { it.id in picked }, slabsToday) { applied ->
            bulkOpen = false
            if (applied) { selecting = false; picked = emptySet() }
        }
    }
    if (pickCategory) {
        val anyCategory = stringResource(Res.string.item_any_category)
        PickerSheet<app.openbill.core.domain.model.ItemCategory?>(
            title = stringResource(Res.string.item_show_category),
            options = listOf<app.openbill.core.domain.model.ItemCategory?>(null) + categories.sortedBy { it.name.lowercase() },
            label = { it?.name ?: anyCategory },
            selected = { it?.id == categoryFilter },
            key = { it?.id ?: "any" },
            onSelect = { categoryFilter = it?.id; limit.intValue = PAGE_SIZE; pickCategory = false },
            onDismiss = { pickCategory = false },
        )
    }
}

data class ItemForm(
    val loaded: Boolean = false,
    val name: String = "",
    val isService: Boolean = false,
    val categoryId: String? = null,
    val unitId: String? = null,
    val hsnSac: String = "",
    val gstRate: Rate = Rate.ofPercent(18),
    val salePrice: String = "",
    val purchasePrice: String = "",
    /** Optional: second selling price before GST, and the printed maximum price including GST. */
    val wholesalePrice: String = "",
    val mrp: String = "",
    val sku: String = "",
    val trackInventory: Boolean = false,
    val trackBatch: Boolean = false,
    val trackSerial: Boolean = false,
    val lowStock: String = "",
    /** Suggested order quantity once stock reaches [lowStock]. */
    val reorder: String = "",
    val barcode: String = "",
    /** Optional second unit and how many primary units one of it holds ("12" for a box of 12). */
    val altUnitId: String? = null,
    val altFactor: String = "",
    /** Opening stock, recorded as a posted adjustment when a new tracked item is saved. */
    val openingQty: String = "",
    val openingCost: String = "",
    /** The business's custom item fields (label to value), plus any label this item still has that was removed since. */
    val custom: List<Pair<String, String>> = emptyList(),
    val errors: Map<String, UiText> = emptyMap(),
    val saving: Boolean = false,
    val failure: String? = null,
    /** Bumped on each rejected save so the screen can scroll the first error into view. */
    val rejectedSaves: Int = 0,
)

object ItemRules {
    /** The user-editable part of the form, for "unsaved changes" checks. */
    fun content(form: ItemForm): ItemForm =
        form.copy(loaded = true, errors = emptyMap(), saving = false, failure = null, rejectedSaves = 0)

    fun hasChanges(baseline: ItemForm?, current: ItemForm): Boolean =
        baseline != null && content(baseline) != content(current)

    fun validate(form: ItemForm): Map<String, UiText> = buildMap {
        if (form.name.isBlank()) put("name", UiText(Res.string.val_item_name_required))
        if (form.unitId == null) put("unit", UiText(Res.string.val_item_unit_required))
        Validation.hsnError(form.hsnSac)?.let { put("hsn", it) }
        Validation.moneyError(form.salePrice)?.let { put("sale", it) }
        Validation.moneyError(form.purchasePrice)?.let { put("purchase", it) }
        Validation.moneyError(form.wholesalePrice)?.let { put("wholesale", it) }
        Validation.moneyError(form.mrp)?.let { put("mrp", it) }
        if (form.lowStock.isNotBlank() && Parse.quantity(form.lowStock) == null) put("low", UiText(Res.string.val_item_quantity))
        if (form.trackInventory && !form.isService && form.reorder.isNotBlank() && Parse.quantity(form.reorder)?.let { it.scaledUnits > 0 } != true) put("reorder", UiText(Res.string.val_item_quantity_positive))
        if (form.openingQty.isNotBlank() && (Parse.quantity(form.openingQty)?.let { it.scaledUnits < 0 } != false)) put("opening", UiText(Res.string.val_item_quantity))
        Validation.moneyError(form.openingCost)?.let { put("openingCost", it) }
        // The opening adjustment needs batch or serial numbers it cannot collect; failing after the item is saved would duplicate it on retry.
        if (form.openingQty.isNotBlank() && form.trackInventory && !form.isService && (form.trackBatch || form.trackSerial) && "opening" !in this)
            put("opening", UiText(Res.string.val_item_opening_batch_serial))
        if (form.barcode.isNotBlank() && form.barcode.any { it.code !in 32..126 }) put("barcode", UiText(Res.string.val_item_barcode_chars))
        if (form.trackInventory && !form.isService && form.trackBatch && form.trackSerial) put("serial", UiText(Res.string.val_item_batch_and_serial))
        if (form.altUnitId != null) {
            if (form.altUnitId == form.unitId) put("altUnit", UiText(Res.string.val_item_alt_unit_diff))
            if (Parse.quantity(form.altFactor)?.let { it.scaledUnits > 0 } != true) put("altFactor", UiText(Res.string.val_item_alt_factor))
        }
    }
}

class ItemEditorModel(
    private val container: AppContainer,
    private val firmId: String,
    private val itemId: String?,
    private val scope: CoroutineScope,
    private val fieldLabels: List<String> = emptyList(),
) {
    private val _state = MutableStateFlow(ItemForm())
    val state: StateFlow<ItemForm> = _state
    private var existing: Item? = null

    /** The form as loaded; compared against to detect unsaved edits. */
    var baseline: ItemForm? = null
        private set

    init {
        scope.launch {
            val units = container.repositories.catalog.observeUnits(firmId).first()
            val defaultUnit = units.firstOrNull { it.symbol == "NOS" }?.id ?: units.firstOrNull()?.id
            if (itemId == null) {
                _state.value = ItemForm(loaded = true, unitId = defaultUnit, custom = fieldLabels.map { it to "" })
            } else {
                val item = container.repositories.catalog.findItem(itemId)
                existing = item
                _state.value = if (item == null) {
                    ItemForm(loaded = true, failure = getString(Res.string.val_item_not_found))
                } else {
                    ItemForm(
                        loaded = true,
                        name = item.name,
                        isService = item.isService,
                        categoryId = item.categoryId,
                        unitId = item.unitId,
                        hsnSac = item.hsnSac.orEmpty(),
                        gstRate = item.taxRate,
                        salePrice = if (item.salePrice.paise == 0L) "" else item.salePrice.format(),
                        purchasePrice = if (item.purchasePrice.paise == 0L) "" else item.purchasePrice.format(),
                        wholesalePrice = item.wholesalePrice?.format().orEmpty(),
                        mrp = item.mrp?.format().orEmpty(),
                        sku = item.sku.orEmpty(),
                        trackInventory = item.trackInventory,
                        trackBatch = item.trackBatch,
                        trackSerial = item.trackSerial,
                        lowStock = item.lowStockLevel?.format().orEmpty(),
                        reorder = item.reorderQuantity?.format().orEmpty(),
                        barcode = item.barcode.orEmpty(),
                        altUnitId = item.alternateUnitId,
                        altFactor = item.alternateUnitFactor?.format().orEmpty(),
                        custom = item.customFields.associate { it.label to it.value }.let { values ->
                            (fieldLabels + values.keys).distinct().map { it to values[it].orEmpty() }
                        },
                    )
                }
            }
            baseline = _state.value
        }
    }

    fun edit(transform: (ItemForm) -> ItemForm) {
        _state.update { old ->
            val next = transform(old)
            next.copy(errors = if (old.errors.isEmpty()) emptyMap() else ItemRules.validate(next))
        }
    }

    /** Moves the item to the recycle bin; [onDone] gets the item as it was, for undo. */
    fun archive(onDone: (Item?) -> Unit) {
        val id = itemId ?: return
        _state.update { it.copy(saving = true, failure = null) }
        scope.launch {
            runCatching { container.repositories.catalog.archiveItem(id, container.now()) }
                .onSuccess { onDone(existing) }
                .onFailure { e -> _state.update { it.copy(saving = false, failure = e.message ?: getString(Res.string.val_item_could_not_remove)) } }
        }
    }

    fun save(onSaved: (Item) -> Unit) {
        val form = _state.value
        if (form.saving) return
        val errors = ItemRules.validate(form)
        if (errors.isNotEmpty()) {
            _state.update { it.copy(errors = errors, rejectedSaves = it.rejectedSaves + 1) }
            return
        }
        _state.update { it.copy(saving = true, failure = null) }
        scope.launch {
            val sku = form.sku.trim().ifBlank { null }
            // Only a changed SKU is checked, so an item that shares one from before stays editable.
            val skuOwner = sku?.takeIf { it != existing?.sku }?.let { runCatching { container.repositories.catalog.findSkuOwner(firmId, it, itemId) }.getOrNull() }
            if (skuOwner != null) {
                _state.update { it.copy(saving = false, errors = mapOf("sku" to UiText(Res.string.val_item_sku_used, skuOwner.name)), rejectedSaves = it.rejectedSaves + 1) }
                return@launch
            }
            runCatching {
                val now = container.now()
                val old = existing
                val item = (old ?: Item(
                    id = container.newId(),
                    firmId = firmId,
                    name = form.name.trim(),
                    unitId = form.unitId!!,
                    createdAt = now,
                    updatedAt = now,
                )).copy(
                    name = form.name.trim(),
                    unitId = form.unitId!!,
                    isService = form.isService,
                    categoryId = form.categoryId,
                    hsnSac = form.hsnSac.trim().ifBlank { null },
                    taxRate = form.gstRate,
                    salePrice = Parse.money(form.salePrice) ?: Money.ZERO,
                    purchasePrice = Parse.money(form.purchasePrice) ?: Money.ZERO,
                    wholesalePrice = form.wholesalePrice.takeIf { it.isNotBlank() }?.let(Parse::money),
                    mrp = form.mrp.takeIf { it.isNotBlank() }?.let(Parse::money),
                    sku = sku,
                    trackInventory = form.trackInventory && !form.isService,
                    trackBatch = form.trackBatch && form.trackInventory && !form.isService,
                    trackSerial = form.trackSerial && form.trackInventory && !form.isService,
                    lowStockLevel = Parse.quantity(form.lowStock).takeIf { form.lowStock.isNotBlank() },
                    reorderQuantity = Parse.quantity(form.reorder).takeIf { form.reorder.isNotBlank() && form.trackInventory && !form.isService },
                    barcode = form.barcode.trim().ifBlank { null },
                    alternateUnitId = form.altUnitId,
                    alternateUnitFactor = form.altUnitId?.let { Parse.quantity(form.altFactor) },
                    customFields = form.custom.mapNotNull { (label, value) ->
                        app.openbill.ui.invoice.DocFieldRules.clean(value).takeIf { it.isNotEmpty() }?.let { app.openbill.core.domain.model.DocumentField(label, it) }
                    },
                    updatedAt = now,
                )
                // Together or not at all: an item kept after its opening stock failed would be saved again on retry.
                container.repositories.transaction {
                    container.repositories.catalog.saveItem(item)
                    val opening = Parse.quantity(form.openingQty)
                    if (old == null && item.trackInventory && opening != null && opening.scaledUnits > 0) {
                        val godown = Inventory.ensureDefaultGodown(container, firmId)
                        val today = container.today()
                        val fy = container.repositories.firms.observeFinancialYears(firmId).first()
                            .firstOrNull { today >= it.startDate && today <= it.endDate }
                            ?: error("No financial year covers today")
                        val firm = container.repositories.firms.findFirm(firmId) ?: error("Unknown firm")
                        val id = container.newId()
                        StockVouchers(container.repositories.vouchers, container.postVoucher).adjust(
                            id, firmId, fy.id, firm.stateCode, today, "Opening stock",
                            listOf(
                                StockLineInput(
                                    itemId = item.id,
                                    description = item.name,
                                    quantity = opening,
                                    godownId = godown,
                                    unitCost = Inventory.unitCost(form.openingCost, item.purchasePrice),
                                ),
                            ),
                            { i -> "$id-$i" },
                            container.now(),
                        )
                    }
                }
                item
            }.onSuccess { saved ->
                baseline = _state.value
                onSaved(saved)
            }
                .onFailure { e -> _state.update { it.copy(saving = false, failure = e.message ?: getString(Res.string.val_item_could_not_save)) } }
        }
    }
}

@Composable
fun ItemEditScreen(
    container: AppContainer,
    session: Session,
    itemId: String?,
    onDone: () -> Unit,
    backHandler: BackHandlerSlot = { _, _ -> },
    onOpenStock: (String) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val model = remember(itemId) { ItemEditorModel(container, session.firm.id, itemId, scope, session.settings.itemFieldLabels) }
    val form by model.state.collectAsState()
    var confirmRemove by remember { mutableStateOf(false) }
    /** How the user is leaving while the discard question is open. */
    var leaving by remember { mutableStateOf<(() -> Unit)?>(null) }
    val scroll = rememberScrollState()
    LaunchedEffect(form.rejectedSaves) { if (form.rejectedSaves > 0) scroll.animateScrollTo(0) }
    val units by remember { container.repositories.catalog.observeUnits(session.firm.id) }.collectAsState(initial = emptyList<UnitOfMeasure>())
    var pickUnit by remember { mutableStateOf(false) }
    var pickAltUnit by remember { mutableStateOf(false) }
    var pickRate by remember { mutableStateOf(false) }
    val slabs = remember { gstSlabsOn(container.today()) }
    val messages = LocalAppMessages.current
    val undoLabel = stringResource(Res.string.item_undo)
    // The photo is held here and written to app storage once the item itself is saved.
    var photo by remember { mutableStateOf<app.openbill.ui.pdf.LogoImage?>(null) }
    var photoChanged by remember { mutableStateOf(false) }
    LaunchedEffect(itemId) { if (itemId != null) photo = runCatching { container.platform.loadItemImage(itemId) }.getOrNull() }
    val dirty = (ItemRules.hasChanges(model.baseline, form) || photoChanged) && !form.saving
    val requestClose = { if (dirty) leaving = onDone else onDone() }
    backHandler(dirty) { leaving = onDone }
    AskBeforeLeaving(dirty) { go -> leaving = { onDone(); go() } }
    fun save(leave: () -> Unit = onDone) = model.save { saved ->
        scope.launch {
            val stored = !photoChanged || runCatching { container.platform.saveItemImage(saved.id, photo) }.isSuccess
            if (photoChanged) container.invoiceStyles.imageVersion.value++
            messages?.show(getString(if (itemId == null) Res.string.item_added else Res.string.item_saved, saved.name) + if (stored) "" else getString(Res.string.item_photo_not_stored))
            leave()
        }
    }

    Scaffold(
        snackbarHost = { AppSnackbarHost() },
        topBar = {
            AppTopBar(if (itemId == null) stringResource(Res.string.item_new_item) else stringResource(Res.string.item_edit_item), onBack = requestClose) {
                if (itemId != null && form.trackInventory) {
                    TextButton(onClick = { if (dirty) leaving = { onOpenStock(itemId) } else onOpenStock(itemId) }) { Text(stringResource(Res.string.item_stock)) }
                }
                if (itemId != null && app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.CANCEL_DELETE)) {
                    IconButton(onClick = { confirmRemove = true }, enabled = !form.saving) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(Res.string.item_remove_item))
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
                FormField(stringResource(Res.string.item_name_required), form.name, { v -> model.edit { it.copy(name = v) } }, error = form.errors["name"]?.text(), capitalization = KeyboardCapitalization.Words)
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    SelectableChip(stringResource(Res.string.item_goods), !form.isService, { model.edit { it.copy(isService = false) } })
                    SelectableChip(stringResource(Res.string.item_service), form.isService, { model.edit { it.copy(isService = true) } })
                }
                app.openbill.ui.setup.PendingFirmImagePicker(
                    container, photo, { photo = it; photoChanged = true }, stringResource(Res.string.item_photo),
                    stringResource(Res.string.item_photo_supporting), maxEdgePx = ITEM_IMAGE_EDGE_PX, camera = true,
                )
                val categories by remember { container.repositories.catalog.observeCategories(session.firm.id) }.collectAsState(initial = emptyList())
                var pickCategory by remember { mutableStateOf(false) }
                PickerField(
                    stringResource(Res.string.item_category),
                    form.categoryId?.let { id -> categories.firstOrNull { it.id == id }?.name }.orEmpty(),
                    { pickCategory = true },
                    placeholder = stringResource(Res.string.item_category_placeholder),
                )
                if (pickCategory) {
                    ItemCategorySheet(container, session.firm.id, form.categoryId, { id -> model.edit { it.copy(categoryId = id) }; pickCategory = false }, { pickCategory = false })
                }
                PickerField(
                    stringResource(Res.string.item_unit_required),
                    units.firstOrNull { it.id == form.unitId }?.let { "${it.name} (${it.symbol})" } ?: "",
                    { pickUnit = true },
                    error = form.errors["unit"]?.text(),
                )
                PickerField(
                    stringResource(Res.string.item_alternate_unit),
                    units.firstOrNull { it.id == form.altUnitId }?.let { "${it.name} (${it.symbol})" } ?: "",
                    { pickAltUnit = true },
                    error = form.errors["altUnit"]?.text(),
                    placeholder = stringResource(Res.string.item_alternate_unit_placeholder),
                )
                if (form.altUnitId != null) {
                    val alt = units.firstOrNull { it.id == form.altUnitId }?.symbol.orEmpty()
                    val unit = units.firstOrNull { it.id == form.unitId }?.symbol.orEmpty()
                    FormField(
                        stringResource(Res.string.item_alt_holds, alt), form.altFactor, { v -> model.edit { it.copy(altFactor = v) } },
                        error = form.errors["altFactor"]?.text(), keyboardType = KeyboardType.Decimal, suffix = unit,
                        supporting = stringResource(Res.string.item_alt_supporting, alt, unit),
                    )
                    TextButton(onClick = { model.edit { it.copy(altUnitId = null, altFactor = "") } }) { Text(stringResource(Res.string.item_no_alternate_unit)) }
                }
                FormField(
                    stringResource(if (form.isService) Res.string.item_sac_code_label else Res.string.item_hsn_code_label),
                    form.hsnSac,
                    { v -> model.edit { it.copy(hsnSac = v.filter(Char::isDigit).take(8)) } },
                    error = form.errors["hsn"]?.text(),
                    keyboardType = KeyboardType.Number,
                    supporting = stringResource(Res.string.item_hsn_digits_supporting),
                )
                var hsnSearch by remember { mutableStateOf(false) }
                TextButton(onClick = { hsnSearch = true }) { Text(stringResource(Res.string.item_search_hsn_offline)) }
                if (hsnSearch) {
                    var q by remember { mutableStateOf(form.hsnSac) }
                    AlertDialog(
                        onDismissRequest = { hsnSearch = false },
                        title = { Text(stringResource(Res.string.item_hsn_sac_codes)) },
                        text = {
                            Column {
                                FormField(stringResource(Res.string.item_code_or_description), q, { q = it })
                                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                                    HsnCodes.search(q).forEach { (code, desc) ->
                                        ListItem(
                                            headlineContent = { Text(code) },
                                            supportingContent = { Text(desc) },
                                            modifier = Modifier.clickable(role = Role.Button) {
                                                model.edit { it.copy(hsnSac = code) }
                                                hsnSearch = false
                                            },
                                        )
                                    }
                                }
                            }
                        },
                        confirmButton = { TextButton(onClick = { hsnSearch = false }) { Text(stringResource(Res.string.item_close)) } },
                    )
                }
                PickerField(stringResource(Res.string.item_gst_rate_label), "${Fmt.percent(form.gstRate)}%", { pickRate = true })
                FormField(
                    stringResource(Res.string.item_sale_price_before_gst),
                    form.salePrice,
                    { v -> model.edit { it.copy(salePrice = v) } },
                    error = form.errors["sale"]?.text(),
                    keyboardType = KeyboardType.Decimal,
                    prefix = "₹",
                    supporting = stringResource(Res.string.item_sale_price_supporting),
                )
                FormField(
                    stringResource(Res.string.item_wholesale_price),
                    form.wholesalePrice,
                    { v -> model.edit { it.copy(wholesalePrice = v) } },
                    error = form.errors["wholesale"]?.text(),
                    keyboardType = KeyboardType.Decimal,
                    prefix = "₹",
                    supporting = stringResource(Res.string.item_wholesale_price_supporting),
                )
                FormField(
                    stringResource(Res.string.item_mrp),
                    form.mrp,
                    { v -> model.edit { it.copy(mrp = v) } },
                    error = form.errors["mrp"]?.text(),
                    keyboardType = KeyboardType.Decimal,
                    prefix = "₹",
                    supporting = stringResource(Res.string.item_mrp_supporting),
                )
                FormField(
                    stringResource(Res.string.item_purchase_price),
                    form.purchasePrice,
                    { v -> model.edit { it.copy(purchasePrice = v) } },
                    error = form.errors["purchase"]?.text(),
                    keyboardType = KeyboardType.Decimal,
                    prefix = "₹",
                    imeAction = ImeAction.Done,
                )
                if (!form.isService) {
                    SectionHeader(stringResource(Res.string.item_stock))
                    SwitchRow(stringResource(Res.string.item_track_stock), stringResource(Res.string.item_track_stock_supporting), form.trackInventory, { v -> model.edit { it.copy(trackInventory = v) } })
                    if (form.trackInventory) {
                        // An item uses batches or serials, never both: switching one on turns the other off.
                        SwitchRow(stringResource(Res.string.item_batch_and_expiry), stringResource(Res.string.item_batch_and_expiry_supporting), form.trackBatch, { v -> model.edit { it.copy(trackBatch = v, trackSerial = it.trackSerial && !v) } })
                        SwitchRow(stringResource(Res.string.item_serial_imei), stringResource(Res.string.item_serial_imei_supporting), form.trackSerial, { v -> model.edit { it.copy(trackSerial = v, trackBatch = it.trackBatch && !v) } })
                        form.errors["serial"]?.let { Text(it.text(), color = MaterialTheme.colorScheme.error) }
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            FormField(
                                stringResource(Res.string.item_low_stock_level),
                                form.lowStock,
                                { v -> model.edit { it.copy(lowStock = v) } },
                                Modifier.weight(1f),
                                error = form.errors["low"]?.text(),
                                keyboardType = KeyboardType.Decimal,
                                supporting = stringResource(Res.string.item_low_stock_supporting),
                            )
                            FormField(
                                stringResource(Res.string.item_reorder_quantity),
                                form.reorder,
                                { v -> model.edit { it.copy(reorder = v) } },
                                Modifier.weight(1f),
                                error = form.errors["reorder"]?.text(),
                                keyboardType = KeyboardType.Decimal,
                                supporting = stringResource(Res.string.item_reorder_supporting),
                            )
                        }
                        if (itemId == null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                FormField(
                                    stringResource(Res.string.item_opening_stock),
                                    form.openingQty,
                                    { v -> model.edit { it.copy(openingQty = v) } },
                                    Modifier.weight(1f),
                                    error = form.errors["opening"]?.text(),
                                    keyboardType = KeyboardType.Decimal,
                                )
                                FormField(
                                    stringResource(Res.string.item_cost_per_unit),
                                    form.openingCost,
                                    { v -> model.edit { it.copy(openingCost = v) } },
                                    Modifier.weight(1f),
                                    error = form.errors["openingCost"]?.text(),
                                    keyboardType = KeyboardType.Decimal,
                                    prefix = "₹",
                                )
                            }
                        }
                    }
                }
                if (form.custom.isNotEmpty()) {
                    SectionHeader(stringResource(Res.string.item_more_details))
                    form.custom.forEachIndexed { i, (label, value) ->
                        FormField(
                            label, value,
                            { v -> model.edit { f -> f.copy(custom = f.custom.toMutableList().also { it[i] = label to v.take(app.openbill.ui.invoice.DocFieldRules.MAX) }) } },
                            supporting = if (label in session.settings.itemFieldLabels) null else stringResource(Res.string.item_custom_field_removed_supporting),
                        )
                    }
                }
                FormField(
                    stringResource(Res.string.item_sku),
                    form.sku,
                    { v -> model.edit { it.copy(sku = v.take(40)) } },
                    error = form.errors["sku"]?.text(),
                    capitalization = KeyboardCapitalization.Characters,
                    supporting = stringResource(Res.string.item_sku_supporting),
                )
                FormField(
                    stringResource(Res.string.item_barcode),
                    form.barcode,
                    { v -> model.edit { it.copy(barcode = v.trim()) } },
                    error = form.errors["barcode"]?.text(),
                    supporting = stringResource(Res.string.item_barcode_supporting),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    OutlinedButton(onClick = { model.edit { it.copy(barcode = Inventory.generateBarcode(container.now().toEpochMilliseconds())) } }) {
                        Text(stringResource(Res.string.item_generate_barcode))
                    }
                    BarcodeScanButton(onScanned = { code -> model.edit { it.copy(barcode = code) } })
                }
                form.failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Spacer(Modifier.height(Spacing.sm))
                PrimaryButton(stringResource(Res.string.item_save_item), { save() }, Modifier.fillMaxWidth(), busy = form.saving, busyText = stringResource(Res.string.item_saving))
                Spacer(Modifier.height(Spacing.xl))
            }
        }
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(stringResource(Res.string.item_remove_title)) },
            text = { Text(stringResource(Res.string.item_remove_description)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    model.archive { removed ->
                        if (removed != null) {
                            scope.launch {
                                messages?.show(getString(Res.string.item_removed, removed.name), actionLabel = undoLabel) {
                                    container.repositories.catalog.saveItem(removed.copy(deletedAt = null, updatedAt = container.now()))
                                }
                            }
                        }
                        onDone()
                    }
                }) {
                    Text(stringResource(Res.string.item_remove), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(stringResource(Res.string.item_keep)) } },
        )
    }
    leaving?.let { leave ->
        DiscardChangesDialog(
            message = stringResource(Res.string.item_discard_changes_message),
            onDiscard = { leaving = null; leave() },
            onKeepEditing = { leaving = null },
            onSave = { leaving = null; save(leave) },
            saveLabel = stringResource(Res.string.item_save_item),
        )
    }
    if (pickUnit) {
        UnitSheet(container, session.firm.id, units, form.unitId, { u -> model.edit { it.copy(unitId = u.id) }; pickUnit = false }, { pickUnit = false })
    }
    if (pickAltUnit) {
        UnitSheet(container, session.firm.id, units, form.altUnitId, { u -> model.edit { it.copy(altUnitId = u.id) }; pickAltUnit = false }, { pickAltUnit = false })
    }
    if (pickRate) {
        GstRateSheet(slabs, form.gstRate, { r -> model.edit { it.copy(gstRate = r) }; pickRate = false }, { pickRate = false })
    }
}
