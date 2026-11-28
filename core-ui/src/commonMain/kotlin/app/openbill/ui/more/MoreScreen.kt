package app.openbill.ui.more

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
import app.openbill.ui.components.AppSnackbarHost
import app.openbill.ui.components.CenteredContent
import app.openbill.ui.components.CollapsingTopBar
import app.openbill.ui.components.LocalAppMessages
import app.openbill.ui.components.SectionHeader
import app.openbill.ui.components.pageGutter
import app.openbill.ui.format.Fmt
import app.openbill.ui.settings.KEY_SILENT_PRINT
import app.openbill.ui.settings.ThemeMode
import app.openbill.ui.theme.Spacing
import app.openbill.ui.theme.platformSupportsDynamicColor
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
        topBar = { CollapsingTopBar("More", scrollBehavior) },
        snackbarHost = { AppSnackbarHost() },
    ) { padding ->
        CenteredContent(Modifier.padding(padding)) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = pageGutter)) {
                val users by remember { container.repositories.users.observeUsers() }.collectAsState(initial = emptyList())
                if (users.count { it.active } > 1) {
                    SectionHeader("Signed in")
                    val me = Access.current ?: users.firstOrNull { it.isOwner }
                    ListItem(
                        headlineContent = { Text(me?.name ?: "Owner") },
                        supportingContent = { Text(Access.role.label) },
                        trailingContent = { Text("Switch user", color = MaterialTheme.colorScheme.primary) },
                        colors = listColors,
                        modifier = Modifier.clickable(role = Role.Button, onClickLabel = "Switch user") { container.appLock.lockNow() },
                    )
                }
                SectionHeader("Business")
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(Spacing.lg)) {
                        Text(firm.name, style = MaterialTheme.typography.titleMedium)
                        Text(firm.gstin?.let { "GSTIN $it" } ?: "Not GST registered", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${firm.addressLine1}, ${firm.city}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(Fmt.stateName(firm.stateCode), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            "Invoice prefix ${session.settings.invoicePrefix} · " +
                                session.financialYears.joinToString { Fmt.financialYearLabel(it.startDate.year) },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    HorizontalDivider()
                    if (can(Permission.SETTINGS)) {
                        ListItem(
                            headlineContent = { Text("Edit business details") },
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
                            headlineContent = { Text("Switch to ${other.name}") },
                            leadingContent = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0f)),
                            modifier = Modifier.clickable(role = Role.Button) { container.activeFirm.select(other.id) },
                        )
                    }
                    if (can(Permission.OWNER_CONTROLS)) ListItem(
                        headlineContent = { Text("Add another business") },
                        supportingContent = { Text("Each business has its own parties, items, invoices and numbering") },
                        leadingContent = { Icon(Icons.Outlined.Add, contentDescription = null) },
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0f)),
                        modifier = Modifier.clickable(role = Role.Button) { container.activeFirm.adding.value = true },
                    )
                }

                if (can(Permission.CREATE_VOUCHERS) || can(Permission.SETTINGS)) SectionHeader("Sales and invoices")
                val modulesOff by container.modules.disabled(firm.id).collectAsState()
                if (can(Permission.CREATE_VOUCHERS) && app.openbill.ui.settings.Module.POS !in modulesOff) ListItem(
                    headlineContent = { Text("POS billing") },
                    supportingContent = { Text("Fast counter sales: scan items, split payment, hold bills") },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    colors = listColors,
                    modifier = Modifier.clickable(role = Role.Button, onClick = onPos),
                )
                val invoiceStyle by remember(firm.id) { container.invoiceStyles.style(firm.id) }.collectAsState()
                if (can(Permission.SETTINGS)) ListItem(
                    headlineContent = { Text("Invoice templates") },
                    supportingContent = { Text("${invoiceStyle.template.title} · ${invoiceStyle.template.paper.label} · print options") },
                    leadingContent = { Icon(AppIcons.Invoice, contentDescription = null) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    colors = listColors,
                    modifier = Modifier.clickable(role = Role.Button, onClick = onInvoiceTemplates),
                )
                if (container.platform.supportsSilentPrint) {
                    val store = container.platform.settingsStore
                    var silent by remember { mutableStateOf(store.getString(KEY_SILENT_PRINT) == "true") }
                    app.openbill.ui.inventory.SwitchRow("Print without dialog", "Print and bulk print go straight to the default printer", silent, {
                        silent = it
                        store.putString(KEY_SILENT_PRINT, it.toString())
                    })
                    if (container.platform.supportsThermalPrint) {
                        var baud by remember { mutableStateOf(store.getString(app.openbill.ui.settings.KEY_THERMAL_BAUD).orEmpty()) }
                        ListItem(
                            headlineContent = { Text("Serial printer speed") },
                            supportingContent = { Text(if (baud.isEmpty()) "Port default (Linux serial thermal printers)" else "$baud baud (Linux serial thermal printers)") },
                            colors = listColors,
                            modifier = Modifier.clickable(role = Role.Button, onClickLabel = "Change") {
                                val choices = app.openbill.ui.settings.THERMAL_BAUD_CHOICES
                                baud = choices[(choices.indexOf(baud) + 1) % choices.size]
                                store.putString(app.openbill.ui.settings.KEY_THERMAL_BAUD, baud)
                            },
                        )
                    }
                }

                val compliance = listOfNotNull(
                    Triple("Reports", "Registers, P&L, stock, GSTR-1, GSTR-3B and Tally export", onReports).takeIf { can(Permission.VIEW_REPORTS) },
                    Triple("Lock books and close year", "Stop changes to filed periods", onBooks).takeIf { can(Permission.SETTINGS) },
                    Triple("Activity log", "Who posted, cancelled, changed or signed in, and when", onAudit).takeIf { can(Permission.VIEW_ACTIVITY) },
                )
                if (compliance.isNotEmpty()) SectionHeader("Reports and compliance")
                compliance.forEach { (title, sub, action) ->
                    ListItem(
                        headlineContent = { Text(title) },
                        supportingContent = { Text(sub) },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                        colors = listColors,
                        modifier = Modifier.clickable(role = Role.Button, onClick = action),
                    )
                }

                SectionHeader("Purchases and stock")
                listOf(
                    Triple("Purchases", "Supplier bills and purchase returns", onPurchases),
                    Triple("Stock", "Stock summary, valuation, adjustments and transfers", onStock),
                    Triple("Godowns", "Stock locations", onGodowns),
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
                    "Allow negative stock",
                    if (session.settings.negativeStockAllowed) "Sales can post even when stock is short" else "Posting is blocked when stock would go below zero",
                    session.settings.negativeStockAllowed,
                    { allow -> scope.launch { container.repositories.firms.saveSettings(session.settings.copy(negativeStockAllowed = allow)) } },
                )
                if (can(Permission.SETTINGS)) app.openbill.ui.inventory.SwitchRow(
                    "Require reference for UPI/card payments",
                    if (session.settings.requirePaymentReference) "UPI and card payments need a UTR or approval code, at the counter and in Money" else "UPI and card references are optional",
                    session.settings.requirePaymentReference,
                    { on -> scope.launch { container.repositories.firms.saveSettings(session.settings.copy(requirePaymentReference = on)) } },
                )
                if (can(Permission.SETTINGS)) app.openbill.ui.inventory.SwitchRow(
                    "Block sales over credit limit",
                    if (session.settings.blockOverCreditLimit) "A sale that takes a customer past its credit limit cannot be posted" else "The invoice shows a warning; posting is still allowed",
                    session.settings.blockOverCreditLimit,
                    { on -> scope.launch { container.repositories.firms.saveSettings(session.settings.copy(blockOverCreditLimit = on)) } },
                )
                if (can(Permission.SETTINGS)) {
                    val days = session.settings.nearExpiryDays
                    ListItem(
                        headlineContent = { Text("Near-expiry alert") },
                        supportingContent = { Text(if (days == 0) "Off" else "Flag batches expiring within $days days on the dashboard") },
                        trailingContent = { Text(if (days == 0) "Off" else "$days days", style = MaterialTheme.typography.labelLarge) },
                        colors = listColors,
                        modifier = Modifier.clickable(role = Role.Button, onClickLabel = "Change") {
                            val choices = listOf(7, 15, 30, 60, 90, 0)
                            val next = choices[(choices.indexOf(days) + 1) % choices.size]
                            scope.launch { container.repositories.firms.saveSettings(session.settings.copy(nearExpiryDays = next)) }
                        },
                    )
                    var editFields by remember { mutableStateOf(false) }
                    val labels = session.settings.itemFieldLabels
                    ListItem(
                        headlineContent = { Text("Custom item fields") },
                        supportingContent = {
                            Text(if (labels.isEmpty()) "Extra details on items, such as brand or part number" else labels.joinToString(", ") + if (session.settings.printItemFields) " · printed on documents" else "")
                        },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                        colors = listColors,
                        modifier = Modifier.clickable(role = Role.Button) { editFields = true },
                    )
                    if (editFields) ItemFieldsDialog(container, session) { editFields = false }
                }

                SectionHeader("Appearance")
                Text("Theme", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = Spacing.xs))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    ThemeMode.entries.forEachIndexed { index, mode ->
                        SegmentedButton(
                            selected = appearance.themeMode == mode,
                            onClick = { container.appearance.setThemeMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index, ThemeMode.entries.size),
                            label = { Text(mode.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
                Spacer(Modifier.height(Spacing.sm))
                val dynamicSupported = platformSupportsDynamicColor
                ListItem(
                    headlineContent = { Text("Use device colors") },
                    supportingContent = {
                        Text(
                            if (dynamicSupported) {
                                "Match your wallpaper colors (Material You). Status colors stay fixed."
                            } else {
                                "Needs Android 12 or newer. OpenBill colors are used here."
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
                    headlineContent = { Text("Reduce motion") },
                    supportingContent = { Text("Fewer animations: screens change without sliding and the introduction shows still pictures.") },
                    trailingContent = { Switch(checked = appearance.reduceMotion, onCheckedChange = null) },
                    colors = listColors,
                    modifier = Modifier.toggleable(
                        value = appearance.reduceMotion,
                        role = Role.Switch,
                        onValueChange = { container.appearance.setReduceMotion(it) },
                    ),
                )

                SectionHeader("Notifications")
                app.openbill.ui.notify.NotificationPreferences(container, listColors)

                if (can(Permission.SETTINGS)) {
                    SectionHeader("Modules")
                    app.openbill.ui.settings.ModuleSwitches(container.modules, firm.id, listColors)
                }

                if (container.platform.isDebugBuild && can(Permission.SETTINGS)) {
                    SectionHeader("Developer")
                    ListItem(
                        headlineContent = { Text(if (busy) "Loading sample data…" else "Load sample data") },
                        supportingContent = { Text("Adds fictional parties, items and invoices. Debug builds only.") },
                        leadingContent = { Icon(Icons.Outlined.Build, contentDescription = null) },
                        colors = listColors,
                        modifier = Modifier.clickable(enabled = !busy, role = Role.Button) {
                            busy = true
                            scope.launch {
                                // Finish the load even if the user leaves this tab meanwhile.
                                val result = runCatching { withContext(NonCancellable) { SampleData.load(container, session) } }
                                    .getOrElse { "Sample data failed: ${it.message}" }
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
                    headlineContent = { Text("Users and roles") },
                    supportingContent = { Text("Staff with their own PIN: manager, cashier, accountant (CA)") },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    colors = listColors,
                    modifier = Modifier.clickable(role = Role.Button, onClick = onUsers),
                )
                if (can(Permission.OWNER_CONTROLS) && container.sync != null) {
                    val sync by container.sync.status.collectAsState()
                    ListItem(
                        headlineContent = { Text("Sync server") },
                        supportingContent = {
                            Text(
                                when {
                                    sync.connection == null && sync.left != null -> "Disconnected from ${sync.left?.workspaceName}" + if (sync.pending > 0) ", ${sync.pending} kept" else ""
                                    sync.connection == null -> "Keep several devices in step through your own server"
                                    sync.phase == app.openbill.core.sync.SyncStatus.Phase.OFFLINE -> "Offline: changes wait on this device"
                                    sync.signedOut != null -> "Signed out: connect again with a new code"
                                    sync.phase == app.openbill.core.sync.SyncStatus.Phase.ATTENTION -> "Needs attention"
                                    sync.pending > 0 -> "Connected, ${sync.pending} waiting"
                                    else -> "Connected to ${sync.connection?.workspaceName}"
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
                    container.repositories.firms.eraseFirm(firm.id).forEach { runCatching { container.platform.deleteAllAttachments(it) } }
                    app.openbill.ui.pdf.ImageKind.entries.forEach { runCatching { container.platform.saveFirmImage(firm.id, it, null) } }
                }

                SectionHeader("About")
                ListItem(
                    headlineContent = { Text("OpenBill ${container.platform.appVersion}") },
                    supportingContent = {
                        Text("Open-source, offline-first billing. Your business data is stored on this computer or phone and works without internet. It leaves this device only if you connect a sync server you run (Sync server).")
                    },
                    leadingContent = { Image(rememberVectorPainter(BrandLogo.Mark), contentDescription = null, modifier = Modifier.size(40.dp)) },
                    colors = listColors,
                )
                HelpItems(container, listColors)
                LicensesItem(container.platform.appVersion, listColors)
                app.openbill.ui.settings.UpdateItems(container, listColors)
                ListItem(
                    headlineContent = { Text("View introduction") },
                    supportingContent = { Text("A short tour of what OpenBill does") },
                    leadingContent = { Icon(Icons.Outlined.PlayArrow, contentDescription = null) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    colors = listColors,
                    modifier = Modifier.clickable(role = Role.Button, onClick = onViewIntroduction),
                )
                val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
                ListItem(
                    headlineContent = { Text("Privacy policy") },
                    supportingContent = { Text("Opens in your browser") },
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
    val trimmed = labels.map { it.trim() }
    val errors = trimmed.mapIndexed { i, l ->
        when {
            l.isEmpty() -> null
            l.length > 30 -> "At most 30 characters"
            trimmed.subList(0, i).any { it.equals(l, ignoreCase = true) } -> "Already used"
            else -> null
        }
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { if (!busy) onDone() },
        title = { Text("Custom item fields") },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Text("Up to $max extra details per item, such as brand or part number. Item search also matches their values. Renaming a field leaves old values on items until cleared.", style = MaterialTheme.typography.bodySmall)
                labels.indices.forEach { i ->
                    app.openbill.ui.components.FormField("Field ${i + 1}", labels[i], { labels[i] = it.replace("\t", "").replace("\n", "") }, Modifier.fillMaxWidth(), error = errors[i])
                }
                app.openbill.ui.inventory.SwitchRow("Print on documents", "Show the values under each line on invoices and other documents", print, { print = it })
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(enabled = !busy && errors.all { it == null }, onClick = {
                busy = true
                scope.launch {
                    runCatching {
                        container.repositories.firms.saveSettings(session.settings.copy(itemFieldLabels = trimmed.filter { it.isNotEmpty() }, printItemFields = print))
                    }.onSuccess { onDone() }.onFailure { messages?.show(it.message ?: "Could not save the fields") }
                    busy = false
                }
            }) { Text("Save") }
        },
        dismissButton = { androidx.compose.material3.TextButton(enabled = !busy, onClick = onDone) { Text("Cancel") } },
    )
}

@Composable
private fun ReminderTemplateItem(container: AppContainer, firmId: String, colors: androidx.compose.material3.ListItemColors) {
    val store = container.platform.settingsStore
    var editing by remember { mutableStateOf<String?>(null) }
    ListItem(
        headlineContent = { Text("Payment reminder message") },
        supportingContent = { Text("Text sent from a party's statement; edit the wording") },
        leadingContent = { Icon(Icons.Outlined.Edit, contentDescription = null) },
        colors = colors,
        modifier = Modifier.clickable(role = Role.Button) { editing = app.openbill.ui.money.Reminders.template(store, firmId) },
    )
    val text = editing ?: return
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { editing = null },
        title = { Text("Payment reminder message") },
        text = {
            Column {
                Text("Placeholders: {party} {firm} {balance} {invoices} {upi}", style = MaterialTheme.typography.bodySmall)
                androidx.compose.material3.OutlinedTextField(text, { editing = it }, Modifier.fillMaxWidth(), minLines = 6)
                androidx.compose.material3.TextButton(onClick = { editing = app.openbill.ui.money.Reminders.DEFAULT_TEMPLATE }) { Text("Reset to default") }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                app.openbill.ui.money.Reminders.saveTemplate(store, firmId, text)
                editing = null
            }) { Text("Save") }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { editing = null }) { Text("Cancel") } },
    )
}
