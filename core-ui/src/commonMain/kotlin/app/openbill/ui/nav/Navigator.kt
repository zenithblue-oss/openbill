package app.openbill.ui.nav

import app.openbill.core.domain.model.Access
import app.openbill.core.domain.model.Permission
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.domain.model.recordPermission
import app.openbill.core.domain.repository.VoucherRepository

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import app.openbill.ui.invoice.isPurchaseSide
import app.openbill.ui.res.Res
import app.openbill.ui.res.nav_invoices
import app.openbill.ui.res.nav_items
import app.openbill.ui.res.nav_money
import app.openbill.ui.res.nav_more
import app.openbill.ui.res.nav_parties
import org.jetbrains.compose.resources.StringResource

enum class Tab(val label: String, val labelRes: StringResource) {
    INVOICES("Invoices", Res.string.nav_invoices),
    PARTIES("Parties", Res.string.nav_parties),
    ITEMS("Items", Res.string.nav_items),
    MONEY("Money", Res.string.nav_money),
    MORE("More", Res.string.nav_more),
}

/** Route contracts shared by all platforms; each platform shell supplies back handling. */
sealed interface Route {
    data class Home(val tab: Tab) : Route
    data class PartyEdit(val partyId: String?) : Route
    data class ItemEdit(val itemId: String?) : Route
    /** [type] and [returnOf] apply to new documents (purchase bill, return of a posted one). */
    data class InvoiceEditor(
        val voucherId: String?,
        val type: VoucherType = VoucherType.SALE,
        val returnOf: String? = null,
    ) : Route
    data object Purchases : Route
    /** Payment in/out, expense or contra; [partyId]/[invoiceId] prefill a payment. */
    data class MoneyEditor(val type: VoucherType, val partyId: String? = null, val invoiceId: String? = null) : Route
    data class MoneyDetail(val voucherId: String) : Route
    data class AccountLedger(val accountId: String) : Route
    data class Outstanding(val receivable: Boolean) : Route
    data class PartyLedger(val partyId: String) : Route
    /** Quotations, proformas or delivery challans. */
    data class Documents(val type: VoucherType) : Route
    data class StockSummary(val lowOnly: Boolean = false) : Route
    data class ItemStock(val itemId: String) : Route
    data class StockEntry(val itemId: String?, val transfer: Boolean) : Route
    data object Godowns : Route
    data class BarcodeLabels(val itemIds: List<String>) : Route
    data class InvoiceDetail(val voucherId: String) : Route
    data object BusinessEdit : Route
    data object InvoiceTemplates : Route
    /** [receipt] opens on a thermal receipt template (POS) instead of the firm's default. */
    data class InvoicePdf(val voucherId: String, val receipt: Boolean = false) : Route
    /** POS counter billing; [voucherId] resumes a held bill. */
    data class Pos(val voucherId: String? = null) : Route

    data object Reports : Route
    /** A report by [ReportKind] key for an ISO date range; [partyId] for a party statement. */
    data class Report(val report: String, val from: String, val to: String, val partyId: String? = null) : Route
    data object AuditLog : Route
    data object BooksLock : Route
    data object Recurring : Route
    data object Users : Route
    data object Inbox : Route

    /** Settings > Sync server: connect this device to a server, add devices, review refused changes (owner only). */
    data object SyncServer : Route

    /** The introduction, replayed from More. */
    data object Introduction : Route

    /** What the signed-in user needs to open this screen; writes inside are checked again by the repositories. */
    val permission: Permission?
        get() = when (this) {
            // A return or conversion takes its real type from the original document: see [showsHiddenPurchase].
            is InvoiceEditor -> if (returnOf == null && type.isPurchaseSide() && !Access.can(Permission.VIEW_PURCHASES)) Permission.VIEW_PURCHASES else Permission.CREATE_VOUCHERS
            is MoneyEditor -> type.recordPermission
            is Pos -> Permission.CREATE_VOUCHERS
            Purchases -> Permission.VIEW_PURCHASES
            is Documents -> if (type.isPurchaseSide()) Permission.VIEW_PURCHASES else null
            is StockEntry, Recurring -> Permission.MANAGE_MASTERS
            // Without these the lists open the read-only item stock / party ledger instead.
            is ItemEdit -> Permission.MANAGE_MASTERS
            is PartyEdit -> Permission.EDIT_PARTIES
            Reports, is Report -> Permission.VIEW_REPORTS
            AuditLog -> Permission.VIEW_ACTIVITY
            BusinessEdit, InvoiceTemplates, BooksLock -> Permission.SETTINGS
            Users -> Permission.MANAGE_USERS
            SyncServer -> Permission.OWNER_CONTROLS
            else -> null
        }

    /** The stored document this screen shows or starts from; the route does not tell its real type. */
    val documentId: String?
        get() = when (this) {
            is InvoiceDetail -> voucherId
            is InvoicePdf -> voucherId
            is InvoiceEditor -> voucherId ?: returnOf
            else -> null
        }

    /** Stable string form, used as the saved-state key and to survive process death. */
    val key: String
        get() = when (this) {
            is Home -> "home:${tab.name}"
            is PartyEdit -> "party:${partyId.orEmpty()}"
            is ItemEdit -> "item:${itemId.orEmpty()}"
            is InvoiceEditor -> "editor:${voucherId.orEmpty()}" +
                if (type == VoucherType.SALE && returnOf == null) "" else "|${type.name}|${returnOf.orEmpty()}"
            Purchases -> "purchases:"
            is MoneyEditor -> "money:${type.name}|${partyId.orEmpty()}|${invoiceId.orEmpty()}"
            is MoneyDetail -> "moneydetail:$voucherId"
            is AccountLedger -> "account:$accountId"
            is Outstanding -> "outstanding:${if (receivable) "r" else "p"}"
            is PartyLedger -> "ledger:$partyId"
            is Documents -> "docs:${type.name}"
            is StockSummary -> "stock:${if (lowOnly) "low" else ""}"
            is ItemStock -> "itemstock:$itemId"
            is StockEntry -> "stockentry:${if (transfer) "t" else "a"}|${itemId.orEmpty()}"
            Godowns -> "godowns:"
            is BarcodeLabels -> "labels:${itemIds.joinToString(",")}"
            is InvoiceDetail -> "detail:$voucherId"
            BusinessEdit -> "business:"
            InvoiceTemplates -> "templates:"
            is InvoicePdf -> "pdf:$voucherId" + if (receipt) "|r" else ""
            is Pos -> "pos:${voucherId.orEmpty()}"
            Introduction -> "intro:"
            Reports -> "reports:"
            is Report -> "report:$report|$from|$to|${partyId.orEmpty()}"
            AuditLog -> "audit:"
            BooksLock -> "books:"
            Recurring -> "recurring:"
            Users -> "users:"
            Inbox -> "inbox:"
            SyncServer -> "sync:"
        }

    companion object {
        /**
         * `openbill://invoice/ID`, `openbill://party/ID`, `openbill://item/ID` or `openbill://inbox`;
         * null for anything else. Ids are checked against the database by the screens they open.
         */
        fun fromLink(uri: String): Route? {
            val rest = uri.trim().removePrefix("openbill://").takeIf { it != uri.trim() } ?: return null
            val parts = rest.substringBefore('?').trimEnd('/').split('/')
            val id = parts.getOrNull(1)?.takeIf { it.isNotEmpty() && it.length <= 64 && it.all { c -> c.isLetterOrDigit() || c == '-' || c == '_' } }
            return when (parts[0]) {
                "invoice" -> id?.let { InvoiceDetail(it) }
                "party" -> id?.let { PartyLedger(it) }
                "item" -> id?.let { ItemStock(it) }
                "inbox" -> Inbox
                // openbill://pair?...: the link itself goes to the sync screen through AppContainer.pendingPairing.
                "pair" -> SyncServer
                else -> null
            }
        }

        fun fromKey(key: String): Route? {
            val kind = key.substringBefore(':')
            val arg = key.substringAfter(':', "")
            return when (kind) {
                "home" -> Tab.entries.firstOrNull { it.name == arg }?.let { Home(it) }
                "party" -> PartyEdit(arg.ifEmpty { null })
                "item" -> ItemEdit(arg.ifEmpty { null })
                "editor" -> arg.split('|').let { p ->
                    InvoiceEditor(
                        p[0].ifEmpty { null },
                        p.getOrNull(1)?.let { t -> VoucherType.entries.firstOrNull { it.name == t } } ?: VoucherType.SALE,
                        p.getOrNull(2)?.ifEmpty { null },
                    )
                }
                "purchases" -> Purchases
                "money" -> arg.split('|').let { p ->
                    VoucherType.entries.firstOrNull { it.name == p[0] }?.let {
                        MoneyEditor(it, p.getOrNull(1)?.ifEmpty { null }, p.getOrNull(2)?.ifEmpty { null })
                    }
                }
                "moneydetail" -> arg.takeIf { it.isNotEmpty() }?.let { MoneyDetail(it) }
                "account" -> arg.takeIf { it.isNotEmpty() }?.let { AccountLedger(it) }
                "outstanding" -> Outstanding(arg == "r")
                "ledger" -> arg.takeIf { it.isNotEmpty() }?.let { PartyLedger(it) }
                "docs" -> VoucherType.entries.firstOrNull { it.name == arg }?.let { Documents(it) }
                "stock" -> StockSummary(arg == "low")
                "itemstock" -> arg.takeIf { it.isNotEmpty() }?.let { ItemStock(it) }
                "stockentry" -> StockEntry(arg.substringAfter('|').ifEmpty { null }, arg.startsWith("t"))
                "godowns" -> Godowns
                "labels" -> BarcodeLabels(arg.split(',').filter { it.isNotEmpty() })
                "detail" -> arg.takeIf { it.isNotEmpty() }?.let { InvoiceDetail(it) }
                "business" -> BusinessEdit
                "templates" -> InvoiceTemplates
                "pdf" -> arg.substringBefore('|').takeIf { it.isNotEmpty() }?.let { InvoicePdf(it, arg.endsWith("|r")) }
                "pos" -> Pos(arg.ifEmpty { null })
                "intro" -> Introduction
                "reports" -> Reports
                "report" -> arg.split('|').takeIf { it.size >= 3 }?.let { p -> Report(p[0], p[1], p[2], p.getOrNull(3)?.ifEmpty { null }) }
                "audit" -> AuditLog
                "books" -> BooksLock
                "recurring" -> Recurring
                "users" -> Users
                "inbox" -> Inbox
                "sync" -> SyncServer
                else -> null
            }
        }
    }
}

class Navigator(initial: List<Route> = listOf(Route.Home(Tab.INVOICES))) {
    private val stack = mutableStateListOf<Route>().apply { addAll(initial.ifEmpty { listOf(Route.Home(Tab.INVOICES)) }) }

    /** Called with each route that leaves the back stack, so its saved UI state can be dropped. */
    var onRemoved: (Route) -> Unit = {}

    val current: Route get() = stack.last()
    val canGoBack: Boolean get() = stack.size > 1

    /** Back-stack depth of the current route; transitions compare depths to pick a direction. */
    val depth: Int get() = stack.size
    val routes: List<Route> get() = stack.toList()

    /** Lets a form with unsaved input ask first when something outside it navigates ([open], [openTab]). */
    val leaveGuard = LeaveGuard()

    /** The route already on top is ignored: two entries would share one saved-state key and crash. */
    fun push(route: Route) {
        if (route != current) stack.add(route)
    }

    /** [push] from outside the current screen (command palette, deep link, shortcut). */
    fun open(route: Route) {
        if (route != current) leaveGuard.leave { push(route) }
    }

    /** [selectTab] from outside the current screen. */
    fun openTab(tab: Tab) = leaveGuard.leave { selectTab(tab) }

    fun replace(route: Route) {
        val old = stack.removeAt(stack.lastIndex)
        // Item stock > Edit > Stock returns to the entry below instead of stacking a second one (see [push]).
        if (stack.lastOrNull() != route) stack.add(route)
        if (old != route) onRemoved(old)
    }

    fun pop() {
        if (stack.size > 1) onRemoved(stack.removeAt(stack.lastIndex))
    }

    fun selectTab(tab: Tab) {
        val old = stack.toList()
        stack.clear()
        stack.add(Route.Home(tab))
        old.filter { it != Route.Home(tab) }.forEach(onRemoved)
    }

    companion object {
        val Saver: Saver<Navigator, Any> = listSaver(
            save = { nav -> nav.routes.map { it.key } },
            restore = { keys -> Navigator(keys.mapNotNull { Route.fromKey(it) }) },
        )
    }
}

/** Window width buckets from the Material 3 window size class breakpoints. */
enum class WidthClass {
    COMPACT,
    MEDIUM,
    EXPANDED;

    /** Navigation rail instead of a bottom bar. */
    val usesRail: Boolean get() = this != COMPACT

    companion object {
        fun of(widthDp: Float): WidthClass = when {
            widthDp < 600f -> COMPACT
            widthDp < 840f -> MEDIUM
            else -> EXPANDED
        }
    }
}

/** Whether this screen would show a stored purchase document to someone who may not open those (a cashier). */
internal suspend fun Route.showsHiddenPurchase(vouchers: VoucherRepository): Boolean =
    !Access.can(Permission.VIEW_PURCHASES) && documentId?.let { vouchers.findVoucher(it) }?.type?.isPurchaseSide() == true
