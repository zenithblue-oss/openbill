package app.openbill.ui

import app.openbill.core.domain.fake.InMemoryVoucherRepository
import app.openbill.core.domain.model.Access
import app.openbill.core.domain.model.AppUser
import app.openbill.core.domain.model.Permission
import app.openbill.core.domain.model.PermissionDeniedException
import app.openbill.core.domain.model.Role
import app.openbill.core.domain.model.Voucher
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.domain.report.PeriodPreset
import app.openbill.core.domain.report.ReportPeriod
import app.openbill.core.model.Money
import app.openbill.ui.invoice.LineForm
import app.openbill.ui.invoice.LineRules
import app.openbill.ui.invoice.salesPeriod
import app.openbill.ui.nav.Route
import app.openbill.ui.nav.Tab
import app.openbill.ui.nav.showsHiddenPurchase
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate

class RoleAccessUiTest {
    @AfterTest
    fun reset() {
        Access.current = null
    }

    @Test
    fun screensNeedTheirPermission() {
        assertEquals(Permission.VIEW_REPORTS, Route.Reports.permission)
        assertEquals(Permission.SETTINGS, Route.BusinessEdit.permission)
        assertEquals(Permission.MANAGE_USERS, Route.Users.permission)
        assertEquals(Permission.CREATE_VOUCHERS, Route.InvoiceEditor(null).permission)
        assertEquals(Permission.MANAGE_MASTERS, Route.ItemEdit(null).permission)
        assertEquals(Permission.CREATE_VOUCHERS, Route.MoneyEditor(VoucherType.PAYMENT_IN).permission)
        assertEquals(Permission.MANAGE_MASTERS, Route.MoneyEditor(VoucherType.PAYMENT_OUT).permission)
        assertEquals(Permission.MANAGE_MASTERS, Route.MoneyEditor(VoucherType.EXPENSE).permission)
        // Lists open the read-only item stock / party ledger for users without edit rights.
        assertEquals(Permission.MANAGE_MASTERS, Route.ItemEdit("i").permission)
        assertEquals(Permission.EDIT_PARTIES, Route.PartyEdit("p").permission)
        assertNull(Route.ItemStock("i").permission)
        assertNull(Route.PartyLedger("p").permission)
        assertNull(Route.Home(Tab.INVOICES).permission)
        assertEquals(Route.Users, Route.fromKey(Route.Users.key))
    }

    @Test
    fun purchaseDocumentsAreHiddenFromTheCashier() {
        val purchases = listOf(Route.Purchases, Route.Documents(VoucherType.PURCHASE_ORDER), Route.InvoiceEditor(null, VoucherType.PURCHASE), Route.InvoiceEditor(null, VoucherType.DEBIT_NOTE))
        val sales = listOf(Route.Documents(VoucherType.QUOTATION), Route.InvoiceEditor(null), Route.InvoiceEditor(null, VoucherType.CREDIT_NOTE))
        fun allowed(r: Route) = r.permission?.let(Access::can) != false
        assertTrue((purchases + sales).all(::allowed), "owner")
        Access.current = AppUser("u", "Ravi", Role.CASHIER, pinHash = "h", createdAt = Instant.fromEpochMilliseconds(0))
        assertTrue(purchases.none(::allowed))
        assertTrue(sales.all(::allowed))
        Access.current = AppUser("u", "Asha", Role.ACCOUNTANT, pinHash = "h", createdAt = Instant.fromEpochMilliseconds(0))
        assertEquals(purchases.take(2), purchases.filter(::allowed), "an accountant reads purchases but makes none")
    }

    @Test
    fun cashierReturnsASalesInvoiceButNotAPurchaseBill(): Unit = runBlocking {
        val vouchers = InMemoryVoucherRepository()
        val at = Instant.fromEpochMilliseconds(0)
        listOf("sale" to VoucherType.SALE, "bill" to VoucherType.PURCHASE).forEach { (id, type) ->
            vouchers.saveDraft(Voucher(id = id, firmId = "f", financialYearId = "fy", type = type, date = LocalDate(2026, 5, 1), placeOfSupplyStateCode = "27", createdAt = at, updatedAt = at))
        }
        // The detail screen opens every return as a debit note; a restored screen comes back from its key.
        suspend fun opens(r: Route) = Route.fromKey(r.key)!!.let { it.permission?.let(Access::can) != false && !it.showsHiddenPurchase(vouchers) }
        fun screens(id: String) = listOf(
            Route.InvoiceEditor(null, VoucherType.DEBIT_NOTE, returnOf = id), Route.InvoiceEditor(null, VoucherType.SALE, returnOf = id),
            Route.InvoiceEditor(id), Route.InvoiceDetail(id), Route.InvoicePdf(id),
        )
        screens("bill").forEach { assertTrue(opens(it), "owner: $it") }
        Access.current = AppUser("u", "Ravi", Role.CASHIER, pinHash = "h", createdAt = at)
        screens("sale").forEach { assertTrue(opens(it), "$it") }
        screens("bill").forEach { assertFalse(opens(it), "$it") }
    }

    @Test
    fun attachmentsNeedTheRightToChangeTheirOwner(): Unit = runBlocking {
        val vouchers = InMemoryVoucherRepository()
        val at = Instant.fromEpochMilliseconds(0)
        listOf("sale" to VoucherType.SALE, "bill" to VoucherType.PURCHASE).forEach { (id, type) ->
            vouchers.saveDraft(Voucher(id = id, firmId = "f", financialYearId = "fy", type = type, date = LocalDate(2026, 5, 1), placeOfSupplyStateCode = "27", createdAt = at, updatedAt = at))
        }
        Access.current = AppUser("u", "Ravi", Role.CASHIER, pinHash = "h", createdAt = at)
        vouchers.requireAttachmentAccess("sale")
        vouchers.requireAttachmentAccess("party")
        assertFailsWith<PermissionDeniedException> { vouchers.requireAttachmentAccess("bill") }
        Access.current = AppUser("u", "Asha", Role.ACCOUNTANT, pinHash = "h", createdAt = at)
        listOf("sale", "bill", "party").forEach { assertFailsWith<PermissionDeniedException>(it) { vouchers.requireAttachmentAccess(it) } }
    }

    @Test
    fun cashierSeesOnlyThisMonthOnTheSalesCard() {
        val today = LocalDate(2026, 12, 25)
        val custom = "2026-01-01..2026-03-31"
        fun signIn(role: Role) { Access.current = AppUser("u", "Ravi", role, pinHash = "h", createdAt = Instant.fromEpochMilliseconds(0)) }
        fun choosesFreely(who: String) {
            assertEquals(PeriodPreset.TODAY to ReportPeriod(today, today), salesPeriod("TODAY", today), who)
            assertEquals(null to ReportPeriod(LocalDate(2026, 1, 1), LocalDate(2026, 3, 31)), salesPeriod(custom, today), who)
        }
        choosesFreely("owner")
        listOf(Role.MANAGER, Role.ACCOUNTANT).forEach { signIn(it); choosesFreely(it.name) }
        signIn(Role.CASHIER)
        // Another user's choice left on the device does not apply.
        listOf("TODAY", custom).forEach { assertEquals(PeriodPreset.THIS_MONTH to ReportPeriod.monthOf(today), salesPeriod(it, today), it) }
    }

    @Test
    fun paletteOffersOnlyAllowedScreens() {
        val nav = app.openbill.ui.nav.Navigator()
        val owner = app.openbill.ui.nav.paletteCommands(nav) {}.map { it.first }
        Access.current = AppUser("u", "Ravi", Role.CASHIER, pinHash = "h", createdAt = Instant.fromEpochMilliseconds(0))
        val cashier = app.openbill.ui.nav.paletteCommands(nav) {}.map { it.first }
        assertEquals(listOf("New purchase bill", "Record payment out", "Record expense", "New item", "Purchases", "Purchase orders", "Recurring invoices", "Reports", "Audit log", "Books lock", "Business details", "Invoice templates"), owner - cashier.toSet())
    }

    @Test
    fun foreignCurrencyLineKeepsConvertedListPrice() {
        Access.current = AppUser("u", "Ravi", Role.CASHIER, pinHash = "h", createdAt = Instant.fromEpochMilliseconds(0))
        val form = LineForm(itemId = "i", description = "Widget", rate = "100.00", listPrices = listOf(Money.of(10_000), Money.of(9_500)))
        val usd = LineRules.inCurrency(form, app.openbill.core.model.Quantity.parse("83.25"))
        assertEquals("1.20", usd.rate)
        assertEquals(emptyMap(), LineRules.validate(usd) { "k" }.second, "conversion is not a price change")
        assertEquals(emptyMap(), LineRules.validate(usd.copy(rate = "1.14")) { "k" }.second, "converted wholesale price")
        assertEquals(setOf("rate"), LineRules.validate(usd.copy(rate = "1.30")) { "k" }.second.keys)
    }

    @Test
    fun cashierKeepsTheInvoicePriceAndDiscountOnAReturnLine() {
        Access.current = AppUser("u", "Ravi", Role.CASHIER, pinHash = "h", createdAt = Instant.fromEpochMilliseconds(0))
        val ten = app.openbill.core.model.Quantity.of(10)
        val terms = app.openbill.core.domain.model.ReturnTerms(Money.of(9_000), ten, Money.of(1_000), ten, Money.of(1_000))
        val form = LineForm(
            itemId = "i", description = "Widget", quantity = "3", rate = "90.00", discount = "3.00", listPrices = listOf(Money.of(10_000)), returnTerms = terms,
        )
        assertEquals(emptyMap(), LineRules.validate(form) { "k" }.second)
        assertTrue("rate" in LineRules.validate(form.copy(rate = "95")) { "k" }.second)
        assertTrue("rate" in LineRules.validate(form.copy(rate = "100", discount = "")) { "k" }.second, "the list price is another price here")
        assertTrue("discount" in LineRules.validate(form.copy(discount = "4")) { "k" }.second)
    }

    @Test
    fun cashierKeepsTheItemPriceInTheLineDialog() {
        val form = LineForm(itemId = "i", description = "Widget", rate = "100.00", listPrices = listOf(Money.of(10_000)))
        assertEquals(emptyMap(), LineRules.validate(form) { "k" }.second)
        assertEquals(emptyMap(), LineRules.validate(form.copy(rate = "90")) { "k" }.second, "owner may change it")
        Access.current = AppUser("u", "Ravi", Role.CASHIER, pinHash = "h", createdAt = Instant.fromEpochMilliseconds(0))
        assertEquals(emptyMap(), LineRules.validate(form) { "k" }.second)
        assertEquals(setOf("rate"), LineRules.validate(form.copy(rate = "90")) { "k" }.second.keys)
        assertEquals(setOf("discount"), LineRules.validate(form.copy(discount = "5%")) { "k" }.second.keys)
        assertEquals(emptyMap(), LineRules.validate(form.copy(rate = "37", listPrices = emptyList())) { "k" }.second, "no price set: any rate")
    }
}
