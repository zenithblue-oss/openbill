package app.openbill.ui.invoice

import app.openbill.ui.labelRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import app.openbill.core.domain.model.DocumentField
import app.openbill.core.domain.model.ExportDetails
import app.openbill.core.domain.model.ExportType
import app.openbill.core.domain.model.Party
import app.openbill.core.domain.model.TransportDetails
import app.openbill.core.domain.model.Voucher
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.model.Quantity
import app.openbill.core.tax.Gstin
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.components.DateField
import app.openbill.ui.components.FormField
import app.openbill.ui.components.LocalWidthClass
import app.openbill.ui.components.PickerField
import app.openbill.ui.components.PickerSheet
import app.openbill.ui.components.SectionHeader
import app.openbill.ui.components.SelectableChip
import app.openbill.ui.format.Fmt
import app.openbill.ui.format.Parse
import app.openbill.ui.nav.WidthClass
import app.openbill.ui.settings.SettingsStore
import app.openbill.ui.theme.Spacing
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import org.jetbrains.compose.resources.stringResource
import app.openbill.ui.res.Res
import app.openbill.ui.res.misc_gstr1_due_warning
import app.openbill.ui.UiText
import app.openbill.ui.res.docf_add
import app.openbill.ui.res.docf_add_a_field
import app.openbill.ui.res.docf_add_your_own_field
import app.openbill.ui.res.docf_cancel
import app.openbill.ui.res.docf_currency_blank_rupees
import app.openbill.ui.res.docf_currency_manager_only
import app.openbill.ui.res.docf_currency_note
import app.openbill.ui.res.docf_custom_label_hint
import app.openbill.ui.res.docf_distance
import app.openbill.ui.res.docf_document_details
import app.openbill.ui.res.docf_ecommerce_operator_gstin
import app.openbill.ui.res.docf_ecommerce_supporting
import app.openbill.ui.res.docf_eway_bill_no
import app.openbill.ui.res.docf_eway_bill_supporting
import app.openbill.ui.res.docf_exchange_rate
import app.openbill.ui.res.docf_exchange_rate_supporting
import app.openbill.ui.res.docf_export_igst_charged
import app.openbill.ui.res.docf_export_or_sez_supply
import app.openbill.ui.res.docf_export_regular_supply
import app.openbill.ui.res.docf_export_zero_rated
import app.openbill.ui.res.docf_field_already_exists
import app.openbill.ui.res.docf_gstr1_b2b
import app.openbill.ui.res.docf_gstr1_exports
import app.openbill.ui.res.docf_invoice_currency
import app.openbill.ui.res.docf_label
import app.openbill.ui.res.docf_label_placeholder
import app.openbill.ui.res.docf_lr_doc_date
import app.openbill.ui.res.docf_lr_doc_no
import app.openbill.ui.res.docf_lut_reference
import app.openbill.ui.res.docf_other_details
import app.openbill.ui.res.docf_other_details_sub
import app.openbill.ui.res.docf_po_date
import app.openbill.ui.res.docf_po_no
import app.openbill.ui.res.docf_port_code
import app.openbill.ui.res.docf_rates_in_currency
import app.openbill.ui.res.docf_remove_field
import app.openbill.ui.res.docf_reverse_charge
import app.openbill.ui.res.docf_reverse_charge_purchase_sub
import app.openbill.ui.res.docf_reverse_charge_sale_sub
import app.openbill.ui.res.docf_shipping_bill_date
import app.openbill.ui.res.docf_shipping_bill_no
import app.openbill.ui.res.docf_transport_details
import app.openbill.ui.res.docf_transport_details_sub
import app.openbill.ui.res.docf_transporter_id_gstin
import app.openbill.ui.res.docf_transporter_name
import app.openbill.ui.res.docf_unit_km
import app.openbill.ui.res.docf_vehicle_no

// DocFieldsForm and DocFieldRules live in core-printing (DocFields.kt), shared with the CLI.

/** Custom header labels remembered per firm on this device (the values live on each document). */
object CustomFieldLabels {
    private fun key(firmId: String) = "docFieldLabels.$firmId"
    fun load(store: SettingsStore, firmId: String): List<String> =
        store.getString(key(firmId)).orEmpty().split('\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    fun save(store: SettingsStore, firmId: String, labels: List<String>) = store.putString(key(firmId), labels.distinct().joinToString("\n"))
}

/** GSTR-1 of a month is due on the 11th of the next month. */
object FilingPeriod {
    fun gstr1DueDate(date: LocalDate): LocalDate = LocalDate(date.year, date.month, 1).plus(DatePeriod(months = 1, days = 10))

    /** A warning when an outward document dated [date] falls in a period whose GSTR-1 is already due, else null. */
    fun warning(type: VoucherType, date: LocalDate, today: LocalDate): UiText? {
        if (type != VoucherType.SALE && type != VoucherType.CREDIT_NOTE) return null
        val due = gstr1DueDate(date)
        if (today <= due) return null
        return UiText(Res.string.misc_gstr1_due_warning, Fmt.date(date), Fmt.date(due))
    }
}

/** Reverse charge, export/SEZ, transport, e-commerce operator, PO, e-way bill and custom fields. */
@Composable
fun DocumentFieldsSection(
    type: VoucherType,
    form: DocFieldsForm,
    errors: Map<String, String>,
    onChange: (DocFieldsForm) -> Unit,
    onLabelsChange: (List<String>) -> Unit,
) {
    val wide = LocalWidthClass.current != WidthClass.COMPACT
    var pickExport by remember { mutableStateOf(false) }
    var addLabel by remember { mutableStateOf<String?>(null) }
    val hasTransport = DocFieldRules.transport(form) != null
    var transportOpen by rememberSaveable { mutableStateOf(hasTransport) }
    val hasOther = form.poNumber.isNotBlank() || form.poDate != null || form.ewayBillNumber.isNotBlank() || form.ecommerceGstin.isNotBlank() || form.custom.isNotEmpty()
    var otherOpen by rememberSaveable { mutableStateOf(hasOther) }

    @Composable
    fun pair(a: @Composable (Modifier) -> Unit, b: @Composable (Modifier) -> Unit) {
        if (wide) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) { a(Modifier.weight(1f)); b(Modifier.weight(1f)) }
        } else {
            a(Modifier); b(Modifier)
        }
    }

    @Composable
    fun toggle(title: String, subtitle: String, checked: Boolean, onToggle: (Boolean) -> Unit) = ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onToggle),
    )

    SectionHeader(stringResource(Res.string.docf_document_details))
    if (DocFieldRules.supportsReverseCharge(type)) {
        toggle(
            stringResource(Res.string.docf_reverse_charge),
            if (type == VoucherType.PURCHASE || type == VoucherType.DEBIT_NOTE) stringResource(Res.string.docf_reverse_charge_purchase_sub)
            else stringResource(Res.string.docf_reverse_charge_sale_sub),
            form.reverseCharge,
        ) { onChange(form.copy(reverseCharge = it)) }
        errors["reverseCharge"]?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
    if (DocFieldRules.supportsExport(type)) {
        PickerField(
            stringResource(Res.string.docf_export_or_sez_supply),
            form.exportType?.let { stringResource(it.labelRes()) } ?: stringResource(Res.string.docf_export_regular_supply),
            { pickExport = true },
            error = errors["export"],
            supporting = form.exportType?.let { if (it.withTax) stringResource(Res.string.docf_export_igst_charged) else stringResource(Res.string.docf_export_zero_rated) },
        )
        if (form.exportType != null) {
            pair(
                { m -> FormField(stringResource(Res.string.docf_shipping_bill_no), form.shippingBillNumber, { onChange(form.copy(shippingBillNumber = it)) }, m, capitalization = KeyboardCapitalization.Characters) },
                { m -> DateField(stringResource(Res.string.docf_shipping_bill_date), form.shippingBillDate, { onChange(form.copy(shippingBillDate = it)) }, m, onClear = { onChange(form.copy(shippingBillDate = null)) }) },
            )
            pair(
                { m -> FormField(stringResource(Res.string.docf_port_code), form.portCode, { onChange(form.copy(portCode = it.take(6))) }, m, error = errors["port"], capitalization = KeyboardCapitalization.Characters, placeholder = "INBOM1") },
                { m -> FormField(stringResource(Res.string.docf_lut_reference), form.lutReference, { onChange(form.copy(lutReference = it)) }, m, capitalization = KeyboardCapitalization.Characters) },
            )
            val code = form.currency.trim().uppercase()
            // The exchange rate is a price: without price rights the currency and rate stay as set
            // by a manager (on this draft or its order); the repository enforces the same.
            val canSetRate = app.openbill.core.domain.model.Access.can(app.openbill.core.domain.model.Permission.MANAGE_MASTERS)
            pair(
                { m ->
                    FormField(
                        stringResource(Res.string.docf_invoice_currency), form.currency, { onChange(form.copy(currency = it.filter(Char::isLetter).take(3).uppercase())) }, m,
                        error = errors["currency"], capitalization = KeyboardCapitalization.Characters, placeholder = "INR",
                        supporting = when {
                            !canSetRate -> stringResource(Res.string.docf_currency_manager_only)
                            code.isEmpty() -> stringResource(Res.string.docf_currency_blank_rupees)
                            else -> stringResource(Res.string.docf_rates_in_currency, code)
                        },
                        readOnly = !canSetRate,
                    )
                },
                { m ->
                    if (code.isNotEmpty()) {
                        FormField(
                            stringResource(Res.string.docf_exchange_rate, code), form.exchangeRate, { onChange(form.copy(exchangeRate = it)) }, m,
                            error = errors["exchangeRate"], keyboardType = KeyboardType.Decimal, prefix = "₹",
                            supporting = stringResource(Res.string.docf_exchange_rate_supporting),
                            readOnly = !canSetRate,
                        )
                    }
                },
            )
            // Free-text currency notes from before foreign-currency invoices stay editable.
            if (form.currencyNote.isNotEmpty()) FormField(stringResource(Res.string.docf_currency_note), form.currencyNote, { onChange(form.copy(currencyNote = it)) })
        }
    }
    toggle(stringResource(Res.string.docf_transport_details), stringResource(Res.string.docf_transport_details_sub), transportOpen || hasTransport) { transportOpen = it }
    if (transportOpen || hasTransport) {
        pair(
            { m -> FormField(stringResource(Res.string.docf_transporter_name), form.transporterName, { onChange(form.copy(transporterName = it)) }, m) },
            { m -> FormField(stringResource(Res.string.docf_transporter_id_gstin), form.transporterId, { onChange(form.copy(transporterId = it.take(15))) }, m, error = errors["transporterId"], capitalization = KeyboardCapitalization.Characters) },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            DocFieldRules.MODES.forEach { mode ->
                SelectableChip(mode, form.transportMode == mode, { onChange(form.copy(transportMode = if (form.transportMode == mode) "" else mode)) })
            }
        }
        pair(
            { m -> FormField(stringResource(Res.string.docf_vehicle_no), form.vehicleNumber, { onChange(form.copy(vehicleNumber = it.take(15))) }, m, error = errors["vehicle"], capitalization = KeyboardCapitalization.Characters, placeholder = "MH12AB1234") },
            { m -> FormField(stringResource(Res.string.docf_distance), form.distance, { onChange(form.copy(distance = it.filter(Char::isDigit).take(4))) }, m, error = errors["distance"], keyboardType = KeyboardType.Number, suffix = stringResource(Res.string.docf_unit_km)) },
        )
        pair(
            { m -> FormField(stringResource(Res.string.docf_lr_doc_no), form.lrNumber, { onChange(form.copy(lrNumber = it)) }, m) },
            { m -> DateField(stringResource(Res.string.docf_lr_doc_date), form.lrDate, { onChange(form.copy(lrDate = it)) }, m, onClear = { onChange(form.copy(lrDate = null)) }) },
        )
    }
    toggle(stringResource(Res.string.docf_other_details), stringResource(Res.string.docf_other_details_sub), otherOpen || hasOther) { otherOpen = it }
    if (otherOpen || hasOther) {
        pair(
            { m -> FormField(stringResource(Res.string.docf_po_no), form.poNumber, { onChange(form.copy(poNumber = it)) }, m) },
            { m -> DateField(stringResource(Res.string.docf_po_date), form.poDate, { onChange(form.copy(poDate = it)) }, m, onClear = { onChange(form.copy(poDate = null)) }) },
        )
        FormField(stringResource(Res.string.docf_eway_bill_no), form.ewayBillNumber, { onChange(form.copy(ewayBillNumber = it.filter { c -> c.isDigit() || c == ' ' }.take(14))) }, error = errors["eway"], keyboardType = KeyboardType.Number, supporting = stringResource(Res.string.docf_eway_bill_supporting))
        if (DocFieldRules.supportsEcommerce(type)) {
            FormField(stringResource(Res.string.docf_ecommerce_operator_gstin), form.ecommerceGstin, { onChange(form.copy(ecommerceGstin = it.take(15))) }, error = errors["eco"], capitalization = KeyboardCapitalization.Characters, supporting = stringResource(Res.string.docf_ecommerce_supporting))
        }
        form.custom.forEachIndexed { i, (label, value) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                FormField(label, value, { v -> onChange(form.copy(custom = form.custom.toMutableList().also { it[i] = label to v })) }, Modifier.weight(1f))
                IconButton(onClick = {
                    val next = form.custom.filterIndexed { j, _ -> j != i }
                    onChange(form.copy(custom = next))
                    onLabelsChange(next.map { it.first })
                }) { Icon(Icons.Filled.Close, contentDescription = stringResource(Res.string.docf_remove_field, label)) }
            }
        }
        TextButton(onClick = { addLabel = "" }) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Text(stringResource(Res.string.docf_add_your_own_field))
        }
    }

    if (pickExport) {
        val exportDefaultLabel = stringResource(Res.string.docf_export_regular_supply)
        val exportLabels = ExportType.entries.associateWith { stringResource(it.labelRes()) }
        val exportSupporting = ExportType.entries.associateWith {
            if (it.sez) stringResource(Res.string.docf_gstr1_b2b, it.code)
            else stringResource(Res.string.docf_gstr1_exports, it.code)
        }
        PickerSheet(
            title = stringResource(Res.string.docf_export_or_sez_supply),
            options = listOf<ExportType?>(null) + ExportType.entries,
            label = { it?.let { exportLabels[it] } ?: exportDefaultLabel },
            supporting = { it?.let { exportSupporting[it] } },
            selected = { it == form.exportType },
            key = { it?.code ?: "none" },
            onSelect = { onChange(form.copy(exportType = it)); pickExport = false },
            onDismiss = { pickExport = false },
        )
    }
    addLabel?.let { text ->
        val clash = form.custom.any { it.first.equals(text.trim(), ignoreCase = true) }
        AlertDialog(
            onDismissRequest = { addLabel = null },
            title = { Text(stringResource(Res.string.docf_add_a_field)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text(stringResource(Res.string.docf_custom_label_hint))
                    FormField(stringResource(Res.string.docf_label), text, { addLabel = it.take(30) }, error = if (clash) stringResource(Res.string.docf_field_already_exists) else null, placeholder = stringResource(Res.string.docf_label_placeholder))
                }
            },
            confirmButton = {
                TextButton(enabled = text.isNotBlank() && !clash, onClick = {
                    val next = form.custom + (DocFieldRules.clean(text, 30) to "")
                    onChange(form.copy(custom = next))
                    onLabelsChange(next.map { it.first })
                    addLabel = null
                }) { Text(stringResource(Res.string.docf_add)) }
            },
            dismissButton = { TextButton(onClick = { addLabel = null }) { Text(stringResource(Res.string.docf_cancel)) } },
        )
    }
}
