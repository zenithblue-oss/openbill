package app.openbill.ui

import app.openbill.core.domain.model.ExportType
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.model.Money
import app.openbill.core.model.Quantity
import app.openbill.core.model.Rate
import app.openbill.core.tax.ChargeTaxBasis
import app.openbill.core.tax.TaxMode
import app.openbill.ui.invoice.BillSnapshot
import app.openbill.ui.invoice.CurrencyBase
import app.openbill.ui.invoice.DocFieldsForm
import app.openbill.ui.invoice.DraftCharge
import app.openbill.ui.invoice.DraftLine
import app.openbill.ui.invoice.InvoiceEditorState
import app.openbill.ui.invoice.UnsavedBill
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class UnsavedBillTest {
    private val line = DraftLine(
        key = "l1", itemId = "i1", description = "Soap\n100 g", hsnSac = "3401", unit = null,
        quantity = Quantity.parse("2.5"), rate = Money.parse("99.99"), discount = Money.parse("1.25"),
        gstRate = Rate.ofPercent(18), taxMode = TaxMode.INCLUSIVE, discountPercent = Rate.ofPercent(5),
        batchNumber = "B-1", expiryDate = LocalDate(2027, 3, 31), serialNumbers = listOf("S1", "S2"),
        freeQuantity = Quantity.parse("1"), itcEligible = false, sourceLineId = "src",
    )
    private val charge = DraftCharge("c1", "Freight", Money.parse("50"), ChargeTaxBasis.EXPLICIT_RATE, Rate.ofPercent(5), inclusive = true)
    private val bill = BillSnapshot(
        savedId = "v1",
        partyId = "p1",
        zeroRatedCustom = setOf("l2"),
        state = InvoiceEditorState(
            type = VoucherType.SALE, referenceNumber = "", referenceVoucherId = null, godownId = "g1",
            placeOfSupply = "27", dateText = "2026-12-2", notes = "-",
            fields = DocFieldsForm(
                reverseCharge = true, lrDate = LocalDate(2026, 12, 1), exportType = ExportType.entries.first(),
                currency = "USD", exchangeRate = "8", custom = listOf("Vehicle" to "", "Site" to "Pune"),
            ),
            lines = listOf(line, line.copy(key = "l2", itemId = null, discountPercent = null, serialNumbers = emptyList(), expiryDate = null)),
            charges = listOf(charge),
            zeroedLines = setOf("l2"),
            roundingNotes = mapOf("l1" to "Soap: rounded"),
            currencyBase = CurrencyBase("EUR" to Quantity.parse("90.5"), listOf(line), listOf(charge), emptySet()),
        ),
    )
    private fun key(pos: Boolean = true, firm: String = "f1", user: String = "u1") = BillSnapshot.key(pos, firm, user, null, VoucherType.SALE, null)

    /** What the next process gets for [key] after this one left [text] in the file. */
    private fun restart(text: String, key: String): BillSnapshot? {
        UnsavedBill.onForeground(text)
        return UnsavedBill.take(key)
    }

    @AfterTest
    fun close() {
        UnsavedBill.open = null
        UnsavedBill.drop()
    }

    @Test
    fun theBillComesBackCompleteAndOnlyOnce() {
        UnsavedBill.open = { bill.encode(key()) }
        val file = assertNotNull(UnsavedBill.onBackground())
        // Back while the editor is still alive: it has the bill itself.
        UnsavedBill.onForeground(file)
        assertNull(UnsavedBill.take(key()))

        UnsavedBill.open = null
        UnsavedBill.onForeground(file)
        // Left again behind the app lock, before the editor opened.
        assertEquals(file, UnsavedBill.onBackground())
        assertEquals(bill, UnsavedBill.take(key()))
        assertNull(UnsavedBill.take(key()))
        assertNull(UnsavedBill.onBackground())
    }

    @Test
    fun anotherUserDoesNotGetTheBill() {
        assertNull(restart(bill.encode(key()), key(user = "cashier")))
        assertNull(UnsavedBill.take(key()), "dropped, not kept for later")
    }

    @Test
    fun anotherBusinessDoesNotGetTheBill() = assertNull(restart(bill.encode(key()), key(firm = "f2")))

    @Test
    fun anotherScreenDoesNotGetTheBill() = assertNull(restart(bill.encode(key()), key(pos = false)))

    @Test
    fun aDamagedOrOlderFileIsDropped() {
        val text = bill.encode(key())
        listOf("", "x", text.dropLast(1), text.take(text.length / 2), text.replace("+SALE", "+NONE"), text.replaceFirst("+1", "+0"))
            .forEach { assertNull(restart(it, key())) }
    }
}
