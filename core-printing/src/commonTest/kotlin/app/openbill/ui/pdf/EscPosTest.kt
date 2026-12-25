package app.openbill.ui.pdf

import app.openbill.core.domain.model.Firm
import app.openbill.core.domain.model.FirmSettings
import app.openbill.core.domain.model.Party
import app.openbill.core.domain.model.PartyType
import app.openbill.core.domain.model.Voucher
import app.openbill.core.domain.model.VoucherLine
import app.openbill.core.domain.model.VoucherStatus
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.model.Money
import app.openbill.core.model.Quantity
import app.openbill.ui.invoice.InvoiceDocument
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDate

class EscPosTest {
    internal val doc = InvoiceDocument(
        fileStem = "INV-1",
        title = "Tax Invoice",
        statusNote = null,
        seller = InvoiceDocument.PartyBlock("Sharma Stores", listOf("12 MG Road, Pune"), "27AAAAA0000A1Z5", "Maharashtra", "9800000000"),
        buyer = InvoiceDocument.PartyBlock("Asha Traders", emptyList(), null, null, null),
        number = "INV-1",
        date = "01-04-2026",
        dueDate = null,
        placeOfSupply = "Maharashtra (27)",
        isIntraState = true,
        lines = listOf(
            InvoiceDocument.Line(1, "Basmati rice premium long grain 5 kg bag", "1006", "2 BAG", "₹450.00", "-", "900.00", "5%", "45.00", "₹945.00"),
        ),
        totals = listOf("Taxable" to "₹900.00", "CGST" to "₹22.50", "SGST" to "₹22.50"),
        grandTotal = "₹945.00",
        amountInWords = "Rupees Nine Hundred Forty Five Only",
        notes = null,
        bank = null,
    )

    /** Printable ASCII as is, newline as "\n", every other byte as <XX>. */
    private fun ByteArray.show() = joinToString("") { b ->
        val c = b.toInt() and 0xFF
        when (c) {
            0x0A -> "\n"
            in 0x20..0x7E -> c.toChar().toString()
            else -> "<" + c.toString(16).uppercase().padStart(2, '0') + ">"
        }
    }

    @Test
    fun receipt58MatchesGolden() {
        assertEquals(GOLDEN_58, EscPos.receipt(doc, Paper.THERMAL_58).show())
    }

    @Test
    fun aReturnWithoutItemsHasNoDoubledRule() {
        val lines = EscPos.receipt(doc.copy(lines = emptyList()), Paper.THERMAL_58).show().lines()
        assertTrue(lines.zipWithNext().none { (a, b) -> a.startsWith("---") && b.startsWith("---") }, lines.joinToString("\n"))
    }

    @Test
    fun rasterCropsTheMarginsAndSplitsIntoBands() {
        val width = EscPos.pagePixels(Paper.THERMAL_58)
        val skip = (width - 384) / 2
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF000000.toInt()
        val pixels = IntArray(width * 140) { white }
        pixels[skip - 1] = black // in the margin: not printed
        pixels[skip] = black
        pixels[129 * width + skip + 383] = black // the last printed row: the 10 white ones below are dropped
        val firstBand = ByteArray(48 * 128).also { it[0] = 0x80.toByte() }
        val secondBand = ByteArray(48 * 2).also { it[it.lastIndex] = 1 }
        fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }
        val expected = bytes(0x1B, 0x40, 0x1D, 0x76, 0x30, 0, 48, 0, 128, 0) + firstBand +
            bytes(0x1D, 0x76, 0x30, 0, 48, 0, 2, 0) + secondBand + bytes(0x0A, 0x0A, 0x0A, 0x1D, 0x56, 0x42, 0)
        assertContentEquals(expected, EscPos.raster(pixels, width, 140, Paper.THERMAL_58))
        assertTrue(EscPos.isPicture(expected))
        assertFalse(EscPos.isPicture(EscPos.receipt(doc, Paper.THERMAL_58)))
    }

    @Test
    fun eightyMillimetreUses48Columns() {
        val lines = EscPos.receipt(doc, Paper.THERMAL_80).show().lines()
        assertEquals("-".repeat(48), lines.first { it.startsWith("---") })
        assertEquals("TOTAL" + "Rs.945.00".padStart(43), lines.first { it.contains("TOTAL") }.substringAfterLast("<01>"))
    }

    @Test
    fun purchaseBillNamesTheSupplierAndTheirBillNumber() {
        val at = Instant.fromEpochMilliseconds(0)
        val money = Money.parse("100.00")
        val bill = InvoiceDocument.build(
            Voucher(
                id = "V1", firmId = "F1", financialYearId = "FY1", type = VoucherType.PURCHASE, date = LocalDate(2026, 4, 1), partyId = "P1",
                status = VoucherStatus.DRAFT, placeOfSupplyStateCode = "27", referenceNumber = "BS/77",
                lines = listOf(VoucherLine(id = "L1", lineNumber = 1, description = "Rice", quantity = Quantity.of(1), rate = money, taxable = money, total = money)),
                taxable = money, total = money, createdAt = at, updatedAt = at,
            ),
            Firm(id = "F1", name = "Sharma Stores", stateCode = "27", addressLine1 = "12 MG Road", city = "Pune", createdAt = at, updatedAt = at),
            FirmSettings(firmId = "F1"),
            Party(id = "P1", firmId = "F1", name = "Bharat Supplies", type = PartyType.SUPPLIER, createdAt = at, updatedAt = at),
            emptyMap(),
        )
        assertEquals("SUPPLIER", bill.partyLabel)
        val receipt = EscPos.receipt(bill, Paper.THERMAL_80).show().lines()
        assertTrue("Supplier: Bharat Supplies" in receipt && "Supplier bill no.: BS/77" in receipt, receipt.joinToString("\n"))
    }

    private companion object {
        val GOLDEN_58 = """
            |<1B>@<1B>a<01><1B>E<01><1D>!<11>Sharma Stores
            |<1D>!<00><1B>E<00>12 MG Road, Pune
            |GSTIN: 27AAAAA0000A1Z5
            |Ph: 9800000000
            |--------------------------------
            |<1B>E<01>TAX INVOICE
            |<1B>E<00><1B>a<00>No. INV-1             01-04-2026
            |To: Asha Traders
            |--------------------------------
            |1. Basmati rice premium long
            |grain 5 kg bag
            |   2 BAG x Rs.450.00   Rs.945.00
            |--------------------------------
            |Taxable                Rs.900.00
            |CGST                    Rs.22.50
            |SGST                    Rs.22.50
            |<1B>E<01><1D>!<01>TOTAL                  Rs.945.00
            |<1D>!<00><1B>E<00>Rupees Nine Hundred Forty Five
            |Only
            |--------------------------------
            |<1B>a<01>Thank you. Please visit again.
            |
            |
            |
            |<1D>VB<00>
        """.trimMargin()
    }
}
