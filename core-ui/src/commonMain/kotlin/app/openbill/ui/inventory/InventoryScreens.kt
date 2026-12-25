package app.openbill.ui.inventory

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import app.openbill.core.domain.model.Access
import app.openbill.core.domain.model.Batch
import app.openbill.core.domain.model.Godown
import app.openbill.core.domain.model.Item
import app.openbill.core.domain.model.Permission
import app.openbill.core.domain.model.SerialStatus
import app.openbill.core.domain.model.StockDirection
import app.openbill.core.domain.model.StockMovement
import app.openbill.core.domain.model.Voucher
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.domain.service.ItemStock
import app.openbill.core.domain.service.StockValuation
import app.openbill.core.domain.usecase.StockLineInput
import app.openbill.core.domain.usecase.StockVouchers
import app.openbill.core.model.Money
import app.openbill.core.model.Quantity
import app.openbill.core.model.Ulid
import app.openbill.ui.AppContainer
import app.openbill.ui.notify.ErrorCode
import app.openbill.ui.notify.recorded
import app.openbill.ui.BackHandlerSlot
import app.openbill.ui.Session
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.components.AppSearchBar
import app.openbill.ui.components.AppTopBar
import app.openbill.ui.components.AskToDiscard
import app.openbill.ui.components.CenteredContent
import app.openbill.ui.components.DateField
import app.openbill.ui.components.EmptyState
import app.openbill.ui.components.FormColumn
import app.openbill.ui.components.FormField
import app.openbill.ui.components.LoadingState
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.StringResource
import app.openbill.ui.res.Res
import app.openbill.ui.res.misc_movement
import app.openbill.ui.res.misc_movement_sale
import app.openbill.ui.res.misc_movement_purchase
import app.openbill.ui.res.misc_movement_sales_return
import app.openbill.ui.res.misc_movement_purchase_return
import app.openbill.ui.res.misc_movement_adjustment
import app.openbill.ui.res.misc_movement_transfer
import app.openbill.ui.res.stock_add_godown
import app.openbill.ui.res.stock_add_in
import app.openbill.ui.res.stock_adjust
import app.openbill.ui.res.stock_adjust_stock
import app.openbill.ui.res.stock_adjusted
import app.openbill.ui.res.stock_barcode
import app.openbill.ui.res.stock_barcode_labels
import app.openbill.ui.res.stock_batch_expires_within_days
import app.openbill.ui.res.stock_batch_expiry_supporting
import app.openbill.ui.res.stock_batch_number_required
import app.openbill.ui.res.stock_cancel
import app.openbill.ui.res.stock_close
import app.openbill.ui.res.stock_could_not_record
import app.openbill.ui.res.stock_date
import app.openbill.ui.res.stock_edit
import app.openbill.ui.res.stock_err_choose_godown
import app.openbill.ui.res.stock_err_choose_item
import app.openbill.ui.res.stock_err_different_godown
import app.openbill.ui.res.stock_err_give_reason
import app.openbill.ui.res.stock_err_godown_exists
import app.openbill.ui.res.stock_err_name_required
import app.openbill.ui.res.stock_err_no_financial_year
import app.openbill.ui.res.stock_err_quantity_above_zero
import app.openbill.ui.res.stock_expired_n_days_ago
import app.openbill.ui.res.stock_expires
import app.openbill.ui.res.stock_expires_today
import app.openbill.ui.res.stock_expiry_date
import app.openbill.ui.res.stock_filter_all_count
import app.openbill.ui.res.stock_filter_low_stock_count
import app.openbill.ui.res.stock_from_godown_required
import app.openbill.ui.res.stock_godown
import app.openbill.ui.res.stock_godown_default_supporting
import app.openbill.ui.res.stock_godown_make_default
import app.openbill.ui.res.stock_godown_name
import app.openbill.ui.res.stock_godown_rename_label
import app.openbill.ui.res.stock_godown_required
import app.openbill.ui.res.stock_godown_tap_to_rename
import app.openbill.ui.res.stock_godowns_count
import app.openbill.ui.res.stock_godowns_title
import app.openbill.ui.res.stock_in_hand
import app.openbill.ui.res.stock_in_stock
import app.openbill.ui.res.stock_item
import app.openbill.ui.res.stock_item_batch
import app.openbill.ui.res.stock_item_not_found
import app.openbill.ui.res.stock_item_not_found_description
import app.openbill.ui.res.stock_item_required
import app.openbill.ui.res.stock_item_stock
import app.openbill.ui.res.stock_kept_in_audit_trail
import app.openbill.ui.res.stock_low_at
import app.openbill.ui.res.stock_low_stock_level
import app.openbill.ui.res.stock_n_already_expired_tap
import app.openbill.ui.res.stock_n_days_left
import app.openbill.ui.res.stock_n_items_low
import app.openbill.ui.res.stock_near_expiry
import app.openbill.ui.res.stock_new_godown
import app.openbill.ui.res.stock_no_items_track_stock
import app.openbill.ui.res.stock_no_match
import app.openbill.ui.res.stock_no_match_description
import app.openbill.ui.res.stock_no_movements
import app.openbill.ui.res.stock_no_movements_yet
import app.openbill.ui.res.stock_no_stock_items
import app.openbill.ui.res.stock_no_stock_items_description
import app.openbill.ui.res.stock_none
import app.openbill.ui.res.stock_note
import app.openbill.ui.res.stock_open_item_stock
import app.openbill.ui.res.stock_open_stock
import app.openbill.ui.res.stock_order_qty
import app.openbill.ui.res.stock_price_purchase_change
import app.openbill.ui.res.stock_price_sale_change
import app.openbill.ui.res.stock_print_labels
import app.openbill.ui.res.stock_quantity_required
import app.openbill.ui.res.stock_reason
import app.openbill.ui.res.stock_reason_required
import app.openbill.ui.res.stock_record_adjustment
import app.openbill.ui.res.stock_record_transfer
import app.openbill.ui.res.stock_remove_out
import app.openbill.ui.res.stock_rename_godown
import app.openbill.ui.res.stock_save
import app.openbill.ui.res.stock_saving
import app.openbill.ui.res.stock_search_placeholder
import app.openbill.ui.res.stock_section_batches
import app.openbill.ui.res.stock_section_by_godown
import app.openbill.ui.res.stock_section_movements
import app.openbill.ui.res.stock_section_price_changes
import app.openbill.ui.res.stock_section_serials_in_stock
import app.openbill.ui.res.stock_sell_these_first_tap
import app.openbill.ui.res.stock_serials_required
import app.openbill.ui.res.stock_serials_supporting
import app.openbill.ui.res.stock_show_batches
import app.openbill.ui.res.stock_title
import app.openbill.ui.res.stock_to_godown
import app.openbill.ui.res.stock_to_godown_required
import app.openbill.ui.res.stock_tracking_off
import app.openbill.ui.res.stock_tracking_off_manage
import app.openbill.ui.res.stock_transfer
import app.openbill.ui.res.stock_transfer_recorded
import app.openbill.ui.res.stock_transfer_title
import app.openbill.ui.res.stock_turn_on_stock_tracking_first
import app.openbill.ui.res.stock_unit_cost
import app.openbill.ui.res.stock_unit_cost_supporting
import app.openbill.ui.res.stock_unit_cost_supporting_with_price
import app.openbill.ui.res.stock_value_average_cost
import app.openbill.ui.res.stock_value_summary
import app.openbill.ui.res.stock_value_weighted_avg

/** Inventory helpers shared by the stock screens, the item editor and the invoice editor. */
object Inventory {

    /**
     * Batches with stock in [godownId] (any godown when null) for picking on an outward line,
     * first-expiring first (FEFO); batches without an expiry date come last.
     */
    fun fefo(batches: List<Batch>, movements: List<StockMovement>, godownId: String?): List<Pair<Batch, Quantity>> {
        val balance = movements.filter { it.batchId != null }.groupBy { it.batchId!! }.mapValues { (_, l) -> l.sumOf { it.quantity.scaledUnits } }
        return batches.filter { godownId == null || it.godownId == godownId }
            .mapNotNull { b -> balance[b.id]?.takeIf { it > 0 }?.let { b to Quantity.ofScaledUnits(it) } }
            .sortedWith(compareBy({ it.first.expiryDate == null }, { it.first.expiryDate }, { it.first.batchNumber }))
    }

    /** A new Code128-friendly barcode: "OB" plus 11 digits from the clock and a counter. */
    fun generateBarcode(millis: Long, salt: Int = 0): String =
        "OB" + ((millis * 10 + salt) % 100_000_000_000L).toString().padStart(11, '0')

    /** The firm's default godown, creating "Main godown" (and the setting) on first use. */
    suspend fun ensureDefaultGodown(container: AppContainer, firmId: String): String {
        val repos = container.repositories
        val settings = repos.firms.findSettings(firmId) ?: app.openbill.core.domain.model.FirmSettings(firmId = firmId)
        val godowns = repos.catalog.observeGodowns(firmId).first()
        settings.defaultGodownId?.takeIf { id -> godowns.any { it.id == id } }?.let { return it }
        val godown = godowns.firstOrNull { it.isDefault } ?: godowns.firstOrNull() ?: Godown(
            // The same id on every synced device, so two of them never add this row twice.
            id = Ulid.derived("godown", firmId, "Main godown").toString(),
            firmId = firmId,
            name = "Main godown",
            isDefault = true,
            createdAt = container.now(),
            updatedAt = container.now(),
        ).also { repos.catalog.saveGodown(it) }
        repos.firms.saveSettings(settings.copy(defaultGodownId = godown.id))
        return godown.id
    }

    /** A typed unit cost; blank (or unreadable) means the purchase price, not zero. */
    fun unitCost(text: String, purchasePrice: Money): Money =
        if (text.isBlank()) purchasePrice else Parse.money(text) ?: purchasePrice

    /** Cost prices, and stock values made from them, are for roles that manage prices or read reports. */
    val seesCosts: Boolean
        get() = Access.can(Permission.MANAGE_MASTERS) || Access.can(Permission.VIEW_REPORTS)

    /** What each godown holds, or the [total] when none holds anything; null for an item without any movement. */
    fun godownQuantities(byGodown: Map<String, Quantity>, godowns: List<Godown>, total: Quantity): String? =
        if (byGodown.isEmpty()) null
        else godowns.mapNotNull { g -> byGodown[g.id]?.takeIf { it.scaledUnits != 0L }?.let { "${g.name} ${Fmt.qty(it)}" } }
            .joinToString(" · ").ifEmpty { Fmt.qty(total) }

    fun splitSerials(text: String): List<String> =
        text.split('\n', ',', ';').map { it.trim() }.filter { it.isNotEmpty() }

    fun voucherKindRes(type: VoucherType?): StringResource = when (type) {
        VoucherType.SALE -> Res.string.misc_movement_sale
        VoucherType.PURCHASE -> Res.string.misc_movement_purchase
        VoucherType.CREDIT_NOTE -> Res.string.misc_movement_sales_return
        VoucherType.DEBIT_NOTE -> Res.string.misc_movement_purchase_return
        VoucherType.STOCK_ADJUSTMENT -> Res.string.misc_movement_adjustment
        VoucherType.STOCK_TRANSFER -> Res.string.misc_movement_transfer
        else -> Res.string.misc_movement
    }

    @Composable
    fun voucherLabel(v: Voucher?): String {
        if (v == null) return stringResource(Res.string.misc_movement)
        val kind = if (v.type == VoucherType.STOCK_ADJUSTMENT && v.notes != null) {
            v.notes
        } else {
            stringResource(voucherKindRes(v.type))
        }
        return listOfNotNull(kind, v.number).joinToString(" · ")
    }
}

/** Live stock positions of every inventory item of the firm. */
@Composable
fun rememberStock(container: AppContainer, firmId: String): State<List<ItemStock>?> = remember(firmId) {
    combine(
        container.repositories.catalog.observeItems(firmId),
        container.repositories.stock.observeStockPositions(firmId),
    ) { items, positions -> StockValuation.summarize(items, positions) }
}.collectAsState(initial = null)

@Composable
fun SwitchRow(label: String, supporting: String?, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    ListItem(
        headlineContent = { Text(label) },
        supportingContent = supporting?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0f)),
        modifier = Modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
    )
}

/** Dashboard card: stock value and the number of items at or below their low-stock level. */
@Composable
fun StockDashboardCard(container: AppContainer, session: Session, onOpen: (lowOnly: Boolean) -> Unit) {
    Column {
        StockValueCard(container, session, onOpen)
        NearExpiryCard(container, session)
    }
}

/**
 * Dashboard card: batches with stock that expire within the business's near-expiry window
 * (expired ones included); opens the list. Hidden when the window is 0 or nothing is due.
 */
@Composable
fun NearExpiryCard(container: AppContainer, session: Session) {
    val days = session.settings.nearExpiryDays
    if (days <= 0) return
    val today = remember { container.today() }
    val through = remember(days) { today.plus(kotlinx.datetime.DatePeriod(days = days)) }
    val due by remember(session.firm.id, through) { container.repositories.stock.observeExpiringBatches(session.firm.id, through) }.collectAsState(initial = emptyList())
    if (due.isEmpty()) return
    val items by remember(session.firm.id) { container.repositories.catalog.observeItems(session.firm.id) }.collectAsState(initial = emptyList())
    val names = items.associate { it.id to it.name }
    val expired = due.count { (b, _) -> b.expiryDate!! < today }
    var open by remember { mutableStateOf(false) }
    Card(
        Modifier.fillMaxWidth().padding(horizontal = pageGutter, vertical = Spacing.xs).clickable(onClickLabel = stringResource(Res.string.stock_show_batches)) { open = true },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer),
    ) {
        ListItem(
            leadingContent = { Icon(Icons.Outlined.Warning, contentDescription = null) },
            headlineContent = { Text(pluralStringResource(Res.plurals.stock_batch_expires_within_days, due.size, due.size, days)) },
            supportingContent = { Text(if (expired > 0) stringResource(Res.string.stock_n_already_expired_tap, expired) else stringResource(Res.string.stock_sell_these_first_tap)) },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0f)),
        )
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(stringResource(Res.string.stock_near_expiry)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    due.forEach { (b, qty) ->
                        val expiry = b.expiryDate!!
                        val left = today.daysUntil(expiry)
                        ListItem(
                            headlineContent = { Text(stringResource(Res.string.stock_item_batch, names[b.itemId] ?: stringResource(Res.string.stock_item), b.batchNumber)) },
                            supportingContent = {
                                Text(
                                    stringResource(
                                        Res.string.stock_batch_expiry_supporting,
                                        Fmt.qty(qty),
                                        Fmt.date(expiry),
                                        when {
                                            left < 0 -> stringResource(Res.string.stock_expired_n_days_ago, -left)
                                            left == 0 -> stringResource(Res.string.stock_expires_today)
                                            else -> stringResource(Res.string.stock_n_days_left, left)
                                        },
                                    ),
                                )
                            },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0f)),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(Res.string.stock_close)) } },
        )
    }
}

/** Stock value and the number of items at or below their low-stock level. */
@Composable
private fun StockValueCard(container: AppContainer, session: Session, onOpen: (lowOnly: Boolean) -> Unit) {
    val stock by rememberStock(container, session.firm.id)
    val list = stock ?: return
    if (list.isEmpty()) return
    val low = list.count { it.isLow }
    val value = list.fold(Money.ZERO) { a, s -> a + s.valuation.value }
    Card(
        Modifier.fillMaxWidth().padding(horizontal = pageGutter, vertical = Spacing.xs).clickable(onClickLabel = stringResource(Res.string.stock_open_stock)) { onOpen(low > 0) },
        colors = CardDefaults.cardColors(
            containerColor = if (low > 0) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        ListItem(
            leadingContent = { Icon(if (low > 0) Icons.Outlined.Warning else Icons.Outlined.ShoppingCart, contentDescription = null) },
            headlineContent = { Text(if (low > 0) pluralStringResource(Res.plurals.stock_n_items_low, low, low) else stringResource(Res.string.stock_in_hand)) },
            supportingContent = if (Inventory.seesCosts) ({ Text(stringResource(Res.string.stock_value_summary, Fmt.inr(value), list.size)) }) else null,
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0f)),
        )
    }
}

@Composable
fun StockSummaryScreen(
    container: AppContainer,
    session: Session,
    lowOnly: Boolean,
    onOpenItem: (String) -> Unit,
    onAdjust: () -> Unit,
    onTransfer: () -> Unit,
    onGodowns: () -> Unit,
    onLabels: () -> Unit,
    onBack: () -> Unit,
) {
    val stock by rememberStock(container, session.firm.id)
    val godowns by remember { container.repositories.catalog.observeGodowns(session.firm.id) }.collectAsState(initial = emptyList())
    var query by rememberSaveable { mutableStateOf("") }
    var low by rememberSaveable { mutableStateOf(lowOnly) }
    Scaffold(topBar = { AppTopBar(stringResource(Res.string.stock_title), onBack = onBack) }) { padding ->
        CenteredContent(Modifier.padding(padding)) {
            val list = stock
            if (list == null) {
                LoadingState()
                return@CenteredContent
            }
            val shown = list.filter { (!low || it.isLow) && it.item.matchesStock(query) }
            LazyColumn(contentPadding = PaddingValues(bottom = Spacing.xl)) {
                if (Inventory.seesCosts) item(key = "totals") {
                    val value = list.fold(Money.ZERO) { a, s -> a + s.valuation.value }
                    Column(Modifier.padding(horizontal = pageGutter, vertical = Spacing.sm)) {
                        Text(stringResource(Res.string.stock_value_weighted_avg), style = MaterialTheme.typography.bodyMedium)
                        Text(Fmt.inr(value), style = MaterialTheme.typography.headlineSmall)
                    }
                }
                item(key = "actions") {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = pageGutter),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        if (app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.MANAGE_MASTERS)) {
                            OutlinedButton(onClick = onAdjust) { Text(stringResource(Res.string.stock_adjust_stock)) }
                            OutlinedButton(onClick = onTransfer, enabled = godowns.size > 1) { Text(stringResource(Res.string.stock_transfer)) }
                        }
                        OutlinedButton(onClick = onGodowns) { Text(stringResource(Res.string.stock_godowns_count, godowns.size)) }
                        OutlinedButton(onClick = onLabels) { Text(stringResource(Res.string.stock_barcode_labels)) }
                    }
                }
                item(key = "search") { AppSearchBar(query, { query = it }, stringResource(Res.string.stock_search_placeholder)) }
                item(key = "filters") {
                    Row(Modifier.padding(horizontal = pageGutter), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        SelectableChip(stringResource(Res.string.stock_filter_all_count, list.size), !low, { low = false })
                        SelectableChip(stringResource(Res.string.stock_filter_low_stock_count, list.count { it.isLow }), low, { low = true })
                    }
                }
                if (list.isEmpty()) {
                    item(key = "none") {
                        EmptyState(
                            Icons.Outlined.ShoppingCart,
                            stringResource(Res.string.stock_no_stock_items),
                            stringResource(Res.string.stock_no_stock_items_description),
                        )
                    }
                } else if (shown.isEmpty()) {
                    item(key = "empty") { EmptyState(Icons.Outlined.Search, stringResource(Res.string.stock_no_match), stringResource(Res.string.stock_no_match_description)) }
                }
                items(shown, key = { it.item.id }) { s ->
                    ListItem(
                        headlineContent = { Text(s.item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = {
                            Text(
                                (Inventory.godownQuantities(s.byGodown, godowns, s.quantity) ?: stringResource(Res.string.stock_no_movements)) +
                                    (s.item.lowStockLevel?.let { " · " + stringResource(Res.string.stock_low_at, Fmt.qty(it)) } ?: "") +
                                    (s.item.lowStockLevel?.takeIf { s.isLow }?.let { level ->
                                        " · " + stringResource(Res.string.stock_order_qty, Fmt.qty(app.openbill.core.domain.report.Reports.suggestedOrder(s.item.reorderQuantity, app.openbill.core.model.Quantity.ofScaledUnits(level.scaledUnits - s.quantity.scaledUnits))))
                                    } ?: ""),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingContent = {
                            Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                                Text(
                                    Fmt.qty(s.quantity),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (s.isLow) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                                )
                                if (Inventory.seesCosts) Text(Fmt.inr(s.valuation.value), style = MaterialTheme.typography.bodySmall)
                            }
                        },
                        modifier = Modifier.clickable(onClickLabel = stringResource(Res.string.stock_open_item_stock)) { onOpenItem(s.item.id) },
                    )
                }
            }
        }
    }
}

private fun Item.matchesStock(query: String): Boolean {
    val q = query.trim()
    if (q.isEmpty()) return true
    return name.contains(q, true) || (sku?.contains(q, true) ?: false) || (barcode?.contains(q, true) ?: false)
}

/** One item's stock by godown, valuation, batches, serials and its read-only movement timeline. */
@Composable
fun ItemStockScreen(
    container: AppContainer,
    session: Session,
    itemId: String,
    onBack: () -> Unit,
    onAdjust: () -> Unit,
    onTransfer: () -> Unit,
    onEditItem: () -> Unit,
    onLabels: () -> Unit,
) {
    val firmId = session.firm.id
    val repos = container.repositories
    val items by remember { repos.catalog.observeItems(firmId) }.collectAsState(initial = null)
    val movements by remember(itemId) { repos.stock.observeItemMovements(firmId, itemId) }.collectAsState(initial = emptyList())
    val godowns by remember { repos.catalog.observeGodowns(firmId) }.collectAsState(initial = emptyList())
    val batches by remember(itemId) { repos.stock.observeBatches(itemId) }.collectAsState(initial = emptyList())
    val serials by remember(itemId) { repos.stock.observeSerials(itemId) }.collectAsState(initial = emptyList())
    // Price history shows cost prices too.
    val seesPrices = Inventory.seesCosts
    val priceChanges by remember(itemId, seesPrices) {
        if (seesPrices) repos.catalog.observePriceChanges(firmId, itemId) else kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    // Only the vouchers behind this item's movements, looked up as they appear.
    val voucherById = remember(itemId) { androidx.compose.runtime.mutableStateMapOf<String, Voucher>() }
    androidx.compose.runtime.LaunchedEffect(movements) {
        movements.map { it.voucherId }.distinct().filterNot { it in voucherById }
            .forEach { id -> repos.vouchers.findVoucher(id)?.let { voucherById[id] = it } }
    }
    val item = items?.firstOrNull { it.id == itemId }
    val godownName = godowns.associate { it.id to it.name }
    val canManage = app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.MANAGE_MASTERS)
    Scaffold(
        topBar = {
            AppTopBar(item?.name ?: stringResource(Res.string.stock_item_stock), onBack = onBack) {
                if (canManage) TextButton(onClick = onEditItem) { Text(stringResource(Res.string.stock_edit)) }
            }
        },
    ) { padding ->
        CenteredContent(Modifier.padding(padding)) {
            if (items == null) {
                LoadingState()
                return@CenteredContent
            }
            if (item == null) {
                EmptyState(Icons.Outlined.Search, stringResource(Res.string.stock_item_not_found), stringResource(Res.string.stock_item_not_found_description))
                return@CenteredContent
            }
            val valuation = StockValuation.value(movements)
            val byGodown = movements.groupBy { it.godownId }.mapValues { (_, l) -> Quantity.ofScaledUnits(l.sumOf { it.quantity.scaledUnits }) }
            val batchBalance = movements.filter { it.batchId != null }.groupBy { it.batchId!! }
                .mapValues { (_, l) -> Quantity.ofScaledUnits(l.sumOf { it.quantity.scaledUnits }) }
            LazyColumn(contentPadding = PaddingValues(horizontal = pageGutter, vertical = Spacing.sm)) {
                item(key = "head") {
                    Column {
                        Text(stringResource(Res.string.stock_in_stock), style = MaterialTheme.typography.bodyMedium)
                        Text(Fmt.qty(valuation.quantity), style = MaterialTheme.typography.headlineSmall)
                        val facts = listOfNotNull(
                            if (seesPrices) stringResource(Res.string.stock_value_average_cost, Fmt.inr(valuation.value), Fmt.inr(valuation.averageCost)) else null,
                            item.lowStockLevel?.let { stringResource(Res.string.stock_low_stock_level, Fmt.qty(it)) },
                        )
                        if (facts.isNotEmpty()) Text(
                            facts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        item.barcode?.let { Text(stringResource(Res.string.stock_barcode, it), style = MaterialTheme.typography.bodySmall) }
                        Row(Modifier.padding(top = Spacing.sm).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            if (canManage) {
                                OutlinedButton(onClick = onAdjust) { Text(stringResource(Res.string.stock_adjust)) }
                                OutlinedButton(onClick = onTransfer, enabled = godowns.size > 1) { Text(stringResource(Res.string.stock_transfer)) }
                            }
                            OutlinedButton(onClick = onLabels, enabled = item.barcode != null) { Text(stringResource(Res.string.stock_print_labels)) }
                        }
                        if (!item.trackInventory) {
                            Text(
                                if (canManage) stringResource(Res.string.stock_tracking_off_manage) else stringResource(Res.string.stock_tracking_off),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = Spacing.sm),
                            )
                        }
                    }
                }
                item(key = "godowns") { SectionHeader(stringResource(Res.string.stock_section_by_godown)) }
                items(godowns, key = { "g" + it.id }) { g ->
                    ListItem(
                        headlineContent = { Text(g.name) },
                        trailingContent = { Text(Fmt.qty(byGodown[g.id] ?: Quantity.of(0))) },
                    )
                }
                if (batches.isNotEmpty()) {
                    item(key = "batches") { SectionHeader(stringResource(Res.string.stock_section_batches)) }
                    items(batches, key = { "b" + it.id }) { b ->
                        ListItem(
                            headlineContent = { Text(b.batchNumber) },
                            supportingContent = { Text((godownName[b.godownId] ?: "") + (b.expiryDate?.let { " · " + stringResource(Res.string.stock_expires, Fmt.dateLong(it)) } ?: "")) },
                            trailingContent = { Text(Fmt.qty(batchBalance[b.id] ?: Quantity.of(0))) },
                        )
                    }
                }
                val inStock = serials.filter { it.status == SerialStatus.IN_STOCK }
                if (serials.isNotEmpty()) {
                    item(key = "serials") { SectionHeader(stringResource(Res.string.stock_section_serials_in_stock, inStock.size)) }
                    item(key = "serial-list") {
                        Text(inStock.joinToString(", ") { it.serialNumber }.ifEmpty { stringResource(Res.string.stock_none) }, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (priceChanges.isNotEmpty()) {
                    item(key = "prices") { SectionHeader(stringResource(Res.string.stock_section_price_changes)) }
                    items(priceChanges.take(20), key = { "p" + it.at.toEpochMilliseconds() + it.sale.paise }) { c ->
                        ListItem(
                            headlineContent = {
                                Text(
                                    listOfNotNull(
                                        stringResource(Res.string.stock_price_sale_change, Fmt.inr(c.oldSale), Fmt.inr(c.sale)).takeIf { c.sale != c.oldSale },
                                        c.purchase?.takeIf { c.oldPurchase != null && it != c.oldPurchase }?.let {
                                            stringResource(Res.string.stock_price_purchase_change, Fmt.inr(c.oldPurchase!!), Fmt.inr(it))
                                        },
                                    ).joinToString(" · "),
                                )
                            },
                            supportingContent = { Text(Fmt.dateLong(c.at.toLocalDateTime(container.timeZone).date)) },
                        )
                        HorizontalDivider()
                    }
                }
                item(key = "timeline") { SectionHeader(stringResource(Res.string.stock_section_movements)) }
                if (movements.isEmpty()) {
                    item(key = "no-moves") { Text(stringResource(Res.string.stock_no_movements_yet), style = MaterialTheme.typography.bodyMedium) }
                }
                items(movements, key = { "m" + it.id }) { m -> MovementRow(m, voucherById[m.voucherId], godownName[m.godownId], showCost = seesPrices) }
            }
        }
    }
}

@Composable
private fun MovementRow(m: StockMovement, voucher: Voucher?, godown: String?, showCost: Boolean) {
    val inward = m.quantity.scaledUnits > 0
    ListItem(
        headlineContent = { Text(Inventory.voucherLabel(voucher), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(listOfNotNull(Fmt.dateLong(m.date), godown, m.unitCost?.takeIf { showCost }?.let { "@ ${Fmt.inr(it)}" }).joinToString(" · ")) },
        trailingContent = {
            Text(
                (if (inward) "+" else "−") + Fmt.qty(Quantity.ofScaledUnits(kotlin.math.abs(m.quantity.scaledUnits))),
                style = MaterialTheme.typography.titleSmall,
                color = if (inward) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        },
    )
    HorizontalDivider()
}

private val REASONS = listOf("Opening stock", "Damaged", "Expired", "Lost / theft", "Found", "Stock count correction", "Own use")

/** Records a stock adjustment (with a reason) or a godown transfer as a posted voucher. */
@Composable
fun StockEntryScreen(
    container: AppContainer,
    session: Session,
    itemId: String?,
    transfer: Boolean,
    onDone: () -> Unit,
    backHandler: BackHandlerSlot = { _, _ -> },
) {
    val firmId = session.firm.id
    val repos = container.repositories
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    val items by remember { repos.catalog.observeItems(firmId) }.collectAsState(initial = emptyList())
    val godowns by remember { repos.catalog.observeGodowns(firmId) }.collectAsState(initial = emptyList())
    val stockItems = items.filter { it.trackInventory && !it.isService }
    var selectedItemId by rememberSaveable { mutableStateOf(itemId) }
    val item = stockItems.firstOrNull { it.id == selectedItemId }
    var godownId by rememberSaveable { mutableStateOf(session.settings.defaultGodownId) }
    var toGodownId by rememberSaveable { mutableStateOf<String?>(null) }
    var inward by rememberSaveable { mutableStateOf(true) }
    var qty by rememberSaveable { mutableStateOf("") }
    var cost by rememberSaveable { mutableStateOf("") }
    var reason by rememberSaveable { mutableStateOf("") }
    var batch by rememberSaveable { mutableStateOf("") }
    var expiry by remember { mutableStateOf<LocalDate?>(null) }
    var serialText by rememberSaveable { mutableStateOf("") }
    var date by remember { mutableStateOf(container.today()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf<String?>(null) } // "item", "from", "to"
    val openedOn = remember { container.today() }
    val leaving = remember { mutableStateOf<(() -> Unit)?>(null) }
    val dirty = !busy && hasStockInput(
        chosen = listOf(selectedItemId, godownId, toGodownId, inward, date, expiry),
        opened = listOf(itemId, session.settings.defaultGodownId, null, true, openedOn, null),
        typed = listOf(qty, cost, reason, batch, serialText),
    )
    val requestClose = { if (dirty) leaving.value = onDone else if (!busy) onDone() }
    backHandler(true) { requestClose() }

    val errChooseItem = stringResource(Res.string.stock_err_choose_item)
    val errQuantityAboveZero = stringResource(Res.string.stock_err_quantity_above_zero)
    val errChooseGodown = stringResource(Res.string.stock_err_choose_godown)
    val errNoFinancialYear = stringResource(Res.string.stock_err_no_financial_year)
    val errGiveReason = stringResource(Res.string.stock_err_give_reason)
    val errDifferentGodown = stringResource(Res.string.stock_err_different_godown)
    val msgTransferRecorded = stringResource(Res.string.stock_transfer_recorded)
    val msgStockAdjusted = stringResource(Res.string.stock_adjusted)
    val errCouldNotRecord = stringResource(Res.string.stock_could_not_record)

    fun submit() {
        val itm = item ?: run { error = errChooseItem; return }
        val q = Parse.quantity(qty)?.takeIf { q -> q > Quantity.of(0) } ?: run { error = errQuantityAboveZero; return }
        val from = godownId ?: run { error = errChooseGodown; return }
        val fy = session.financialYearFor(date) ?: run { error = errNoFinancialYear; return }
        if (!transfer && reason.isBlank()) { error = errGiveReason; return }
        if (transfer && (toGodownId == null || toGodownId == from)) { error = errDifferentGodown; return }
        val unitCost = if (!transfer && inward) Inventory.unitCost(cost, itm.purchasePrice) else Money.ZERO
        busy = true
        error = null
        scope.launch {
            val line = StockLineInput(
                itemId = itm.id,
                description = itm.name,
                quantity = q,
                godownId = from,
                direction = if (inward) StockDirection.INWARD else StockDirection.OUTWARD,
                unitCost = unitCost,
                toGodownId = toGodownId.takeIf { transfer },
                batchNumber = batch.takeIf { itm.trackBatch },
                expiryDate = expiry.takeIf { itm.trackBatch },
                serialNumbers = if (itm.trackSerial) Inventory.splitSerials(serialText) else emptyList(),
            )
            val sv = StockVouchers(repos.vouchers, container.postVoucher)
            val id = container.newId()
            runCatching {
                if (transfer) {
                    sv.transfer(id, firmId, fy.id, session.firm.stateCode, date, reason.ifBlank { null }, listOf(line), { i -> "$id-$i" }, container.now())
                } else {
                    sv.adjust(id, firmId, fy.id, session.firm.stateCode, date, reason, listOf(line), { i -> "$id-$i" }, container.now())
                }
            }.recorded(container, ErrorCode.POST_DOCUMENT).onSuccess {
                messages?.show(if (transfer) msgTransferRecorded else msgStockAdjusted)
                onDone()
            }.onFailure { e ->
                busy = false
                error = e.message ?: errCouldNotRecord
            }
        }
    }

    Scaffold(topBar = { AppTopBar(if (transfer) stringResource(Res.string.stock_transfer_title) else stringResource(Res.string.stock_adjust_stock), onBack = requestClose) }) { padding ->
        CenteredContent(Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) {
            FormColumn(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = pageGutter, vertical = Spacing.sm)) {
                PickerField(stringResource(Res.string.stock_item_required), item?.name.orEmpty(), { pick = "item" }, supporting = if (stockItems.isEmpty()) stringResource(Res.string.stock_turn_on_stock_tracking_first) else null)
                val godownNames = godowns.associate { it.id to it.name }
                PickerField(if (transfer) stringResource(Res.string.stock_from_godown_required) else stringResource(Res.string.stock_godown_required), godownNames[godownId].orEmpty(), { pick = "from" })
                if (transfer) {
                    PickerField(stringResource(Res.string.stock_to_godown_required), godownNames[toGodownId].orEmpty(), { pick = "to" })
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        SelectableChip(stringResource(Res.string.stock_add_in), inward, { inward = true })
                        SelectableChip(stringResource(Res.string.stock_remove_out), !inward, { inward = false })
                    }
                }
                DateField(stringResource(Res.string.stock_date), date, { date = it })
                FormField(stringResource(Res.string.stock_quantity_required), qty, { qty = it }, keyboardType = KeyboardType.Decimal)
                if (!transfer && inward) {
                    FormField(
                        stringResource(Res.string.stock_unit_cost),
                        cost,
                        { cost = it },
                        keyboardType = KeyboardType.Decimal,
                        prefix = "₹",
                        supporting = item?.let { stringResource(Res.string.stock_unit_cost_supporting_with_price, Fmt.inr(it.purchasePrice)) } ?: stringResource(Res.string.stock_unit_cost_supporting),
                    )
                }
                if (item?.trackBatch == true) {
                    FormField(stringResource(Res.string.stock_batch_number_required), batch, { batch = it })
                    if (inward || transfer) DateField(stringResource(Res.string.stock_expiry_date), expiry, { expiry = it }, onClear = { expiry = null })
                }
                if (item?.trackSerial == true) {
                    FormField(
                        stringResource(Res.string.stock_serials_required),
                        serialText,
                        { serialText = it },
                        singleLine = false,
                        supporting = stringResource(Res.string.stock_serials_supporting, Inventory.splitSerials(serialText).size),
                    )
                }
                if (!transfer) {
                    SectionHeader(stringResource(Res.string.stock_reason_required))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        REASONS.forEach { r -> SelectableChip(r, reason == r, { reason = r; if (r == "Opening stock") inward = true }) }
                    }
                    FormField(stringResource(Res.string.stock_reason), reason, { reason = it }, supporting = stringResource(Res.string.stock_kept_in_audit_trail))
                } else {
                    FormField(stringResource(Res.string.stock_note), reason, { reason = it })
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Spacer(Modifier.height(Spacing.sm))
                PrimaryButton(if (transfer) stringResource(Res.string.stock_record_transfer) else stringResource(Res.string.stock_record_adjustment), { submit() }, Modifier.fillMaxWidth(), busy = busy, busyText = stringResource(Res.string.stock_saving))
                Spacer(Modifier.height(Spacing.xl))
            }
        }
    }
    when (pick) {
        "item" -> PickerSheet(
            title = stringResource(Res.string.stock_item),
            options = stockItems,
            label = { it.name },
            supporting = { listOfNotNull(it.sku, it.barcode).joinToString(" · ").ifEmpty { null } },
            selected = { it.id == selectedItemId },
            key = { it.id },
            searchable = true,
            emptyText = stringResource(Res.string.stock_no_items_track_stock),
            onSelect = { selectedItemId = it.id; pick = null },
            onDismiss = { pick = null },
        )
        "from", "to" -> PickerSheet(
            title = if (pick == "to") stringResource(Res.string.stock_to_godown) else stringResource(Res.string.stock_godown),
            options = godowns,
            label = { it.name },
            selected = { it.id == (if (pick == "to") toGodownId else godownId) },
            key = { it.id },
            onSelect = { g -> if (pick == "to") toGodownId = g.id else godownId = g.id; pick = null },
            onDismiss = { pick = null },
        )
    }
    AskToDiscard(dirty, leaving, onDone)
}

/** Whether a stock form holds input: [chosen] differs from what it [opened] with, or something was [typed]. */
internal fun hasStockInput(chosen: List<Any?>, opened: List<Any?>, typed: List<String>): Boolean =
    chosen != opened || typed.any { it.isNotBlank() }

/** Godowns (stock locations): add, rename and choose the default used by invoices. */
@Composable
fun GodownsScreen(container: AppContainer, session: Session, onBack: () -> Unit) {
    val firmId = session.firm.id
    val repos = container.repositories
    val scope = rememberCoroutineScope()
    val godowns by remember { repos.catalog.observeGodowns(firmId) }.collectAsState(initial = emptyList())
    var editing by remember { mutableStateOf<Godown?>(null) }
    var adding by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val canManage = app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.MANAGE_MASTERS)
    val canSettings = app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.SETTINGS)
    val errNameRequired = stringResource(Res.string.stock_err_name_required)
    val errGodownExists = stringResource(Res.string.stock_err_godown_exists)
    val errCouldNotSave = stringResource(Res.string.stock_could_not_record)

    Scaffold(
        topBar = {
            AppTopBar(stringResource(Res.string.stock_godowns_title), onBack = onBack) {
                if (canManage) IconButton(onClick = { adding = true; name = ""; error = null }) { Icon(Icons.Filled.Add, contentDescription = stringResource(Res.string.stock_add_godown)) }
            }
        },
    ) { padding ->
        CenteredContent(Modifier.padding(padding)) {
            LazyColumn {
                items(godowns, key = { it.id }) { g ->
                    val isDefault = g.id == session.settings.defaultGodownId
                    ListItem(
                        headlineContent = { Text(g.name) },
                        supportingContent = if (isDefault || canManage) {
                            { Text(if (isDefault) stringResource(Res.string.stock_godown_default_supporting) else stringResource(Res.string.stock_godown_tap_to_rename)) }
                        } else null,
                        trailingContent = {
                            if (!isDefault && canSettings) {
                                TextButton(onClick = {
                                    scope.launch { repos.firms.saveSettings(session.settings.copy(defaultGodownId = g.id)) }
                                }) { Text(stringResource(Res.string.stock_godown_make_default)) }
                            }
                        },
                        modifier = if (canManage) Modifier.clickable(onClickLabel = stringResource(Res.string.stock_godown_rename_label)) { editing = g; name = g.name; error = null } else Modifier,
                    )
                }
            }
        }
    }
    if (adding || editing != null) {
        val close = { adding = false; editing = null }
        var saving by remember { mutableStateOf(false) }
        val dirty = !saving && name != editing?.name.orEmpty()
        val leaving = remember { mutableStateOf<(() -> Unit)?>(null) }
        AlertDialog(
            onDismissRequest = { if (dirty) leaving.value = close else if (!saving) close() },
            title = { Text(if (adding) stringResource(Res.string.stock_new_godown) else stringResource(Res.string.stock_rename_godown)) },
            text = { FormField(stringResource(Res.string.stock_godown_name), name, { name = it; error = null }, error = error) },
            confirmButton = {
                TextButton(enabled = !saving, onClick = {
                    val n = name.trim()
                    if (n.isEmpty()) { error = errNameRequired; return@TextButton }
                    if (godowns.any { it.name.equals(n, true) && it.id != editing?.id }) { error = errGodownExists; return@TextButton }
                    val now = container.now()
                    val g = editing?.copy(name = n, updatedAt = now)
                        ?: Godown(id = container.newId(), firmId = firmId, name = n, createdAt = now, updatedAt = now)
                    saving = true
                    scope.launch {
                        runCatching { repos.catalog.saveGodown(g) }
                            .onSuccess { close() }
                            .onFailure { e -> error = e.message ?: errCouldNotSave; saving = false }
                    }
                }) { Text(stringResource(Res.string.stock_save)) }
            },
            dismissButton = { TextButton(enabled = !saving, onClick = close) { Text(stringResource(Res.string.stock_cancel)) } },
        )
        AskToDiscard(dirty, leaving, close)
    }
}
