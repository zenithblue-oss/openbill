package app.openbill.ui.more

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.openbill.core.domain.model.Access
import app.openbill.core.domain.model.Item
import app.openbill.core.domain.model.OpeningBalanceType
import app.openbill.core.domain.model.Party
import app.openbill.core.domain.model.PartyType
import app.openbill.core.domain.model.Permission
import app.openbill.core.domain.model.Voucher
import app.openbill.core.domain.repository.Repositories
import app.openbill.ui.AppContainer
import app.openbill.ui.Session
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.components.LocalAppMessages
import app.openbill.ui.components.SectionHeader
import app.openbill.ui.format.Fmt
import app.openbill.ui.invoice.isPurchaseSide
import app.openbill.ui.money.moneyTitle
import app.openbill.ui.res.Res
import app.openbill.ui.res.bin_draft_line
import app.openbill.ui.res.bin_drafts
import app.openbill.ui.res.bin_items
import app.openbill.ui.res.bin_more_lines
import app.openbill.ui.res.bin_opening_payable
import app.openbill.ui.res.bin_opening_receivable
import app.openbill.ui.res.bin_parties
import app.openbill.ui.res.bin_removed_on
import app.openbill.ui.res.bin_restored
import app.openbill.ui.res.bin_same_name
import app.openbill.ui.res.csv_close
import app.openbill.ui.res.csv_dated
import app.openbill.ui.res.csv_draft_headline
import app.openbill.ui.res.csv_draft_restored
import app.openbill.ui.res.csv_empty
import app.openbill.ui.res.csv_recycle_bin
import app.openbill.ui.res.csv_recycle_bin_count
import app.openbill.ui.res.csv_recycle_bin_supporting
import app.openbill.ui.res.csv_restore
import app.openbill.ui.res.csv_something_went_wrong
import app.openbill.ui.res.item_barcode
import app.openbill.ui.res.item_gst_rate
import app.openbill.ui.res.item_hsn_code
import app.openbill.ui.res.item_sac_code
import app.openbill.ui.res.item_sale_price_before_gst
import app.openbill.ui.res.item_sku
import app.openbill.ui.res.party_gstin
import app.openbill.ui.res.party_phone
import app.openbill.ui.res.party_type_both
import app.openbill.ui.res.party_type_customer
import app.openbill.ui.res.party_type_supplier
import app.openbill.ui.theme.Spacing
import kotlin.time.Instant
import kotlinx.coroutines.launch
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

private const val PREVIEW_LINES = 20

/** True when an active party or item has the name of [removed]; both may stay, so this only warns. */
internal suspend fun nameUsedAgain(repos: Repositories, removed: Any): Boolean = when (removed) {
    is Party -> repos.parties.searchParties(removed.firmId, removed.name).any { it.id != removed.id && it.name.equals(removed.name, true) }
    is Item -> repos.catalog.searchItems(removed.firmId, removed.name).any { it.id != removed.id && it.name.equals(removed.name, true) }
    else -> false
}

/** The recycle bin row of More: deleted drafts for whoever bills, removed parties and items for whoever may restore them. */
@Composable
fun RecycleBin(container: AppContainer, session: Session, listColors: ListItemColors) {
    if (!Access.can(Permission.CREATE_VOUCHERS)) return
    val repos = container.repositories
    val firmId = session.firm.id
    val deleted by remember(firmId) { repos.vouchers.observeRecycleBin(firmId) }.collectAsState(initial = emptyList())
    val drafts = deleted.filter { !it.type.isPurchaseSide() || Access.can(Permission.VIEW_PURCHASES) }
    val masters = Access.can(Permission.CANCEL_DELETE)
    val allParties by remember(firmId) { repos.parties.observeDeletedParties(firmId) }.collectAsState(initial = emptyList())
    val allItems by remember(firmId) { repos.catalog.observeDeletedItems(firmId) }.collectAsState(initial = emptyList())
    val parties = if (masters) allParties else emptyList()
    val items = if (masters) allItems else emptyList()
    val count = drafts.size + parties.size + items.size

    val scope = rememberCoroutineScope()
    val messages = LocalAppMessages.current
    var open by remember { mutableStateOf(false) }
    /** The [Voucher], [Party] or [Item] being looked at. */
    var preview by remember { mutableStateOf<Any?>(null) }
    val partyNames = remember(firmId) { mutableStateMapOf<String, String>() }
    LaunchedEffect(deleted, open) {
        if (open) drafts.mapNotNull { it.partyId }.distinct().filterNot { it in partyNames }
            .forEach { id -> repos.parties.findParty(id)?.let { partyNames[id] = it.name } }
    }
    ListItem(
        headlineContent = { Text(stringResource(Res.string.csv_recycle_bin_count, count)) },
        supportingContent = { Text(stringResource(Res.string.csv_recycle_bin_supporting)) },
        leadingContent = { Icon(Icons.Outlined.Delete, contentDescription = null) },
        colors = listColors,
        modifier = Modifier.clickable(enabled = count > 0, role = Role.Button) { open = true },
    )

    @Composable
    fun removedOn(at: Instant?) = stringResource(Res.string.bin_removed_on, at?.let { Fmt.date(it.toLocalDateTime(container.timeZone).date) }.orEmpty())

    @Composable
    fun draftTitle(v: Voucher) = stringResource(Res.string.csv_draft_headline, stringResource(moneyTitle(v.type)), Fmt.inr(v.total))

    @Composable
    fun row(entry: Any, title: String, supporting: String) = ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(supporting) },
        modifier = Modifier.clickable(role = Role.Button) { preview = entry },
    )

    if (open && preview == null) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(Res.string.csv_recycle_bin)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                if (count == 0) item { Text(stringResource(Res.string.csv_empty)) }
                if (drafts.isNotEmpty()) item { SectionHeader(stringResource(Res.string.bin_drafts)) }
                items(drafts, key = { "d" + it.id }) { v ->
                    row(v, draftTitle(v), listOfNotNull(v.partyId?.let { partyNames[it] }, stringResource(Res.string.csv_dated, Fmt.date(v.date))).joinToString(" · "))
                }
                if (parties.isNotEmpty()) item { SectionHeader(stringResource(Res.string.bin_parties)) }
                items(parties, key = { "p" + it.id }) { p -> row(p, p.name, removedOn(p.deletedAt)) }
                if (items.isNotEmpty()) item { SectionHeader(stringResource(Res.string.bin_items)) }
                items(items, key = { "i" + it.id }) { i -> row(i, i.name, removedOn(i.deletedAt)) }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(Res.string.csv_close)) } },
    )

    preview?.let { entry ->
        var busy by remember(entry) { mutableStateOf(false) }
        var failure by remember(entry) { mutableStateOf<String?>(null) }
        var sameName by remember(entry) { mutableStateOf(false) }
        LaunchedEffect(entry) { sameName = runCatching { nameUsedAgain(repos, entry) }.getOrDefault(false) }
        AlertDialog(
            onDismissRequest = { preview = null },
            title = {
                Text(
                    when (entry) {
                        is Voucher -> draftTitle(entry)
                        is Party -> entry.name
                        is Item -> entry.name
                        else -> ""
                    },
                )
            },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    val rows = when (entry) {
                        is Voucher -> draftRows(entry, entry.partyId?.let { partyNames[it] })
                        is Party -> partyRows(entry) + removedOn(entry.deletedAt)
                        is Item -> itemRows(entry) + removedOn(entry.deletedAt)
                        else -> emptyList()
                    }
                    rows.forEach { Text(it) }
                    if (sameName) Text(stringResource(Res.string.bin_same_name), color = MaterialTheme.colorScheme.error)
                    failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        runCatching {
                            when (entry) {
                                is Voucher -> repos.vouchers.restoreDraft(entry.id, container.now()).let { getString(Res.string.csv_draft_restored) }
                                is Party -> repos.parties.restoreParty(entry.id, container.now()).let { getString(Res.string.bin_restored, entry.name) }
                                is Item -> repos.catalog.restoreItem(entry.id, container.now()).let { getString(Res.string.bin_restored, entry.name) }
                                else -> ""
                            }
                        }.onSuccess { preview = null; messages?.show(it) }
                            .onFailure { failure = it.message ?: getString(Res.string.csv_something_went_wrong) }
                        busy = false
                    }
                }) { Text(stringResource(Res.string.csv_restore)) }
            },
            dismissButton = { TextButton(onClick = { preview = null }) { Text(stringResource(Res.string.csv_close)) } },
        )
    }
}

@Composable
private fun draftRows(v: Voucher, party: String?): List<String> =
    listOfNotNull(party, stringResource(Res.string.csv_dated, Fmt.date(v.date))) +
        v.lines.take(PREVIEW_LINES).map { stringResource(Res.string.bin_draft_line, it.description, Fmt.qty(it.quantity)) } +
        listOfNotNull((v.lines.size - PREVIEW_LINES).takeIf { it > 0 }?.let { stringResource(Res.string.bin_more_lines, it) })

@Composable
private fun partyRows(p: Party): List<String> = listOfNotNull(
    stringResource(
        when (p.type) {
            PartyType.CUSTOMER -> Res.string.party_type_customer
            PartyType.SUPPLIER -> Res.string.party_type_supplier
            PartyType.BOTH -> Res.string.party_type_both
        },
    ),
    p.category,
    p.phone?.let { "${stringResource(Res.string.party_phone)}: $it" },
    p.gstin?.let { "${stringResource(Res.string.party_gstin)}: $it" },
    p.addresses.firstOrNull()?.let { listOfNotNull(it.line1, it.city).joinToString(", ") },
    p.openingBalance.takeIf { it.paise != 0L }?.let {
        stringResource(if (p.openingBalanceType == OpeningBalanceType.CREDIT) Res.string.bin_opening_payable else Res.string.bin_opening_receivable, Fmt.inr(it))
    },
)

@Composable
private fun itemRows(i: Item): List<String> = listOfNotNull(
    "${stringResource(Res.string.item_sale_price_before_gst)}: ${Fmt.inr(i.salePrice)}",
    stringResource(Res.string.item_gst_rate, Fmt.percent(i.taxRate)),
    i.hsnSac?.let { stringResource(if (i.isService) Res.string.item_sac_code else Res.string.item_hsn_code, it) },
    i.sku?.let { "${stringResource(Res.string.item_sku)}: $it" },
    i.barcode?.let { "${stringResource(Res.string.item_barcode)}: $it" },
)
