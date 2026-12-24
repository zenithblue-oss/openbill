package app.openbill.ui.invoice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import app.openbill.core.domain.model.Voucher
import app.openbill.core.model.Money
import app.openbill.core.model.Rate
import app.openbill.core.tax.ChargeTaxBasis
import app.openbill.core.tax.TaxMode
import app.openbill.ui.components.AnimatedMoney
import app.openbill.ui.components.FormColumn
import app.openbill.ui.components.FormField
import app.openbill.ui.components.FullScreenEditor
import app.openbill.ui.components.PickerField
import app.openbill.ui.components.SectionHeader
import app.openbill.ui.components.SelectableChip
import app.openbill.ui.format.Fmt
import app.openbill.ui.format.Parse
import app.openbill.ui.UiText
import app.openbill.ui.items.GstRateSheet
import app.openbill.ui.theme.Spacing
import org.jetbrains.compose.resources.stringResource
import app.openbill.ui.res.Res
import app.openbill.ui.res.val_charge_basis_non_taxable
import app.openbill.ui.res.val_charge_basis_explicit_rate
import app.openbill.ui.res.val_charge_basis_principal_supply
import app.openbill.ui.res.val_charge_name_required
import app.openbill.ui.res.val_charge_amount_positive
import app.openbill.ui.res.chg_add_charge
import app.openbill.ui.res.chg_amount_includes_gst
import app.openbill.ui.res.chg_amount_includes_gst_supporting
import app.openbill.ui.res.chg_amount_required
import app.openbill.ui.res.chg_basis_explicit_rate_supporting
import app.openbill.ui.res.chg_basis_non_taxable_supporting
import app.openbill.ui.res.chg_basis_principal_supply_supporting
import app.openbill.ui.res.chg_done
import app.openbill.ui.res.chg_edit_charge
import app.openbill.ui.res.chg_gst_as_items
import app.openbill.ui.res.chg_gst_rate
import app.openbill.ui.res.chg_gst_rate_label
import app.openbill.ui.res.chg_incl
import app.openbill.ui.res.chg_name_required
import app.openbill.ui.res.chg_no_gst
import app.openbill.ui.res.chg_remove_charge
import app.openbill.ui.res.chg_section_title
import app.openbill.ui.res.chg_section_title_count
import app.openbill.ui.res.chg_tax
import app.openbill.ui.res.chg_tax_on_charge

/** The charge dialog's text inputs. */
data class ChargeForm(
    val key: String? = null,
    val name: String = "",
    val amount: String = "",
    val basis: ChargeTaxBasis = ChargeTaxBasis.PRINCIPAL_SUPPLY,
    val gstRate: Rate = Rate.ofPercent(18),
    val inclusive: Boolean = false,
)

object ChargeRules {
    val suggestions = listOf("Freight", "Packing", "Insurance", "Other")

    fun fromDraft(c: DraftCharge) = ChargeForm(c.key, c.name, c.amount.format(), c.basis, c.gstRate, c.inclusive)

    /** A new charge on a return starts as the next one of [invoice] that [state] lacks, so that it keeps the GST rate. */
    fun forReturn(invoice: Voucher, state: InvoiceEditorState): ChargeForm {
        // Without items there is no GST rate to follow.
        val alone = state.lines.isEmpty()
        val own = invoice.charges.sortedBy { it.sortOrder }.firstOrNull { c -> state.charges.none { it.name == c.name } }
            ?: return ChargeForm(basis = if (alone) ChargeTaxBasis.EXPLICIT_RATE else ChargeTaxBasis.PRINCIPAL_SUPPLY)
        val basis = when {
            own.taxBasis == ChargeTaxBasis.NON_TAXABLE -> ChargeTaxBasis.NON_TAXABLE
            own.portions.isNotEmpty() && !alone -> ChargeTaxBasis.PRINCIPAL_SUPPLY
            else -> ChargeTaxBasis.EXPLICIT_RATE
        }
        return ChargeForm(name = own.name, basis = basis, gstRate = own.taxRate, inclusive = own.taxMode == TaxMode.INCLUSIVE)
    }

    fun basisLabel(b: ChargeTaxBasis): UiText = when (b) {
        ChargeTaxBasis.NON_TAXABLE -> UiText(Res.string.val_charge_basis_non_taxable)
        ChargeTaxBasis.EXPLICIT_RATE -> UiText(Res.string.val_charge_basis_explicit_rate)
        ChargeTaxBasis.PRINCIPAL_SUPPLY -> UiText(Res.string.val_charge_basis_principal_supply)
    }

    fun validate(form: ChargeForm, newKey: () -> String): Pair<DraftCharge?, Map<String, UiText>> {
        val errors = mutableMapOf<String, UiText>()
        if (form.name.isBlank()) errors["name"] = UiText(Res.string.val_charge_name_required)
        val amount = Parse.money(form.amount)
        if (amount == null || amount.paise <= 0) errors["amount"] = UiText(Res.string.val_charge_amount_positive)
        if (errors.isNotEmpty()) return null to errors
        return DraftCharge(
            key = form.key ?: newKey(),
            name = form.name.trim(),
            amount = amount!!,
            basis = form.basis,
            gstRate = form.gstRate,
            inclusive = form.inclusive && form.basis != ChargeTaxBasis.NON_TAXABLE,
        ) to emptyMap()
    }
}

/** "Additional charges" section: one card per charge plus an add button. */
@Composable
fun ChargesSection(state: InvoiceEditorState, onAdd: () -> Unit, onEdit: (DraftCharge) -> Unit) {
    SectionHeader(if (state.charges.isEmpty()) stringResource(Res.string.chg_section_title) else stringResource(Res.string.chg_section_title_count, state.charges.size))
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        state.charges.forEachIndexed { index, c ->
            val result = state.summary?.chargeResults?.getOrNull(index)
            OutlinedCard(onClick = { onEdit(c) }, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(Spacing.md)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.Top) {
                        Text(c.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        AnimatedMoney(result?.result?.totalAmount, MaterialTheme.typography.titleSmall, currency = state.currency)
                    }
                    Text(
                        buildList {
                            add(Fmt.money(c.amount, state.currency))
                            add(
                                when (c.basis) {
                                    ChargeTaxBasis.NON_TAXABLE -> stringResource(Res.string.chg_no_gst)
                                    ChargeTaxBasis.EXPLICIT_RATE -> stringResource(Res.string.chg_gst_rate, Fmt.percent(c.gstRate))
                                    ChargeTaxBasis.PRINCIPAL_SUPPLY -> stringResource(Res.string.chg_gst_as_items)
                                } + if (c.inclusive && c.basis != ChargeTaxBasis.NON_TAXABLE) " " + stringResource(Res.string.chg_incl) else "",
                            )
                        }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        FilledTonalButton(onClick = onAdd) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.size(ButtonDefaults.IconSpacing))
            Text(stringResource(Res.string.chg_add_charge))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChargeEditor(
    form: ChargeForm?,
    slabs: List<Rate>,
    onSave: (ChargeForm) -> Map<String, UiText>,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
    currency: String? = null,
) {
    // While the editor animates out (form == null) it keeps showing the last edited values.
    val holder = remember { object { var last = ChargeForm() } }
    var edit by remember(form) { mutableStateOf(form ?: holder.last) }
    var errors by remember(form) { mutableStateOf(emptyMap<String, UiText>()) }
    var pickRate by remember { mutableStateOf(false) }
    var pickBasis by remember { mutableStateOf(false) }
    if (form != null) holder.last = edit
    val current = edit
    FullScreenEditor(
        visible = form != null,
        title = if (current.key == null) stringResource(Res.string.chg_add_charge) else stringResource(Res.string.chg_edit_charge),
        confirmLabel = stringResource(Res.string.chg_done),
        onConfirm = { errors = onSave(edit) },
        onClose = onDismiss,
    ) {
        FormColumn {
            FormField(stringResource(Res.string.chg_name_required), current.name, { edit = edit.copy(name = it) }, error = errors["name"]?.text())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                ChargeRules.suggestions.forEach { s ->
                    SelectableChip(s, current.name == s, { edit = edit.copy(name = s) })
                }
            }
            FormField(
                stringResource(Res.string.chg_amount_required),
                current.amount,
                { edit = edit.copy(amount = it) },
                error = errors["amount"]?.text(),
                keyboardType = KeyboardType.Decimal,
                prefix = if (currency == null) "₹" else "$currency ",
                imeAction = ImeAction.Done,
                onImeAction = { errors = onSave(edit) },
            )
            PickerField(stringResource(Res.string.chg_tax), ChargeRules.basisLabel(current.basis).text(), { pickBasis = true })
            if (current.basis == ChargeTaxBasis.EXPLICIT_RATE) {
                PickerField(stringResource(Res.string.chg_gst_rate_label), "${Fmt.percent(current.gstRate)}%", { pickRate = true })
            }
            if (current.basis != ChargeTaxBasis.NON_TAXABLE) {
                ListItem(
                    headlineContent = { Text(stringResource(Res.string.chg_amount_includes_gst)) },
                    supportingContent = { Text(stringResource(Res.string.chg_amount_includes_gst_supporting)) },
                    trailingContent = { Switch(checked = current.inclusive, onCheckedChange = null) },
                    colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    modifier = Modifier.toggleable(value = current.inclusive, role = Role.Switch) { edit = edit.copy(inclusive = it) },
                )
            }
            val key = current.key
            if (key != null) {
                TextButton(onClick = { onDelete(key) }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                    Text(stringResource(Res.string.chg_remove_charge))
                }
            }
            Spacer(Modifier.height(Spacing.lg))
        }
    }
    if (pickBasis) {
        val basisLabels = ChargeTaxBasis.entries.associateWith { ChargeRules.basisLabel(it).text() }
        val nonTaxableSupporting = stringResource(Res.string.chg_basis_non_taxable_supporting)
        val explicitRateSupporting = stringResource(Res.string.chg_basis_explicit_rate_supporting)
        val principalSupplySupporting = stringResource(Res.string.chg_basis_principal_supply_supporting)
        app.openbill.ui.components.PickerSheet(
            title = stringResource(Res.string.chg_tax_on_charge),
            options = ChargeTaxBasis.entries.toList(),
            label = { basisLabels[it].orEmpty() },
            supporting = {
                when (it) {
                    ChargeTaxBasis.NON_TAXABLE -> nonTaxableSupporting
                    ChargeTaxBasis.EXPLICIT_RATE -> explicitRateSupporting
                    ChargeTaxBasis.PRINCIPAL_SUPPLY -> principalSupplySupporting
                }
            },
            selected = { it == current.basis },
            searchable = false,
            onSelect = { edit = edit.copy(basis = it); pickBasis = false },
            onDismiss = { pickBasis = false },
        )
    }
    if (pickRate) {
        GstRateSheet(slabs, current.gstRate, { r -> edit = edit.copy(gstRate = r); pickRate = false }, { pickRate = false })
    }
}
