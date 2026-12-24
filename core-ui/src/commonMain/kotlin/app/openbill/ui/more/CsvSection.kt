package app.openbill.ui.more

import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.collectAsState
import app.openbill.ui.format.Fmt
import app.openbill.ui.invoice.isPurchaseSide
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import app.openbill.core.domain.csv.CsvImport
import app.openbill.core.model.Progress
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.components.ProgressOverlay
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.openbill.core.domain.csv.MasterCsv
import app.openbill.core.domain.csv.attachmentExport
import app.openbill.core.domain.csv.attachmentOwners
import app.openbill.core.domain.model.Item
import app.openbill.core.domain.model.Party
import app.openbill.core.domain.model.VoucherType
import app.openbill.ui.AppContainer
import app.openbill.ui.Session
import app.openbill.ui.components.LocalAppLocked
import app.openbill.ui.components.LocalAppMessages
import app.openbill.ui.components.SectionHeader
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import app.openbill.ui.res.Res
import app.openbill.ui.res.csv_something_went_wrong
import app.openbill.ui.res.csv_checking_rows
import app.openbill.ui.res.csv_import_and_export
import app.openbill.ui.res.csv_import_contacts_vcard
import app.openbill.ui.res.csv_import_from_csv
import app.openbill.ui.res.csv_import_contacts_supporting
import app.openbill.ui.res.csv_import_parties_supporting
import app.openbill.ui.res.csv_import_items_supporting
import app.openbill.ui.res.csv_save_csv_templates
import app.openbill.ui.res.csv_save_csv_templates_supporting
import app.openbill.ui.res.csv_export_csv
import app.openbill.ui.res.csv_export_csv_supporting
import app.openbill.ui.res.csv_export_attachments
import app.openbill.ui.res.csv_export_attachments_supporting
import app.openbill.ui.res.csv_collecting_attachments
import app.openbill.ui.res.csv_no_attachments_in
import app.openbill.ui.res.csv_writing_zip
import app.openbill.ui.res.csv_recycle_bin_count
import app.openbill.ui.res.csv_recycle_bin_supporting
import app.openbill.ui.res.csv_recycle_bin
import app.openbill.ui.res.csv_empty
import app.openbill.ui.res.csv_draft_headline
import app.openbill.ui.res.csv_dated
import app.openbill.ui.res.csv_draft_restored
import app.openbill.ui.res.csv_restore
import app.openbill.ui.res.csv_close
import app.openbill.ui.res.csv_import_confirm_title
import app.openbill.ui.res.csv_nothing_imported
import app.openbill.ui.res.csv_rows_checked_summary
import app.openbill.ui.res.csv_skipped_already_party
import app.openbill.ui.res.csv_with_opening_stock
import app.openbill.ui.res.csv_row_error
import app.openbill.ui.res.csv_and_n_more
import app.openbill.ui.res.csv_fix_rows_and_import_again
import app.openbill.ui.res.csv_importing_entity
import app.openbill.ui.res.csv_imported_count_entity
import app.openbill.ui.res.csv_import
import app.openbill.ui.res.csv_cancel
import app.openbill.ui.res.csv_csv_import

/** Imported items' opening stock as one posted "Opening stock" adjustment dated today (inside the import transaction). */
private suspend fun postOpenings(container: AppContainer, firmId: String, items: List<Item>, openings: Map<String, app.openbill.core.domain.csv.OpeningStock>) {
    val repos = container.repositories
    val today = container.today()
    val fy = repos.firms.observeFinancialYears(firmId).first().firstOrNull { today >= it.startDate && today <= it.endDate }
        ?: error("No financial year covers today; add one before importing opening stock")
    val firm = repos.firms.findFirm(firmId) ?: error("Unknown firm")
    app.openbill.core.domain.usecase.StockVouchers(repos.vouchers, container.postVoucher).postOpenings(
        container.newId(), firmId, fy.id, firm.stateCode, today, items, openings,
        { app.openbill.ui.inventory.Inventory.ensureDefaultGodown(container, firmId) }, container.now(),
    )
}

// attachmentOwners and attachmentExport live in core-domain (csv/AttachmentExport.kt), shared with the CLI.

/**
 * Leaves out rows already saved as a party, so importing a file twice does not double its opening balances. Matches
 * like [MasterCsv.contacts]: by phone (last 10 digits), or by name when the row has no phone.
 */
internal fun CsvImport<Party>.withoutSaved(saved: List<Party>): CsvImport<Party> {
    fun digits(p: String?) = p?.filter(Char::isDigit)?.takeLast(10)?.takeIf { it.length >= 6 }
    val phones = saved.mapNotNull { digits(it.phone) }.toHashSet()
    val names = saved.map { it.name.trim().lowercase() }.toHashSet()
    val fresh = valid.filterNot { p -> digits(p.phone)?.let { it in phones } ?: (p.name.trim().lowercase() in names) }
    return CsvImport(fresh, errors, openings, skipped + valid.size - fresh.size)
}

/** CSV import of parties and items (dry-run preview first, all rows or none), CSV export, and the recycle bin. */
@Composable
fun CsvSection(container: AppContainer, session: Session, listColors: ListItemColors) {
    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    val repos = container.repositories
    val firmId = session.firm.id
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Progress?>(null) }
    var preview by remember { mutableStateOf<Pair<String, CsvImport<*>>?>(null) }

    fun run(block: suspend () -> String?) {
        busy = true
        scope.launch {
            val msg = runCatching { block() }.getOrElse { it.message ?: getString(Res.string.csv_something_went_wrong) }
            busy = false
            progress = null
            msg?.let { messages?.show(it) }
        }
    }

    fun import(entity: String) = run {
        val text = container.platform.openTextFile() ?: return@run null
        progress = Progress(getString(Res.string.csv_checking_rows))
        preview = entity to withContext(Dispatchers.Default) {
            if (entity == "parties") MasterCsv.parties(text, firmId, container::newId, container.now()).withoutSaved(repos.parties.observeParties(firmId).first().filter { it.deletedAt == null })
            else if (entity == "contacts") MasterCsv.contacts(text, firmId, repos.parties.observeParties(firmId).first().filter { it.deletedAt == null }, container::newId, container.now())
            else MasterCsv.items(
                text, firmId, repos.catalog.observeUnits(firmId).first(), repos.catalog.observeItems(firmId).first().filter { it.deletedAt == null },
                container::newId, container.now(), repos.catalog.observeGodowns(firmId).first(),
            )
        }
        null
    }

    // Each row needs the right its write or read does; the recycle bin is for whoever bills.
    val can = { p: app.openbill.core.domain.model.Permission -> app.openbill.core.domain.model.Access.can(p) }
    val imports = listOf("parties", "contacts", "items").filter {
        can(if (it == "items") app.openbill.core.domain.model.Permission.MANAGE_MASTERS else app.openbill.core.domain.model.Permission.EDIT_PARTIES)
    }
    val canExport = can(app.openbill.core.domain.model.Permission.EXPORT)
    if (imports.isNotEmpty() || canExport) SectionHeader(stringResource(Res.string.csv_import_and_export))
    imports.forEach { entity ->
        ListItem(
            headlineContent = { Text(if (entity == "contacts") stringResource(Res.string.csv_import_contacts_vcard) else stringResource(Res.string.csv_import_from_csv, entity)) },
            supportingContent = {
                Text(
                    if (entity == "contacts") stringResource(Res.string.csv_import_contacts_supporting)
                    else if (entity == "parties") stringResource(Res.string.csv_import_parties_supporting, MasterCsv.PARTY_COLUMNS.joinToString(", "), MasterCsv.PARTY_OPENING_COLUMNS.joinToString(", "))
                    else stringResource(Res.string.csv_import_items_supporting, MasterCsv.ITEM_COLUMNS.joinToString(", "), MasterCsv.OPENING_COLUMNS.joinToString(", ")),
                )
            },
            leadingContent = { Icon(Icons.Outlined.AddCircle, contentDescription = null) },
            colors = listColors,
            modifier = Modifier.clickable(enabled = !busy, role = Role.Button) { import(entity) },
        )
    }
    if (imports.any { it != "contacts" }) ListItem(
        headlineContent = { Text(stringResource(Res.string.csv_save_csv_templates)) },
        supportingContent = { Text(stringResource(Res.string.csv_save_csv_templates_supporting)) },
        leadingContent = { Icon(Icons.Outlined.Share, contentDescription = null) },
        colors = listColors,
        modifier = Modifier.clickable(enabled = !busy, role = Role.Button) {
            run {
                listOfNotNull(
                    if ("parties" in imports) container.platform.saveTextFile("parties-template.csv", MasterCsv.partiesTemplate()) else null,
                    if ("items" in imports) container.platform.saveTextFile("items-template.csv", MasterCsv.itemsTemplate()) else null,
                ).joinToString("; ").ifEmpty { null }
            }
        },
    )
    if (canExport) ListItem(
        headlineContent = { Text(stringResource(Res.string.csv_export_csv)) },
        supportingContent = { Text(stringResource(Res.string.csv_export_csv_supporting)) },
        leadingContent = { Icon(Icons.Outlined.Share, contentDescription = null) },
        colors = listColors,
        modifier = Modifier.clickable(enabled = !busy, role = Role.Button) {
            run {
                val parties = repos.parties.observeParties(firmId).first().filter { it.deletedAt == null }
                val units = repos.catalog.observeUnits(firmId).first().associate { it.id to it.symbol }
                val items = repos.catalog.observeItems(firmId).first().filter { it.deletedAt == null }
                val names = parties.associate { it.id to it.name }
                val invoices = repos.vouchers.observeVouchers(firmId, LocalDate(2000, 1, 1), LocalDate(2099, 12, 31)).first()
                    .filter { it.type == VoucherType.SALE && it.deletedAt == null }.sortedWith(compareBy({ it.date }, { it.number ?: "" }))
                listOf(
                    container.platform.saveTextFile("parties.csv", MasterCsv.partiesCsv(parties)),
                    container.platform.saveTextFile("items.csv", MasterCsv.itemsCsv(items) { units[it] }),
                    container.platform.saveTextFile("invoices.csv", MasterCsv.invoicesCsv(invoices) { names[it] }),
                ).filterNotNull().joinToString("; ").ifEmpty { null }
            }
        },
    )
    if (canExport && container.platform.supportsAttachments) ListItem(
        headlineContent = { Text(stringResource(Res.string.csv_export_attachments)) },
        supportingContent = { Text(stringResource(Res.string.csv_export_attachments_supporting)) },
        leadingContent = { Icon(Icons.Outlined.Share, contentDescription = null) },
        colors = listColors,
        modifier = Modifier.clickable(enabled = !busy, role = Role.Button) {
            run {
                progress = Progress(getString(Res.string.csv_collecting_attachments))
                val owners = attachmentOwners(
                    repos.vouchers.observeVouchers(firmId, LocalDate(2000, 1, 1), LocalDate(2099, 12, 31)).first(),
                    repos.parties.observeParties(firmId).first(),
                )
                val files = owners.associate { o -> o.id to container.platform.attachments(o.id) }.filterValues { it.isNotEmpty() }
                if (files.isEmpty()) return@run getString(Res.string.csv_no_attachments_in, session.firm.name)
                // Streamed into the chosen file one attachment at a time: no size cap from memory.
                container.platform.saveStream("attachments-${container.today()}.zip") { sink ->
                    progress = Progress(getString(Res.string.csv_writing_zip))
                    val zip = app.openbill.core.domain.report.ZipWriter.Stream(sink)
                    attachmentExport(owners, files, { id, name -> container.platform.attachmentBytes(id, name) }, zip::add)
                    zip.finish()
                }
            }
        },
    )

    val deleted by remember(firmId) { repos.vouchers.observeRecycleBin(firmId) }.collectAsState(initial = emptyList())
    val bin = deleted.filter { !it.type.isPurchaseSide() || can(app.openbill.core.domain.model.Permission.VIEW_PURCHASES) }
    var binOpen by remember { mutableStateOf(false) }
    val binParties = remember(firmId) { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    androidx.compose.runtime.LaunchedEffect(deleted, binOpen) {
        if (binOpen) bin.mapNotNull { it.partyId }.distinct().filterNot { it in binParties }
            .forEach { id -> repos.parties.findParty(id)?.let { binParties[id] = it.name } }
    }
    if (can(app.openbill.core.domain.model.Permission.CREATE_VOUCHERS)) ListItem(
        headlineContent = { Text(stringResource(Res.string.csv_recycle_bin_count, bin.size)) },
        supportingContent = { Text(stringResource(Res.string.csv_recycle_bin_supporting)) },
        leadingContent = { Icon(Icons.Outlined.Delete, contentDescription = null) },
        colors = listColors,
        modifier = Modifier.clickable(enabled = bin.isNotEmpty(), role = Role.Button) { binOpen = true },
    )
    if (binOpen) {
        AlertDialog(
            onDismissRequest = { binOpen = false },
            title = { Text(stringResource(Res.string.csv_recycle_bin)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (bin.isEmpty()) Text(stringResource(Res.string.csv_empty))
                    bin.forEach { v ->
                        ListItem(
                            headlineContent = { Text(stringResource(Res.string.csv_draft_headline, stringResource(app.openbill.ui.money.moneyTitle(v.type)), Fmt.inr(v.total))) },
                            supportingContent = { Text(listOfNotNull(v.partyId?.let { binParties[it] }, stringResource(Res.string.csv_dated, Fmt.date(v.date))).joinToString(" · ")) },
                            trailingContent = {
                                TextButton(onClick = { run { repos.vouchers.restoreDraft(v.id, container.now()); getString(Res.string.csv_draft_restored) } }) { Text(stringResource(Res.string.csv_restore)) }
                            },
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { binOpen = false }) { Text(stringResource(Res.string.csv_close)) } },
        )
    }

    preview?.let { (entity, result) ->
        val ok = result.errors.isEmpty() && result.valid.isNotEmpty()
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text(if (ok) stringResource(Res.string.csv_import_confirm_title, result.valid.size, entity) else stringResource(Res.string.csv_nothing_imported)) },
            text = {
                Text(
                    buildString {
                        append(stringResource(Res.string.csv_rows_checked_summary, result.rows, result.valid.size, result.errors.size))
                        if (result.skipped > 0) append("\n" + stringResource(Res.string.csv_skipped_already_party, result.skipped))
                        if (ok && result.openings.isNotEmpty()) append("\n" + stringResource(Res.string.csv_with_opening_stock, result.openings.size))
                        result.errors.take(8).forEach { (row, msg) -> append("\n" + stringResource(Res.string.csv_row_error, row, msg)) }
                        if (result.errors.size > 8) append("\n" + stringResource(Res.string.csv_and_n_more, result.errors.size - 8))
                        if (ok) {
                            append("\n\n")
                            append(result.valid.take(5).joinToString { (it as? Party)?.name ?: (it as Item).name })
                            if (result.valid.size > 5) append(", …")
                        } else if (result.errors.isNotEmpty()) {
                            append("\n\n" + stringResource(Res.string.csv_fix_rows_and_import_again))
                        }
                    },
                )
            },
            confirmButton = {
                if (ok) {
                    TextButton(onClick = {
                        preview = null
                        run {
                            val total = result.valid.size.toLong()
                            progress = Progress(getString(Res.string.csv_importing_entity, entity), 0, total)
                            withContext(Dispatchers.Default) {
                                repos.transaction {
                                    result.valid.forEachIndexed { i, it ->
                                        if (it is Party) repos.parties.saveParty(it) else repos.catalog.saveItem(it as Item)
                                        if (i % 200 == 199 || i + 1L == total) progress = Progress(getString(Res.string.csv_importing_entity, entity), i + 1L, total)
                                    }
                                    if (result.openings.isNotEmpty()) postOpenings(container, firmId, result.valid.filterIsInstance<Item>(), result.openings)
                                }
                            }
                            getString(Res.string.csv_imported_count_entity, result.valid.size, entity)
                        }
                    }) { Text(stringResource(Res.string.csv_import)) }
                }
            },
            dismissButton = { TextButton(onClick = { preview = null }) { Text(if (ok) stringResource(Res.string.csv_cancel) else stringResource(Res.string.csv_close)) } },
        )
    }
    // Import writes in one transaction (all rows or none), so it is not cancellable.
    if (busy && progress != null && !LocalAppLocked.current) Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
        ProgressOverlay(progress, stringResource(Res.string.csv_csv_import))
    }
}
