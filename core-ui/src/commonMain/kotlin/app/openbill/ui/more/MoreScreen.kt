package app.openbill.ui.more

import app.openbill.ui.labelRes
import app.openbill.ui.titleRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import app.openbill.ui.theme.AppIcons
import app.openbill.ui.theme.BrandLogo
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import app.openbill.core.domain.model.Access
import app.openbill.core.domain.model.Permission
import app.openbill.ui.AppContainer
import app.openbill.ui.Session
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.components.AppSnackbarHost
import app.openbill.ui.components.AskToDiscard
import app.openbill.ui.components.CenteredContent
import app.openbill.ui.components.CollapsingTopBar
import app.openbill.ui.components.LocalAppMessages
import app.openbill.ui.components.SectionHeader
import app.openbill.ui.components.pageGutter
import app.openbill.ui.format.Fmt
import app.openbill.ui.settings.KEY_SILENT_PRINT
import app.openbill.ui.settings.LanguageSetting
import app.openbill.ui.settings.ThemeMode
import app.openbill.ui.theme.Spacing
import app.openbill.ui.theme.platformSupportsDynamicColor
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import app.openbill.ui.res.Res
import app.openbill.ui.res.more_about
import app.openbill.ui.res.more_activity_log
import app.openbill.ui.res.more_add_another_business
import app.openbill.ui.res.more_adds_fictional_parties
import app.openbill.ui.res.more_allow_negative_stock
import app.openbill.ui.res.more_already_used
import app.openbill.ui.res.more_appearance
import app.openbill.ui.res.more_at_most_30_characters
import app.openbill.ui.res.more_baud_linux_serial
import app.openbill.ui.res.more_block_sales_over_credit_limit
import app.openbill.ui.res.more_business
import app.openbill.ui.res.more_cancel
import app.openbill.ui.res.more_change
import app.openbill.ui.res.more_connected_to
import app.openbill.ui.res.more_connected_waiting
import app.openbill.ui.res.more_could_not_save_fields
import app.openbill.ui.res.more_custom_item_fields
import app.openbill.ui.res.more_developer
import app.openbill.ui.res.more_disconnected_from
import app.openbill.ui.res.more_each_business_has_its_own
import app.openbill.ui.res.more_edit_business_details
import app.openbill.ui.res.more_extra_details_on_items
import app.openbill.ui.res.more_fast_counter_sales
import app.openbill.ui.res.more_fewer_animations
import app.openbill.ui.res.more_field_n
import app.openbill.ui.res.more_flag_batches_expiring
import app.openbill.ui.res.more_godowns
import app.openbill.ui.res.more_gstin_value
import app.openbill.ui.res.more_invoice_prefix
import app.openbill.ui.res.more_invoice_shows_warning_posting_allowed
import app.openbill.ui.res.more_invoice_templates
import app.openbill.ui.res.more_keep_several_devices_in_step
import app.openbill.ui.res.more_load_sample_data
import app.openbill.ui.res.more_loading_sample_data
import app.openbill.ui.res.more_lock_books_and_close_year
import app.openbill.ui.res.more_match_wallpaper_colors
import app.openbill.ui.res.more_modules
import app.openbill.ui.res.more_n_days
import app.openbill.ui.res.more_near_expiry_alert
import app.openbill.ui.res.more_needs_android_12_or_newer
import app.openbill.ui.res.more_needs_attention
import app.openbill.ui.res.more_not_gst_registered
import app.openbill.ui.res.more_notifications
import app.openbill.ui.res.more_off
import app.openbill.ui.res.more_offline_changes_wait
import app.openbill.ui.res.more_open_source_offline_first
import app.openbill.ui.res.more_openbill_version
import app.openbill.ui.res.more_opens_in_your_browser
import app.openbill.ui.res.more_owner
import app.openbill.ui.res.more_payment_reminder_message
import app.openbill.ui.res.more_pending_kept
import app.openbill.ui.res.more_placeholders_party_firm
import app.openbill.ui.res.more_port_default_linux_serial
import app.openbill.ui.res.more_pos_billing
import app.openbill.ui.res.more_posting_blocked_when_stock_zero
import app.openbill.ui.res.more_print_on_documents
import app.openbill.ui.res.more_print_options
import app.openbill.ui.res.more_print_without_dialog
import app.openbill.ui.res.more_print_without_dialog_supporting
import app.openbill.ui.res.more_printed_on_documents
import app.openbill.ui.res.more_privacy_policy
import app.openbill.ui.res.more_purchases
import app.openbill.ui.res.more_purchases_and_stock
import app.openbill.ui.res.more_reduce_motion
import app.openbill.ui.res.more_registers_pl_stock
import app.openbill.ui.res.more_reports
import app.openbill.ui.res.more_reports_and_compliance
import app.openbill.ui.res.more_require_reference_for_upi_card
import app.openbill.ui.res.more_reset_to_default
import app.openbill.ui.res.more_sale_past_credit_limit_blocked
import app.openbill.ui.res.more_sales_and_invoices
import app.openbill.ui.res.more_sales_can_post_when_stock_short
import app.openbill.ui.res.more_sample_data_failed
import app.openbill.ui.res.more_save
import app.openbill.ui.res.more_serial_printer_speed
import app.openbill.ui.res.more_short_tour_what_openbill_does
import app.openbill.ui.res.more_show_values_under_each_line
import app.openbill.ui.res.more_signed_in
import app.openbill.ui.res.more_signed_out_connect_again
import app.openbill.ui.res.more_staff_with_pin
import app.openbill.ui.res.more_stock
import app.openbill.ui.res.more_stock_locations
import app.openbill.ui.res.more_stock_summary_valuation
import app.openbill.ui.res.more_stop_changes_to_filed_periods
import app.openbill.ui.res.more_supplier_bills_and_purchase_returns
import app.openbill.ui.res.more_switch_to
import app.openbill.ui.res.more_switch_user
import app.openbill.ui.res.more_sync_server
import app.openbill.ui.res.more_text_sent_from_party_statement
import app.openbill.ui.res.more_theme
import app.openbill.ui.res.more_title
import app.openbill.ui.res.more_up_to_extra_details
import app.openbill.ui.res.more_upi_card_need_utr_or_approval
import app.openbill.ui.res.more_upi_card_references_optional
import app.openbill.ui.res.more_use_device_colors
import app.openbill.ui.res.more_users_and_roles
import app.openbill.ui.res.more_view_introduction
import app.openbill.ui.res.more_who_posted_cancelled_changed

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreScreen(
    container: AppContainer,
    session: Session,
    onEditBusiness: () -> Unit,
    onInvoiceTemplates: () -> Unit = {},
    onViewIntroduction: () -> Unit = {},
    onPurchases: () -> Unit = {},
    onStock: () -> Unit = {},
    onGodowns: () -> Unit = {},
    onReports: () -> Unit = {},
    onBooks: () -> Unit = {},
    onAudit: () -> Unit = {},
    onPos: () -> Unit = {},
    onUsers: () -> Unit = {},
    onSync: () -> Unit = {},
) {
    val can = { p: Permission -> Access.can(p) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val messages = LocalAppMessages.current
    val firm = session.firm
    val appearance by container.appearance.settings.collectAsState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val listColors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface)

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = { CollapsingTopBar(stringResource(Res.string.more_title), scrollBehavior) },
        snackbarHost = { AppSnackbarHost() },
    ) { padding ->
        CenteredContent(Modifier.padding(padding)) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = pageGutter)) {
                val users by remember { container.repositories.users.observeUsers() }.collectAsState(initial = emptyList())
                if (users.count { it.active } > 1) {
                    SectionHeader(stringResource(Res.string.more_signed_in))
                    val me = Access.current ?: users.firstOrNull { it.isOwner }
                    ListItem(
                        headlineContent = { Text(me?.name ?: stringResource(Res.string.more_owner)) },
                        supportingContent = { Text(stringResource(Access.role.labelRes())) },
                        trailingContent = { Text(stringResource(Res.string.more_switch_user), color = MaterialTheme.colorScheme.primary) },
                        colors = listColors,
                        modifier = Modifier.clickable(role = Role.Button, onClickLabel = stringResource(Res.string.more_switch_user)) { container.appLock.lockNow() },
                    )
                }
                SectionHeader(stringResource(Res.string.more_business))
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(Spacing.lg)) {
                        Text(firm.name, style = MaterialTheme.typography.titleMedium)
                        Text(firm.gstin?.let { stringResource(Res.string.more_gstin_value, it) } ?: stringResource(Res.string.more_not_gst_registered), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${firm.addressLine1}, ${firm.city}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(Fmt.stateName(firm.stateCode), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            stringResource(
                                Res.string.more_invoice_prefix,
                                session.settings.invoicePrefix,
                                session.financialYears.joinToString { Fmt.financialYearLabel(it.startDate.year) },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    HorizontalDivider()
                    if (can(Permission.SETTINGS)) {
                        ListItem(
                            headlineContent = { Text(stringResource(Res.string.more_edit_business_details)) },
                            leadingContent = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0f)),
                            modifier = Modifier.clickable(role = Role.Button, onClick = onEditBusiness),
                        )
                        HorizontalDivider()
                    }
                    val firms by remember { container.repositories.firms.observeFirms() }.collectAsState(initial = emptyList())
                    firms.filter { it.id != firm.id }.forEach { other ->
                        ListItem(
                            headlineContent = { Text(stringResource(Res.string.more_switch_to, other.name)) },
                            leadingContent = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0f)),
                            modifier = Modifier.clickable(role = Role.Button) { container.activeFirm.select(other.id) },
                        )
                    }
                    if (can(Permission.OWNER_CONTROLS)) ListItem(
                        headlineContent = { Text(stringResource(Res.string.more_add_another_business)) },
                        supportingContent = { Text(stringResource(Res.string.more_each_business_has_its_own)) },
                        leadingContent = { Icon(Icons.Outlined.Add, contentDescription = null) },
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0f)),
                        modifier = Modifier.clickable(role = Role.Button) { container.activeFirm.adding.value = true },
                    )
                }

                if (can(Permission.CREATE_VOUCHERS) || can(Permission.SETTINGS)) SectionHeader(stringResource(Res.string.more_sales_and_invoices))
                val modulesOff by container.modules.disabled(firm.id).collectAsState()
                if (can(Permission.CREATE_VOUCHERS) && app.openbill.ui.settings.Module.POS !in modulesOff) ListItem(
                    headlineContent = { Text(stringResource(Res.string.more_pos_billing)) },
                    supportingContent = { Text(stringResource(Res.string.more_fast_counter_sales)) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    colors = listColors,
                    modifier = Modifier.clickable(role = Role.Button, onClick = onPos),
                )
                val invoiceStyle by remember(firm.id) { container.invoiceStyles.style(firm.id) }.collectAsState()
                if (can(Permission.SETTINGS)) ListItem(
                    headlineContent = { Text(stringResource(Res.string.more_invoice_templates)) },
                    supportingContent = { Text(stringResource(Res.string.more_print_options, stringResource(invoiceStyle.template.titleRes()), invoiceStyle.template.paper.label)) },
                    leadingContent = { Icon(AppIcons.Invoice, contentDescription = null) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    colors = listColors,
                    modifier = Modifier.clickable(role = Role.Button, onClick = onInvoiceTemplates),
                )
                if (container.platform.supportsSilentPrint) {
                    val store = container.platform.settingsStore
                    var silent by remember { mutableStateOf(store.getString(KEY_SILENT_PRINT) == "true") }
                    app.openbill.ui.inventory.SwitchRow(
                        stringResource(Res.string.more_print_without_dialog),
                        stringResource(Res.string.more_print_without_dialog_supporting),
                        silent,
                        {
                            silent = it
                            store.putString(KEY_SILENT_PRINT, it.toString())
                        },
                    )
                    if (silent) SilentPrinterRow(container.platform)
                    if (container.platform.supportsThermalPrint) {
                        var baud by remember { mutableStateOf(store.getString(app.openbill.ui.settings.KEY_THERMAL_BAUD).orEmpty()) }
                        ListItem(
                            headlineContent = { Text(stringResource(Res.string.more_serial_printer_speed)) },
                            supportingContent = {
                                Text(
                                    if (baud.isEmpty()) {
                                        stringResource(Res.string.more_port_default_linux_serial)
                                    } else {
                                        stringResource(Res.string.more_baud_linux_serial, baud)
                                    },
                                )
                            },
                            colors = listColors,
                            modifier = Modifier.clickable(role = Role.Button, onClickLabel = stringResource(Res.string.more_change)) {
                                val choices = app.openbill.ui.settings.THERMAL_BAUD_CHOICES
                                baud = choices[(choices.indexOf(baud) + 1) % choices.size]
                                store.putString(app.openbill.ui.settings.KEY_THERMAL_BAUD, baud)
                            },
                        )
                    }
                }

                val compliance = listOfNotNull(
                    Triple(stringResource(Res.string.more_reports), stringResource(Res.string.more_registers_pl_stock), onReports).takeIf { can(Permission.VIEW_REPORTS) },
                    Triple(stringResource(Res.string.more_lock_books_and_close_year), stringResource(Res.string.more_stop_changes_to_filed_periods), onBooks).takeIf { can(Permission.SETTINGS) },
                    Triple(stringResource(Res.string.more_activity_log), stringResource(Res.string.more_who_posted_cancelled_changed), onAudit).takeIf { can(Permission.VIEW_ACTIVITY) },
                )
                if (compliance.isNotEmpty()) SectionHeader(stringResource(Res.string.more_reports_and_compliance))
                compliance.forEach { (title, sub, action) ->
                    ListItem(
                        headlineContent = { Text(title) },
                        supportingContent = { Text(sub) },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                        colors = listColors,
                        modifier = Modifier.clickable(role = Role.Button, onClick = action),
                    )
                }

                SectionHeader(stringResource(Res.string.more_purchases_and_stock))
                listOfNotNull(
                    Triple(stringResource(Res.string.more_purchases), stringResource(Res.string.more_supplier_bills_and_purchase_returns), onPurchases).takeIf { can(Permission.VIEW_PURCHASES) },
                    Triple(stringResource(Res.string.more_stock), stringResource(Res.string.more_stock_summary_valuation), onStock),
                    Triple(stringResource(Res.string.more_godowns), stringResource(Res.string.more_stock_locations), onGodowns),
                ).forEach { (title, sub, action) ->
                    ListItem(
                        headlineContent = { Text(title) },
                        supportingContent = { Text(sub) },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                        colors = listColors,
                        modifier = Modifier.clickable(role = Role.Button, onClick = action),
                    )
                }
                if (can(Permission.SETTINGS)) app.openbill.ui.inventory.SwitchRow(
                    stringResource(Res.string.more_allow_negative_stock),
                    if (session.settings.negativeStockAllowed) {
                        stringResource(Res.string.more_sales_can_post_when_stock_short)
                    } else {
                        stringResource(Res.string.more_posting_blocked_when_stock_zero)
                    },
                    session.settings.negativeStockAllowed,
                    { allow -> scope.launch { container.repositories.firms.saveSettings(session.settings.copy(negativeStockAllowed = allow)) } },
                )
                if (can(Permission.SETTINGS)) app.openbill.ui.inventory.SwitchRow(
                    stringResource(Res.string.more_require_reference_for_upi_card),
                    if (session.settings.requirePaymentReference) {
                        stringResource(Res.string.more_upi_card_need_utr_or_approval)
                    } else {
                        stringResource(Res.string.more_upi_card_references_optional)
                    },
                    session.settings.requirePaymentReference,
                    { on -> scope.launch { container.repositories.firms.saveSettings(session.settings.copy(requirePaymentReference = on)) } },
                )
                if (can(Permission.SETTINGS)) app.openbill.ui.inventory.SwitchRow(
                    stringResource(Res.string.more_block_sales_over_credit_limit),
                    if (session.settings.blockOverCreditLimit) {
                        stringResource(Res.string.more_sale_past_credit_limit_blocked)
                    } else {
                        stringResource(Res.string.more_invoice_shows_warning_posting_allowed)
                    },
                    session.settings.blockOverCreditLimit,
                    { on -> scope.launch { container.repositories.firms.saveSettings(session.settings.copy(blockOverCreditLimit = on)) } },
                )
                if (can(Permission.SETTINGS)) {
                    val days = session.settings.nearExpiryDays
                    ListItem(
                        headlineContent = { Text(stringResource(Res.string.more_near_expiry_alert)) },
                        supportingContent = {
                            Text(
                                if (days == 0) {
                                    stringResource(Res.string.more_off)
                                } else {
                                    stringResource(Res.string.more_flag_batches_expiring, days)
                                },
                            )
                        },
                        trailingContent = {
                            Text(
                                if (days == 0) {
                                    stringResource(Res.string.more_off)
                                } else {
                                    stringResource(Res.string.more_n_days, days)
                                },
                                style = MaterialTheme.typography.labelLarge,
                            )
                        },
                        colors = listColors,
                        modifier = Modifier.clickable(role = Role.Button, onClickLabel = stringResource(Res.string.more_change)) {
                            val choices = listOf(7, 15, 30, 60, 90, 0)
                            val next = choices[(choices.indexOf(days) + 1) % choices.size]
                            scope.launch { container.repositories.firms.saveSettings(session.settings.copy(nearExpiryDays = next)) }
                        },
                    )
                    var editFields by remember { mutableStateOf(false) }
                    val labels = session.settings.itemFieldLabels
                    ListItem(
                        headlineContent = { Text(stringResource(Res.string.more_custom_item_fields)) },
                        supportingContent = {
                            Text(
                                if (labels.isEmpty()) {
                                    stringResource(Res.string.more_extra_details_on_items)
                                } else {
                                    labels.joinToString(", ") + if (session.settings.printItemFields) " · " + stringResource(Res.string.more_printed_on_documents) else ""
                                },
                            )
                        },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                        colors = listColors,
                        modifier = Modifier.clickable(role = Role.Button) { editFields = true },
                    )
                    if (editFields) ItemFieldsDialog(container, session) { editFields = false }
                }

                SectionHeader(stringResource(Res.string.more_appearance))
                LanguageSetting(container, listColors)
                Text(stringResource(Res.string.more_theme), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = Spacing.xs))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    ThemeMode.entries.forEachIndexed { index, mode ->
                        SegmentedButton(
                            selected = appearance.themeMode == mode,
                            onClick = { container.appearance.setThemeMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index, ThemeMode.entries.size),
                            label = { Text(stringResource(mode.labelRes), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
                Spacer(Modifier.height(Spacing.sm))
                val dynamicSupported = platformSupportsDynamicColor
                ListItem(
                    headlineContent = { Text(stringResource(Res.string.more_use_device_colors)) },
                    supportingContent = {
                        Text(
                            if (dynamicSupported) {
                                stringResource(Res.string.more_match_wallpaper_colors)
                            } else {
                                stringResource(Res.string.more_needs_android_12_or_newer)
                            },
                        )
                    },
                    trailingContent = {
                        Switch(checked = appearance.useDeviceColors && dynamicSupported, onCheckedChange = null, enabled = dynamicSupported)
                    },
                    colors = listColors,
                    modifier = Modifier.toggleable(
                        value = appearance.useDeviceColors,
                        enabled = dynamicSupported,
                        role = Role.Switch,
                        onValueChange = { container.appearance.setUseDeviceColors(it) },
                    ),
                )

                ListItem(
                    headlineContent = { Text(stringResource(Res.string.more_reduce_motion)) },
                    supportingContent = { Text(stringResource(Res.string.more_fewer_animations)) },
                    trailingContent = { Switch(checked = appearance.reduceMotion, onCheckedChange = null) },
                    colors = listColors,
                    modifier = Modifier.toggleable(
                        value = appearance.reduceMotion,
                        role = Role.Switch,
                        onValueChange = { container.appearance.setReduceMotion(it) },
                    ),
                )

                SectionHeader(stringResource(Res.string.more_notifications))
                app.openbill.ui.notify.NotificationPreferences(container, listColors)

                if (can(Permission.SETTINGS)) {
                    SectionHeader(stringResource(Res.string.more_modules))
                    app.openbill.ui.settings.ModuleSwitches(container.modules, firm.id, listColors)
                }

                if (container.platform.isDebugBuild && can(Permission.SETTINGS)) {
                    SectionHeader(stringResource(Res.string.more_developer))
                    ListItem(
                        headlineContent = {
                            Text(
                                if (busy) {
                                    stringResource(Res.string.more_loading_sample_data)
                                } else {
                                    stringResource(Res.string.more_load_sample_data)
                                },
                            )
                        },
                        supportingContent = { Text(stringResource(Res.string.more_adds_fictional_parties)) },
                        leadingContent = { Icon(Icons.Outlined.Build, contentDescription = null) },
                        colors = listColors,
                        modifier = Modifier.clickable(enabled = !busy, role = Role.Button) {
                            busy = true
                            scope.launch {
                                // Finish the load even if the user leaves this tab meanwhile.
                                val result = runCatching { withContext(NonCancellable) { SampleData.load(container, session) } }
                                    .getOrElse { getString(Res.string.more_sample_data_failed, it.message.orEmpty()) }
                                busy = false
                                messages?.show(result)
                            }
                        },
                    )
                }

                if (can(Permission.SETTINGS)) ReminderTemplateItem(container, firm.id, listColors)
                if (can(Permission.EXPORT) || can(Permission.CREATE_VOUCHERS)) CsvSection(container, session, listColors)
                if (can(Permission.OWNER_CONTROLS)) app.openbill.ui.settings.AppLockItem(container, listColors)
                if (can(Permission.MANAGE_USERS)) ListItem(
                    headlineContent = { Text(stringResource(Res.string.more_users_and_roles)) },
                    supportingContent = { Text(stringResource(Res.string.more_staff_with_pin)) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    colors = listColors,
                    modifier = Modifier.clickable(role = Role.Button, onClick = onUsers),
                )
                if (can(Permission.OWNER_CONTROLS) && container.sync != null) {
                    val sync by container.sync.status.collectAsState()
                    ListItem(
                        headlineContent = { Text(stringResource(Res.string.more_sync_server)) },
                        supportingContent = {
                            Text(
                                when {
                                    sync.connection == null && sync.left != null -> stringResource(Res.string.more_disconnected_from, sync.left?.workspaceName.orEmpty()) + if (sync.pending > 0) ", " + stringResource(Res.string.more_pending_kept, sync.pending) else ""
                                    sync.connection == null -> stringResource(Res.string.more_keep_several_devices_in_step)
                                    sync.phase == app.openbill.core.sync.SyncStatus.Phase.OFFLINE -> stringResource(Res.string.more_offline_changes_wait)
                                    sync.signedOut != null -> stringResource(Res.string.more_signed_out_connect_again)
                                    sync.phase == app.openbill.core.sync.SyncStatus.Phase.ATTENTION -> stringResource(Res.string.more_needs_attention)
                                    sync.pending > 0 -> stringResource(Res.string.more_connected_waiting, sync.pending)
                                    else -> stringResource(Res.string.more_connected_to, sync.connection?.workspaceName.orEmpty())
                                },
                            )
                        },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                        colors = listColors,
                        modifier = Modifier.clickable(role = Role.Button, onClick = onSync),
                    )
                }
                if (can(Permission.BACKUP_RESTORE)) BackupSection(listColors, container)
                if (can(Permission.OWNER_CONTROLS)) DeleteFirmItem(firm.name, listColors, container.sync) {
                    // Files go only after the erase transaction commits, so a rollback never loses them.
                    container.repositories.firms.eraseFirm(firm.id).forEach { id ->
                        runCatching { container.platform.deleteAllAttachments(id) }
                        runCatching { container.platform.saveItemImage(id, null) }
                    }
                    app.openbill.ui.pdf.ImageKind.entries.forEach { runCatching { container.platform.saveFirmImage(firm.id, it, null) } }
                }

                SectionHeader(stringResource(Res.string.more_about))
                ListItem(
                    headlineContent = { Text(stringResource(Res.string.more_openbill_version, container.platform.appVersion)) },
                    supportingContent = {
                        Text(stringResource(Res.string.more_open_source_offline_first))
                    },
                    leadingContent = { Image(rememberVectorPainter(BrandLogo.Mark), contentDescription = null, modifier = Modifier.size(40.dp)) },
                    colors = listColors,
                )
                HelpItems(container, listColors)
                LicensesItem(container.platform.appVersion, listColors)
                app.openbill.ui.settings.UpdateItems(container, listColors)
                ListItem(
                    headlineContent = { Text(stringResource(Res.string.more_view_introduction)) },
                    supportingContent = { Text(stringResource(Res.string.more_short_tour_what_openbill_does)) },
                    leadingContent = { Icon(Icons.Outlined.PlayArrow, contentDescription = null) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    colors = listColors,
                    modifier = Modifier.clickable(role = Role.Button, onClick = onViewIntroduction),
                )
                val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
                ListItem(
                    headlineContent = { Text(stringResource(Res.string.more_privacy_policy)) },
                    supportingContent = { Text(stringResource(Res.string.more_opens_in_your_browser)) },
                    leadingContent = { Icon(Icons.Outlined.Info, contentDescription = null) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    colors = listColors,
                    modifier = Modifier.clickable(role = Role.Button) {
                        runCatching { uriHandler.openUri("https://zenithblue-oss.github.io/openbill/privacy.html") }
                    },
                )
                Spacer(Modifier.height(Spacing.xl))
            }
        }
    }
}

/** Owner/manager editor for the business's custom item field labels and whether they print. */
@Composable
private fun ItemFieldsDialog(container: AppContainer, session: Session, onDone: () -> Unit) {
    val max = app.openbill.core.domain.model.FirmSettings.MAX_ITEM_FIELDS
    val labels = remember { androidx.compose.runtime.mutableStateListOf(*Array(max) { session.settings.itemFieldLabels.getOrElse(it) { "" } }) }
    var print by remember { mutableStateOf(session.settings.printItemFields) }
    var busy by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val messages = LocalAppMessages.current
    val opened = remember { labels.toList() to print }
    val dirty = !busy && (labels.toList() to print) != opened
    val leaving = remember { mutableStateOf<(() -> Unit)?>(null) }
    val trimmed = labels.map { it.trim() }
    val errMaxChars = stringResource(Res.string.more_at_most_30_characters)
    val errAlreadyUsed = stringResource(Res.string.more_already_used)
    val couldNotSave = stringResource(Res.string.more_could_not_save_fields)
    val errors = trimmed.mapIndexed { i, l ->
        when {
            l.isEmpty() -> null
            l.length > 30 -> errMaxChars
            trimmed.subList(0, i).any { it.equals(l, ignoreCase = true) } -> errAlreadyUsed
            else -> null
        }
    }
    AlertDialog(
        onDismissRequest = { if (dirty) leaving.value = onDone else if (!busy) onDone() },
        title = { Text(stringResource(Res.string.more_custom_item_fields)) },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Text(stringResource(Res.string.more_up_to_extra_details, max), style = MaterialTheme.typography.bodySmall)
                labels.indices.forEach { i ->
                    app.openbill.ui.components.FormField(stringResource(Res.string.more_field_n, i + 1), labels[i], { labels[i] = it.replace("\t", "").replace("\n", "") }, Modifier.fillMaxWidth(), error = errors[i])
                }
                app.openbill.ui.inventory.SwitchRow(stringResource(Res.string.more_print_on_documents), stringResource(Res.string.more_show_values_under_each_line), print, { print = it })
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(enabled = !busy && errors.all { it == null }, onClick = {
                busy = true
                scope.launch {
                    runCatching {
                        container.repositories.firms.saveSettings(session.settings.copy(itemFieldLabels = trimmed.filter { it.isNotEmpty() }, printItemFields = print))
                    }.onSuccess { onDone() }.onFailure { messages?.show(it.message ?: couldNotSave) }
                    busy = false
                }
            }) { Text(stringResource(Res.string.more_save)) }
        },
        dismissButton = { androidx.compose.material3.TextButton(enabled = !busy, onClick = onDone) { Text(stringResource(Res.string.more_cancel)) } },
    )
    AskToDiscard(dirty, leaving, onDone)
}

@Composable
private fun ReminderTemplateItem(container: AppContainer, firmId: String, colors: androidx.compose.material3.ListItemColors) {
    val store = container.platform.settingsStore
    var editing by remember { mutableStateOf<String?>(null) }
    ListItem(
        headlineContent = { Text(stringResource(Res.string.more_payment_reminder_message)) },
        supportingContent = { Text(stringResource(Res.string.more_text_sent_from_party_statement)) },
        leadingContent = { Icon(Icons.Outlined.Edit, contentDescription = null) },
        colors = colors,
        modifier = Modifier.clickable(role = Role.Button) { editing = app.openbill.ui.money.Reminders.template(store, firmId) },
    )
    val text = editing ?: return
    val opened = remember { text }
    val dirty = text != opened
    val close = { editing = null }
    val leaving = remember { mutableStateOf<(() -> Unit)?>(null) }
    AlertDialog(
        onDismissRequest = { if (dirty) leaving.value = close else close() },
        title = { Text(stringResource(Res.string.more_payment_reminder_message)) },
        text = {
            Column {
                Text(stringResource(Res.string.more_placeholders_party_firm), style = MaterialTheme.typography.bodySmall)
                androidx.compose.material3.OutlinedTextField(text, { editing = it }, Modifier.fillMaxWidth(), minLines = 6)
                androidx.compose.material3.TextButton(onClick = { editing = app.openbill.ui.money.Reminders.DEFAULT_TEMPLATE }) { Text(stringResource(Res.string.more_reset_to_default)) }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                app.openbill.ui.money.Reminders.saveTemplate(store, firmId, text)
                editing = null
            }) { Text(stringResource(Res.string.more_save)) }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = close) { Text(stringResource(Res.string.more_cancel)) } },
    )
    AskToDiscard(dirty, leaving, close)
}
