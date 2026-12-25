package app.openbill.ui.items

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.openbill.core.domain.model.Access
import app.openbill.core.domain.model.Item
import app.openbill.core.domain.model.ItemCategory
import app.openbill.core.domain.model.Permission
import app.openbill.core.domain.usecase.BulkItemEdit
import app.openbill.core.domain.usecase.PriceChange
import app.openbill.core.model.Rate
import app.openbill.ui.AppContainer
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.components.AskToDiscard
import app.openbill.ui.components.FormField
import app.openbill.ui.components.LocalAppMessages
import app.openbill.ui.components.PickerField
import app.openbill.ui.components.PickerSheet
import app.openbill.ui.format.Fmt
import app.openbill.ui.theme.Spacing
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import app.openbill.ui.res.Res
import app.openbill.ui.res.bulk_add
import app.openbill.ui.res.bulk_apply_to_count
import app.openbill.ui.res.bulk_back
import app.openbill.ui.res.bulk_cancel
import app.openbill.ui.res.bulk_category
import app.openbill.ui.res.bulk_category_exists
import app.openbill.ui.res.bulk_check_changes
import app.openbill.ui.res.bulk_could_not_add
import app.openbill.ui.res.bulk_could_not_save
import app.openbill.ui.res.bulk_diff_category
import app.openbill.ui.res.bulk_diff_gst
import app.openbill.ui.res.bulk_diff_price
import app.openbill.ui.res.bulk_diff_unit
import app.openbill.ui.res.bulk_edit_items
import app.openbill.ui.res.bulk_eg_grocery
import app.openbill.ui.res.bulk_gst_rate
import app.openbill.ui.res.bulk_leave_field_hint
import app.openbill.ui.res.bulk_name
import app.openbill.ui.res.bulk_name_required
import app.openbill.ui.res.bulk_new_category
import app.openbill.ui.res.bulk_no_category
import app.openbill.ui.res.bulk_none
import app.openbill.ui.res.bulk_nothing_would_change
import app.openbill.ui.res.bulk_preview
import app.openbill.ui.res.bulk_price_error
import app.openbill.ui.res.bulk_reset_all_to_unchanged
import app.openbill.ui.res.bulk_sale_price
import app.openbill.ui.res.bulk_sale_price_supporting
import app.openbill.ui.res.bulk_saving
import app.openbill.ui.res.bulk_unchanged
import app.openbill.ui.res.bulk_unit
import app.openbill.ui.res.bulk_unit_change_warning
import app.openbill.ui.res.bulk_updated_items

/**
 * Category picker with "No category" first and, for users who may change masters, a New
 * button that adds one and picks it. [onPick] gets null for "No category".
 */
@Composable
fun ItemCategorySheet(container: AppContainer, firmId: String, selectedId: String?, onPick: (String?) -> Unit, onDismiss: () -> Unit) {
    val categories by remember(firmId) { container.repositories.catalog.observeCategories(firmId) }.collectAsState(initial = emptyList())
    var adding by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val noCategoryLabel = stringResource(Res.string.bulk_no_category)
    PickerSheet<ItemCategory?>(
        title = stringResource(Res.string.bulk_category),
        options = listOf<ItemCategory?>(null) + categories.filter { it.deletedAt == null }.sortedBy { it.name.lowercase() },
        label = { it?.name ?: noCategoryLabel },
        selected = { it?.id == selectedId },
        key = { it?.id ?: "none" },
        onSelect = { onPick(it?.id) },
        onDismiss = onDismiss,
        header = if (Access.can(Permission.MANAGE_MASTERS)) ({ TextButton(onClick = { adding = "" }) { Text(stringResource(Res.string.bulk_new_category)) } }) else null,
    )
    adding?.let { text ->
        var error by remember { mutableStateOf<String?>(null) }
        val nameRequired = stringResource(Res.string.bulk_name_required)
        val categoryExists = stringResource(Res.string.bulk_category_exists)
        val couldNotAdd = stringResource(Res.string.bulk_could_not_add)
        AlertDialog(
            onDismissRequest = { adding = null },
            title = { Text(stringResource(Res.string.bulk_new_category)) },
            text = { FormField(stringResource(Res.string.bulk_name), text, { adding = it.take(40); error = null }, error = error, placeholder = stringResource(Res.string.bulk_eg_grocery)) },
            confirmButton = {
                TextButton(onClick = {
                    val name = text.trim()
                    when {
                        name.isEmpty() -> error = nameRequired
                        categories.any { it.deletedAt == null && it.name.equals(name, true) } -> error = categoryExists
                        else -> scope.launch {
                            val now = container.now()
                            val c = ItemCategory(container.newId(), firmId, name, createdAt = now, updatedAt = now)
                            runCatching { container.repositories.catalog.saveCategory(c) }
                                .onSuccess { adding = null; onPick(c.id) }
                                .onFailure { error = it.message ?: couldNotAdd }
                        }
                    }
                }) { Text(stringResource(Res.string.bulk_add)) }
            },
            dismissButton = { TextButton(onClick = { adding = null }) { Text(stringResource(Res.string.bulk_cancel)) } },
        )
    }
}

private const val UNCHANGED = "\u0000unchanged"

/**
 * Bulk edit of the selected items: category, GST rate, unit and sale price (a new price or a
 * percentage). Shows each change before applying; all items are saved together or none.
 */
@Composable
fun BulkItemEditDialog(container: AppContainer, firmId: String, selected: List<Item>, slabs: List<Rate>, onDone: (applied: Boolean) -> Unit) {
    val categories by remember(firmId) { container.repositories.catalog.observeCategories(firmId) }.collectAsState(initial = emptyList())
    val units by remember(firmId) { container.repositories.catalog.observeUnits(firmId) }.collectAsState(initial = emptyList())
    var categoryId by remember { mutableStateOf<String?>(null) } // null = unchanged
    var rate by remember { mutableStateOf<Rate?>(null) }
    var unitId by remember { mutableStateOf<String?>(null) }
    var price by remember { mutableStateOf("") }
    var pick by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    val priceChange = PriceChange.parse(price)
    val priceError = if (price.isNotBlank() && priceChange == null) stringResource(Res.string.bulk_price_error) else null
    val edit = BulkItemEdit(categoryId, rate, unitId, priceChange)
    val dirty = !saving && (!edit.isEmpty || price.isNotBlank())
    val close = { onDone(false) }
    val leaving = remember { mutableStateOf<(() -> Unit)?>(null) }
    val changes = remember(edit, selected) { selected.mapNotNull { old -> edit.apply(old, container.now())?.let { old to it } } }
    val noneText = stringResource(Res.string.bulk_none)
    val catName = { id: String? -> if (id == null) noneText else categories.firstOrNull { it.id == id }?.name ?: "?" }
    val unitName = { id: String -> units.firstOrNull { it.id == id }?.symbol ?: "?" }
    val updatedMessage = pluralStringResource(Res.plurals.bulk_updated_items, changes.size, changes.size)
    val couldNotSave = stringResource(Res.string.bulk_could_not_save)
    AlertDialog(
        onDismissRequest = { if (dirty) leaving.value = close else if (!saving) close() },
        title = {
            Text(
                if (preview) pluralStringResource(Res.plurals.bulk_check_changes, changes.size, changes.size)
                else stringResource(Res.string.bulk_edit_items, selected.size),
            )
        },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                if (!preview) {
                    Text(stringResource(Res.string.bulk_leave_field_hint), style = MaterialTheme.typography.bodyMedium)
                    PickerField(stringResource(Res.string.bulk_category), when (categoryId) { null -> stringResource(Res.string.bulk_unchanged); BulkItemEdit.NO_CATEGORY -> stringResource(Res.string.bulk_no_category); else -> catName(categoryId) }, { pick = "category" })
                    PickerField(stringResource(Res.string.bulk_gst_rate), rate?.let { "${Fmt.percent(it)}%" } ?: stringResource(Res.string.bulk_unchanged), { pick = "rate" })
                    PickerField(stringResource(Res.string.bulk_unit), unitId?.let { id -> units.firstOrNull { it.id == id }?.let { "${it.name} (${it.symbol})" } } ?: stringResource(Res.string.bulk_unchanged), { pick = "unit" })
                    FormField(
                        stringResource(Res.string.bulk_sale_price), price, { price = it.take(12) }, error = priceError,
                        placeholder = stringResource(Res.string.bulk_unchanged), supporting = stringResource(Res.string.bulk_sale_price_supporting),
                    )
                    if (categoryId != null || rate != null || unitId != null) {
                        TextButton(onClick = { categoryId = null; rate = null; unitId = null; price = "" }) { Text(stringResource(Res.string.bulk_reset_all_to_unchanged)) }
                    }
                    if (unitId != null) Text(stringResource(Res.string.bulk_unit_change_warning), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                } else {
                    if (changes.isEmpty()) Text(stringResource(Res.string.bulk_nothing_would_change))
                    changes.forEach { (old, new) ->
                        val parts = buildList {
                            if (old.categoryId != new.categoryId) add(stringResource(Res.string.bulk_diff_category, catName(old.categoryId), catName(new.categoryId)))
                            if (old.taxRate != new.taxRate) add(stringResource(Res.string.bulk_diff_gst, Fmt.percent(old.taxRate), Fmt.percent(new.taxRate)))
                            if (old.unitId != new.unitId) add(stringResource(Res.string.bulk_diff_unit, unitName(old.unitId), unitName(new.unitId)))
                            if (old.salePrice != new.salePrice) add(stringResource(Res.string.bulk_diff_price, Fmt.inr(old.salePrice), Fmt.inr(new.salePrice)))
                        }
                        ListItem(
                            headlineContent = { Text(old.name) },
                            supportingContent = { Text(parts.joinToString("\n")) },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0f)),
                        )
                    }
                    failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            if (!preview) {
                TextButton(enabled = !edit.isEmpty && priceError == null, onClick = { preview = true }) { Text(stringResource(Res.string.bulk_preview)) }
            } else {
                TextButton(enabled = changes.isNotEmpty() && !saving, onClick = {
                    saving = true
                    failure = null
                    scope.launch {
                        runCatching { container.repositories.catalog.saveItems(changes.map { it.second }) }
                            .onSuccess { messages?.show(updatedMessage); onDone(true) }
                            .onFailure { failure = it.message ?: couldNotSave; saving = false }
                    }
                }) { Text(if (saving) stringResource(Res.string.bulk_saving) else stringResource(Res.string.bulk_apply_to_count, changes.size)) }
            }
        },
        dismissButton = {
            if (preview) TextButton(enabled = !saving, onClick = { preview = false }) { Text(stringResource(Res.string.bulk_back)) }
            else TextButton(onClick = close) { Text(stringResource(Res.string.bulk_cancel)) }
        },
    )
    AskToDiscard(dirty, leaving, close)
    when (pick) {
        // "Unchanged" marks nothing as selected; "No category" marks the none row.
        "category" -> ItemCategorySheet(container, firmId, when (categoryId) { null -> UNCHANGED; BulkItemEdit.NO_CATEGORY -> null; else -> categoryId }, { categoryId = it ?: BulkItemEdit.NO_CATEGORY; pick = null }, { pick = null })
        "rate" -> GstRateSheet(slabs, rate ?: Rate.ofPercent(18), { rate = it; pick = null }, { pick = null })
        "unit" -> UnitSheet(container, firmId, units, unitId, { unitId = it.id; pick = null }, { pick = null })
    }
}
