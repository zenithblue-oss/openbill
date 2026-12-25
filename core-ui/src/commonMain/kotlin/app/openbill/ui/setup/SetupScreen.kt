package app.openbill.ui.setup

import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import app.openbill.ui.theme.BrandLogo
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import app.openbill.core.tax.IndianState
import app.openbill.ui.AppContainer
import app.openbill.ui.components.CenteredContent
import app.openbill.ui.components.FormColumn
import app.openbill.ui.components.FormField
import app.openbill.ui.components.PickerField
import app.openbill.ui.components.PickerSheet
import app.openbill.ui.components.PrimaryButton
import app.openbill.ui.components.SectionHeader
import app.openbill.ui.components.pageGutter
import app.openbill.ui.format.Fmt
import app.openbill.ui.theme.Spacing
import app.openbill.ui.res.Res
import app.openbill.ui.res.setup_add_a_business
import app.openbill.ui.res.setup_address
import app.openbill.ui.res.setup_branding_optional
import app.openbill.ui.res.setup_business
import app.openbill.ui.res.setup_business_logo
import app.openbill.ui.res.setup_business_logo_hint
import app.openbill.ui.res.setup_business_name
import app.openbill.ui.res.setup_cancel
import app.openbill.ui.res.setup_choose_a_state
import app.openbill.ui.res.setup_choose_state
import app.openbill.ui.res.setup_city
import app.openbill.ui.res.setup_financial_year
import app.openbill.ui.res.setup_financial_year_with_months
import app.openbill.ui.res.setup_fy_date_range
import app.openbill.ui.res.setup_gstin_optional
import app.openbill.ui.res.setup_intro
import app.openbill.ui.res.setup_invoice_number_prefix
import app.openbill.ui.res.setup_invoices_numbered_on
import app.openbill.ui.res.setup_next_invoice_number
import app.openbill.ui.res.setup_invoicing
import app.openbill.ui.res.setup_leave_blank_gst
import app.openbill.ui.res.setup_openbill_logo
import app.openbill.ui.res.setup_phone
import app.openbill.ui.res.setup_pin_code
import app.openbill.ui.res.setup_set_up_your_business
import app.openbill.ui.res.setup_setting_up
import app.openbill.ui.res.setup_signature
import app.openbill.ui.res.setup_signature_hint
import app.openbill.ui.res.setup_start_billing
import app.openbill.ui.res.setup_state
import app.openbill.ui.res.setup_state_code_supporting
import app.openbill.ui.res.setup_sync_connect_device
import org.jetbrains.compose.resources.stringResource
import app.openbill.core.domain.model.VoucherNumbering

/** Searchable state / union territory picker. */
@Composable
fun StatePickerSheet(selected: String?, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val stateCodeSupporting = stringResource(Res.string.setup_state_code_supporting)
    PickerSheet(
        title = stringResource(Res.string.setup_choose_state),
        options = IndianState.entries.toList(),
        label = { it.displayName },
        supporting = { stateCodeSupporting.replace("%1\$s", it.code) },
        selected = { it.code == selected },
        key = { it.code },
        searchable = true,
        onSelect = { onPick(it.code) },
        onDismiss = onDismiss,
    )
}

/**
 * Business details fields shared by first-run setup and More > Edit business details.
 * [showFinancialYear] is false when editing, because the first year cannot change afterwards.
 */
@Composable
fun BusinessFields(
    form: SetupForm,
    edit: ((SetupForm) -> SetupForm) -> Unit,
    onPickState: () -> Unit,
    onPickYear: (() -> Unit)?,
    stateLockedReason: String? = null,
    /** Editing: the number the next invoice gets, or null while it is not known. */
    nextNumber: String? = null,
) {
    // A new business starts at 1; an existing one's counter goes on.
    val preview = nextNumber ?: if (onPickYear == null) null else runCatching { VoucherNumbering.format(form.invoicePrefix.trim().ifBlank { "INV" }, 1L, 4) }.getOrNull()
    SectionHeader(stringResource(Res.string.setup_business))
    FormField(stringResource(Res.string.setup_business_name), form.name, { v -> edit { it.copy(name = v) } }, error = form.errors["name"]?.text(), capitalization = KeyboardCapitalization.Words)
    FormField(
        stringResource(Res.string.setup_gstin_optional),
        form.gstin,
        { v -> edit { it.copy(gstin = v.uppercase()) } },
        error = form.errors["gstin"]?.text(),
        capitalization = KeyboardCapitalization.Characters,
        supporting = stringResource(Res.string.setup_leave_blank_gst),
    )
    PickerField(
        stringResource(Res.string.setup_state),
        form.stateCode?.let { Fmt.stateName(it) } ?: "",
        if (stateLockedReason == null) onPickState else ({}),
        error = form.errors["state"]?.text(),
        supporting = stateLockedReason,
        placeholder = stringResource(Res.string.setup_choose_a_state),
        trailingIcon = if (stateLockedReason == null) Icons.Filled.ArrowDropDown else null,
    )
    FormField(stringResource(Res.string.setup_address), form.addressLine1, { v -> edit { it.copy(addressLine1 = v) } }, error = form.errors["address"]?.text())
    FormField(stringResource(Res.string.setup_city), form.city, { v -> edit { it.copy(city = v) } }, error = form.errors["city"]?.text(), capitalization = KeyboardCapitalization.Words)
    FormField(stringResource(Res.string.setup_pin_code), form.pincode, { v -> edit { it.copy(pincode = v.filter(Char::isDigit).take(6)) } }, keyboardType = KeyboardType.Number)
    FormField(stringResource(Res.string.setup_phone), form.phone, { v -> edit { it.copy(phone = v) } }, error = form.errors["phone"]?.text(), keyboardType = KeyboardType.Phone)

    SectionHeader(stringResource(Res.string.setup_invoicing))
    FormField(
        stringResource(Res.string.setup_invoice_number_prefix),
        form.invoicePrefix,
        { v -> edit { it.copy(invoicePrefix = v.uppercase()) } },
        error = form.errors["prefix"]?.text(),
        capitalization = KeyboardCapitalization.Characters,
        supporting = if (preview != null) stringResource(Res.string.setup_next_invoice_number, preview) else stringResource(Res.string.setup_invoices_numbered_on, form.invoicePrefix.ifBlank { "INV" }),
        imeAction = ImeAction.Done,
    )
    if (onPickYear != null) {
        PickerField(stringResource(Res.string.setup_financial_year), stringResource(Res.string.setup_financial_year_with_months, Fmt.financialYearLabel(form.fyStartYear)), onPickYear)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(container: AppContainer, onCancel: (() -> Unit)? = null) {
    val scope = rememberCoroutineScope()
    val model = remember { FirmSetupModel(container, scope) }
    val form by model.state.collectAsState()
    val logo by model.logo.collectAsState()
    val signature by model.signature.collectAsState()
    var pickState by remember { mutableStateOf(false) }
    var pickYear by remember { mutableStateOf(false) }
    val currentFy = remember { FirmSetupRules.fyStartYearFor(container.today()) }
    val scroll = rememberScrollState()
    LaunchedEffect(form.rejectedSubmits) { if (form.rejectedSubmits > 0) scroll.animateScrollTo(0) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(if (onCancel == null) stringResource(Res.string.setup_set_up_your_business) else stringResource(Res.string.setup_add_a_business)) },
                navigationIcon = { onCancel?.let { TextButton(onClick = it) { Text(stringResource(Res.string.setup_cancel)) } } },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        CenteredContent(Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) {
            FormColumn(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = pageGutter)) {
                Image(rememberVectorPainter(BrandLogo.Mark), contentDescription = stringResource(Res.string.setup_openbill_logo), modifier = Modifier.size(56.dp))
                Text(
                    stringResource(Res.string.setup_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                BusinessFields(form, model::edit, onPickState = { pickState = true }, onPickYear = { pickYear = true })
                SectionHeader(stringResource(Res.string.setup_branding_optional))
                PendingFirmImagePicker(container, logo, { v -> model.logo.value = v }, stringResource(Res.string.setup_business_logo), stringResource(Res.string.setup_business_logo_hint), crop = true)
                PendingFirmImagePicker(container, signature, { v -> model.signature.value = v }, stringResource(Res.string.setup_signature), stringResource(Res.string.setup_signature_hint), crop = true)
                form.failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Spacer(Modifier.height(Spacing.sm))
                PrimaryButton(stringResource(Res.string.setup_start_billing), model::save, Modifier.fillMaxWidth(), busy = form.saving, busyText = stringResource(Res.string.setup_setting_up))
                // First run only: a new device of a business that already syncs through a server joins it instead of starting empty.
                val sync = container.sync
                if (onCancel == null && sync != null) {
                    var connecting by remember { mutableStateOf(container.pendingPairing.value != null) }
                    var joined by remember { mutableStateOf<String?>(null) }
                    joined?.let { app.openbill.ui.sync.JoinedDialog(sync, it) }
                    TextButton(onClick = { connecting = !connecting }) { Text(stringResource(Res.string.setup_sync_connect_device)) }
                    if (connecting) app.openbill.ui.sync.ConnectForm(container, sync) { joined = it }
                }
                Spacer(Modifier.height(Spacing.xl))
            }
        }
    }

    if (pickState) {
        StatePickerSheet(form.stateCode, onPick = { code -> model.edit { it.copy(stateCode = code) }; pickState = false }, onDismiss = { pickState = false })
    }
    if (pickYear) {
        val fySupporting = mapOf(
            currentFy to stringResource(Res.string.setup_fy_date_range, currentFy, currentFy + 1),
            currentFy - 1 to stringResource(Res.string.setup_fy_date_range, currentFy - 1, currentFy),
        )
        PickerSheet(
            title = stringResource(Res.string.setup_financial_year),
            options = listOf(currentFy, currentFy - 1),
            label = { Fmt.financialYearLabel(it) },
            supporting = { fySupporting[it].orEmpty() },
            selected = { it == form.fyStartYear },
            searchable = false,
            onSelect = { y -> model.edit { it.copy(fyStartYear = y) }; pickYear = false },
            onDismiss = { pickYear = false },
        )
    }
}
