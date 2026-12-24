package app.openbill.ui

import app.openbill.core.domain.model.Account
import app.openbill.core.domain.model.AccountType
import app.openbill.core.domain.model.Godown
import app.openbill.core.domain.model.OpeningBalanceType
import app.openbill.core.domain.model.OutstandingInvoice
import app.openbill.core.domain.model.Party
import app.openbill.core.domain.model.PartyMovement
import app.openbill.core.domain.model.PartyType
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.model.Money
import app.openbill.core.model.Quantity
import app.openbill.ui.inventory.Inventory
import app.openbill.ui.inventory.hasStockInput
import app.openbill.ui.invoice.pdfTitle
import app.openbill.ui.money.MoneyOverview
import app.openbill.ui.money.Reminders
import app.openbill.ui.money.hasTypedMoney
import app.openbill.ui.more.backupCreatedText
import app.openbill.ui.nav.Route
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

class MoneyUiTest {
    private val at = Instant.parse("2026-05-01T00:00:00Z")

    @Test
    fun moneyRoutesRoundTrip() {
        listOf(
            Route.MoneyEditor(VoucherType.PAYMENT_IN, "p1", "v1"),
            Route.MoneyEditor(VoucherType.EXPENSE),
            Route.MoneyDetail("m1"),
            Route.AccountLedger("a1"),
            Route.Outstanding(false),
            Route.PartyLedger("p1"),
            Route.Documents(VoucherType.QUOTATION),
            Route.Pos(),
            Route.Pos("held-1"),
            Route.InvoicePdf("v1"),
            Route.InvoicePdf("v1", receipt = true),
        ).forEach { assertEquals(it, Route.fromKey(it.key)) }
    }

    @Test
    fun overviewSplitsReceivablesPayablesAndMoney() {
        fun party(id: String, opening: Long, type: OpeningBalanceType) =
            Party(id, "f", id, PartyType.BOTH, openingBalance = Money.of(opening), openingBalanceType = type, createdAt = at, updatedAt = at)
        val movements = listOf(PartyMovement("a", "v", VoucherType.SALE, "INV-1", LocalDate(2026, 5, 1), Money.of(500)))
        val o = MoneyOverview.of(
            listOf(party("a", 1_000, OpeningBalanceType.DEBIT), party("b", 300, OpeningBalanceType.CREDIT), party("c", 0, OpeningBalanceType.DEBIT)),
            movements,
            listOf(
                Account("cash", "f", "Cash", AccountType.CASH, createdAt = at, updatedAt = at),
                Account("ar", "f", "AR", AccountType.ASSET, createdAt = at, updatedAt = at),
            ),
            mapOf("cash" to Money.of(700), "ar" to Money.of(99)),
            LocalDate(2026, 5, 31),
        )
        assertEquals(Money.of(1_500), o.receivable)
        assertEquals(Money.of(300), o.payable)
        assertEquals(Money.of(700), o.cashAndBank)
        assertEquals(2, o.positions.size)
    }

    @Test
    fun reminderListsDuesAndUpiLink() {
        val text = Reminders.text(
            "Shree Traders", "Asha", Money.of(150_000),
            listOf(OutstandingInvoice("v", "INV-7", LocalDate(2026, 5, 1), null, "p", VoucherType.SALE, Money.of(200_000), Money.of(50_000))),
            LocalDate(2026, 5, 31),
            "shree@upi",
        )
        assertTrue("INV-7" in text && "30 days" in text)
        assertTrue("upi://pay?pa=shree@upi" in text && "am=1500.00" in text)
        assertEquals(
            "Hi Asha, Shree Traders here: ₹1,500.00 due.",
            Reminders.text("Shree Traders", "Asha", Money.of(150_000), emptyList(), LocalDate(2026, 5, 31), template = "Hi {party}, {firm} here: {balance} due.{invoices}{upi}"),
        )
    }

    @Test
    fun onlyTypedInputCountsAsUnsaved() {
        val none = listOf("", "", "", "")
        assertFalse(hasTypedMoney(listOf(""), "", none))
        assertFalse(hasTypedMoney(listOf("590.00", "590.00"), "590.00", none), "opened from an invoice")
        assertTrue(hasTypedMoney(listOf("500", "590.00"), "590.00", none))
        assertTrue(hasTypedMoney(listOf("5"), "", none))
        assertTrue(hasTypedMoney(listOf(""), "590.00", listOf("", "", "", "590.00")), "a discount is always typed")
    }

    @Test
    fun stockFormOpenedFromAnItemIsNotUnsaved() {
        val opened = listOf("item-1", "main-godown", null, true, LocalDate(2026, 12, 24), null)
        val none = List(5) { "" }
        assertFalse(hasStockInput(opened.toList(), opened, none), "item and default godown were filled in")
        assertTrue(hasStockInput(opened, opened, listOf("5", "", "", "", "")))
        assertTrue(hasStockInput(listOf("item-2") + opened.drop(1), opened, none), "another item chosen")
    }

    @Test
    fun soldOutIsNotTheSameAsNoMovements() {
        val godowns = listOf(Godown(id = "g", firmId = "f", name = "Main", createdAt = at, updatedAt = at))
        val none = Quantity.of(0)
        assertNull(Inventory.godownQuantities(emptyMap(), godowns, none))
        assertEquals("0", Inventory.godownQuantities(mapOf("g" to none), godowns, none))
        assertEquals("Main 5", Inventory.godownQuantities(mapOf("g" to Quantity.of(5)), godowns, Quantity.of(5)))
    }

    @Test
    fun backupTimeIsLocal() {
        val india = TimeZone.of("Asia/Kolkata")
        assertEquals("25-12-2026 00:30", backupCreatedText("2026-12-24T19:00:12.345Z", india))
        assertEquals("unknown", backupCreatedText("unknown", india))
    }

    @Test
    fun pdfHeadingsFollowTheDocumentType() {
        assertEquals("Tax Invoice", pdfTitle(VoucherType.SALE, "27ABCDE1234F1Z5"))
        assertEquals("Credit Note", pdfTitle(VoucherType.CREDIT_NOTE, null))
        assertEquals("Debit Note", pdfTitle(VoucherType.DEBIT_NOTE, null))
        assertEquals("Purchase Bill", pdfTitle(VoucherType.PURCHASE, null))
        assertEquals("Quotation", pdfTitle(VoucherType.QUOTATION, null))
        assertEquals("Proforma Invoice", pdfTitle(VoucherType.PROFORMA, null))
        assertEquals("Delivery Challan", pdfTitle(VoucherType.DELIVERY_CHALLAN, null))
    }
}
