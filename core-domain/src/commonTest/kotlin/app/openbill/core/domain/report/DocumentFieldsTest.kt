package app.openbill.core.domain.report

import app.openbill.core.domain.model.AccountTransaction
import app.openbill.core.domain.model.DocumentField
import app.openbill.core.domain.model.ExportDetails
import app.openbill.core.domain.model.ExportType
import app.openbill.core.domain.model.FirmSettings
import app.openbill.core.domain.model.Party
import app.openbill.core.domain.model.Voucher
import app.openbill.core.domain.model.VoucherCharge
import app.openbill.core.domain.model.VoucherLine
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.domain.service.LedgerJournalDerivation
import app.openbill.core.domain.service.StockMovementDerivation
import app.openbill.core.model.Money
import app.openbill.core.model.Quantity
import app.openbill.core.model.Rate
import app.openbill.core.tax.TaxTreatment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Reverse charge, ITC eligibility, exports/SEZ, e-commerce operator and free quantity. */
class DocumentFieldsTest {
    private val f = ReportFixture
    private val b2bSale = f.vouchers.first { it.id == "V1" } // Acme, intra-state, 1000 + 180
    private val purchase = f.vouchers.first { it.id == "V6" } // Bharat, inter-state, 1000 + 180

    private fun data(vararg vouchers: Voucher) = ReportData(
        f.firm, FirmSettings(f.F), ReportPeriod.month("2026-10"), vouchers.toList(), f.parties, f.items, f.units, f.accounts,
        emptyList(), emptyList(), emptyList(),
    )

    private fun journal(v: Voucher) = LedgerJournalDerivation({ "J" }).derivePosted(v, f.ledger, null, f.at)
        .groupBy { it.accountId }.mapValues { (_, l) -> l.fold(Money.ZERO) { t, e -> t + e.debit - e.credit } }

    private val rcmSale = b2bSale.copy(id = "R1", number = "INV-0101", reverseCharge = true, total = b2bSale.taxable)

    @Test
    fun reverseChargeSaleBooksNoOutputGstAndOwesTaxableOnly() {
        val j = journal(rcmSale)
        assertEquals(Money.parse("1000.00"), j[f.ledger.accountsReceivable.id])
        assertEquals(Money.parse("-1000.00"), j[f.ledger.sales.id])
        assertEquals(null, j[f.ledger.outputGst.id])
    }

    @Test
    fun reverseChargePurchaseOwesTaxToGovernmentAndBlockedCreditIsCost() {
        val half = purchase.lines[0].copy(id = "L-b", lineNumber = 2, itcEligible = false)
        val v = purchase.copy(
            reverseCharge = true, lines = purchase.lines + half,
            taxable = purchase.taxable + purchase.taxable, tax = purchase.tax + purchase.tax, total = purchase.taxable + purchase.taxable,
        )
        val j = journal(v)
        assertEquals(Money.parse("-2000.00"), j[f.ledger.accountsPayable.id])
        assertEquals(Money.parse("2180.00"), j[f.ledger.purchases.id]) // blocked 180 GST added to cost
        assertEquals(Money.parse("180.00"), j[f.ledger.inputGst.id])
        assertEquals(Money.parse("-360.00"), j[f.ledger.outputGst.id]) // reverse charge liability

        val t = Reports.run(ReportKind.GSTR3B, data(v))
        fun row(prefix: String) = t.rows.first { (it[0] as String).startsWith(prefix) }
        assertEquals(listOf("3.1(d) Inward reverse charge", "2000.00", "360.00", "0.00", "0.00", "0.00"), row("3.1(d)"))
        assertEquals("180.00", row("4(A)(3)")[2])
        assertEquals("0.00", row("4(A)(5)")[2])
        assertEquals("180.00", row("4(D)(2)")[2])
    }

    @Test
    fun gstr1FlagsReverseChargeExportsSezAndEcommerceOperator() {
        val export = b2bSale.copy(
            id = "X1", number = "EXP-1", partyId = "P2", placeOfSupplyStateCode = "96",
            export = ExportDetails(ExportType.EXPORT_WITH_TAX, "1234567", b2bSale.date, "INBOM1"),
        )
        val sez = b2bSale.copy(id = "S1", number = "SEZ-1", export = ExportDetails(ExportType.SEZ_WITH_TAX))
        val eco = f.vouchers.first { it.id == "V3" }.copy(ecommerceGstin = "27AAAPL1234C1ZE")
        val sezNote = f.vouchers.first { it.id == "V5" }.copy(id = "S2", number = "CN-9", export = ExportDetails(ExportType.SEZ_UNDER_LUT))
        val g = Gstr1.build(data(rcmSale, export, sez, eco, sezNote))
        assertEquals(listOf("EXP-1"), g.exp.map { it.voucher.number })
        // SEZ supplies are IGST even within the firm's state.
        assertEquals(Money.parse("180.00"), g.b2b.first { it.voucher.id == "S1" }.amounts.igst)
        assertEquals("27AAAPL1234C1ZE", g.b2cs.single().etin)
        val json = g.toJson()
        assertTrue("\"rchrg\": \"Y\"" in json, json)
        assertTrue("\"inv_typ\": \"SEWP\"" in json && "\"inv_typ\": \"SEWOP\"" in json, json) // invoice and credit note
        assertTrue("\"exp_typ\": \"WPAY\"" in json && "\"sbpcode\": \"INBOM1\"" in json, json)
        assertTrue("\"typ\": \"E\"" in json && "\"etin\": \"27AAAPL1234C1ZE\"" in json, json)

        val t = Reports.run(ReportKind.GSTR3B, data(rcmSale, export))
        assertEquals("1000.00", t.rows.first { (it[0] as String).startsWith("3.1(b)") }[1]) // export
        assertEquals(listOf("1000.00", "0.00"), t.rows.first { (it[0] as String).startsWith("3.1(c)") }.let { listOf(it[1], it[3]) })
        assertEquals("0.00", t.rows.first { (it[0] as String).startsWith("3.1(a)") }[1])
    }

    @Test
    fun gstr1ReportsChargeUnderPrincipalHsnAndDocumentRangesPerPrefix() {
        val freight = VoucherCharge("c1", "Freight", Money.parse("100.00"), taxRate = Rate.ofPercent(18), taxAmount = Money.parse("18.00"), total = Money.parse("118.00"))
        val hsn = Gstr1.build(data(b2bSale.copy(charges = listOf(freight)))).hsn.single()
        assertEquals("7318", hsn.code)
        assertEquals(Quantity.of(10), hsn.quantity)
        assertEquals(Money.parse("1100.00"), hsn.amounts.taxable)
        val ownCode = Gstr1.build(data(b2bSale.copy(charges = listOf(freight.copy(hsnSac = "9965"))))).hsn
        assertEquals(listOf("7318", "9965"), ownCode.map { it.code })
        // A larger non-GST line is not the principal supply of a taxed charge.
        val fuel = b2bSale.lines[0].copy(
            id = "L-fuel", lineNumber = 2, itemId = null, hsnSac = "2710", treatment = TaxTreatment.NON_GST, rate = Money.parse("500.00"),
            taxRate = Rate.ofPercent(0), taxable = Money.parse("5000.00"), tax = Money.ZERO, total = Money.parse("5000.00"),
        )
        val mixed = Gstr1.build(data(b2bSale.copy(lines = b2bSale.lines + fuel, charges = listOf(freight)))).hsn.single()
        assertEquals("7318" to Money.parse("1100.00"), mixed.code to mixed.amounts.taxable)

        val sales = listOf("INV-10010", "INV-9990", "A/1", "INV-9999").mapIndexed { i, number -> b2bSale.copy(id = "N$i", number = number) }
        assertEquals(
            listOf(Gstr1.DocRange(1, "A/1", "A/1", 1, 0), Gstr1.DocRange(1, "INV-9990", "INV-10010", 3, 0)),
            Gstr1.build(data(*sales.toTypedArray())).docs,
        )
    }

    @Test
    fun domesticSuppliesAtZeroPercentAreNilRated() {
        fun at0(id: String, amount: String, treatment: TaxTreatment = TaxTreatment.TAXABLE) = Money.parse(amount).let {
            b2bSale.lines[0].copy(
                id = id, lineNumber = 2, itemId = null, hsnSac = null, description = "Custom", quantity = Quantity.of(1), rate = it,
                taxRate = Rate.ofPercent(0), treatment = treatment, taxable = it, tax = Money.ZERO, total = it,
            )
        }
        fun Voucher.with(vararg l: VoucherLine): Voucher {
            val taxable = l.fold(Money.ZERO) { t, x -> t + x.taxable }
            val tax = l.fold(Money.ZERO) { t, x -> t + x.tax }
            return copy(id = "Z-$number", lines = l.toList(), subtotal = taxable, taxable = taxable, tax = tax, total = taxable + tax)
        }
        val b2b = b2bSale.copy(number = "Z1").with(at0("a", "20.00"))
        val mixed = b2bSale.copy(number = "Z2").with(b2bSale.lines[0], at0("b", "200.00"))
        val b2c = f.vouchers.first { it.id == "V3" }.copy(number = "Z3").with(at0("c", "50.00"), at0("d", "60.00", TaxTreatment.NON_GST).copy(lineNumber = 3))
        val b2cInter = f.vouchers.first { it.id == "V2" }.copy(number = "Z4").with(at0("e", "30.00"))
        val note = f.vouchers.first { it.id == "V5" }.copy(number = "Z5").with(at0("f", "5.00"))
        val export = b2bSale.copy(number = "Z6", partyId = "P2", placeOfSupplyStateCode = "96", export = ExportDetails(ExportType.EXPORT_WITH_TAX)).with(at0("g", "40.00"))
        val d = data(b2b, mixed, b2c, b2cInter, note, export)

        val t = Reports.run(ReportKind.GSTR3B, d)
        fun taxable(prefix: String) = t.rows.first { it[0].startsWith(prefix) }[1]
        // 20 + 200 + 50 + 30 - 5 = 295 nil rated; all rows together 1395, the taxable value of the sales register.
        assertEquals(listOf("1000.00", "40.00", "295.00", "60.00"), listOf("3.1(a)", "3.1(b)", "3.1(c)", "3.1(e)").map(::taxable))
        val register = Reports.run(ReportKind.SALES_REGISTER, d)
        assertEquals("1395.00", register.totals!![register.columns.indexOfFirst { it.key == "taxable" }])

        val g = Gstr1.build(d)
        assertEquals(listOf("Z2" to listOf(Rate.ofPercent(18))), g.b2b.map { doc -> doc.voucher.number to doc.items.map { it.first } })
        assertEquals(Money.parse("1000.00"), g.b2b.single().amounts.taxable)
        assertEquals(listOf("Z6"), g.exp.map { it.voucher.number })
        assertTrue(g.b2cs.isEmpty() && g.b2cl.isEmpty() && g.cdnr.isEmpty() && g.skipped.isEmpty(), g.skipped.toString())
        assertEquals(Money.parse("1335.00"), TaxAmounts.sum(g.hsn.map { it.amounts }).taxable) // all but non-GST
        val table8 = g.summaryTable().rows.filter { it[0].startsWith("8 ") }.map { it.take(3) }
        assertEquals(listOf(listOf("8 Nil rated and exempt", "3", "295.00"), listOf("8 Non-GST", "1", "60.00")), table8)
        val nil = listOf("INTRB2B" to "0.00,\"ngsup_amt\":0.00", "INTRAB2B" to "215.00,\"ngsup_amt\":0.00", "INTRB2C" to "30.00,\"ngsup_amt\":0.00", "INTRAB2C" to "50.00,\"ngsup_amt\":60.00")
            .joinToString(",") { (code, amounts) -> "{\"sply_ty\":\"$code\",\"expt_amt\":0.00,\"nil_amt\":$amounts}" }
        val json = g.toJson().filterNot { it.isWhitespace() }
        assertTrue("\"nil\":{\"inv\":[$nil]}" in json, json)

        // A reverse charge invoice stays in table 4B, whatever its rate.
        val rcm = Gstr1.build(data(b2b.copy(reverseCharge = true)))
        assertEquals(listOf("Z1"), rcm.b2b.map { it.voucher.number })
        assertTrue(rcm.nil.isEmpty())
    }

    @Test
    fun gstr1LeavesOutTaxedRowsWithoutValue() {
        val nothing = b2bSale.lines[0].copy(
            id = "z", lineNumber = 2, discount = b2bSale.lines[0].taxable, taxRate = Rate.ofPercent(5), taxable = Money.ZERO, tax = Money.ZERO, total = Money.ZERO,
        )
        val free = b2bSale.copy(id = "Z0", number = "INV-0002", lines = listOf(nothing), taxable = Money.ZERO, tax = Money.ZERO, total = Money.ZERO)
        val g = Gstr1.build(data(b2bSale.copy(lines = b2bSale.lines + nothing), free))
        assertEquals(listOf("INV-0001" to listOf(Rate.ofPercent(18))), g.b2b.map { doc -> doc.voucher.number to doc.items.map { it.first } })
        assertEquals(2, g.docs.single().total)
    }

    @Test
    fun freightReturnedAloneTakesTheHsnCodeOfItsInvoice() {
        val freight = VoucherCharge(id = "c", name = "Freight", amount = Money.parse("100.00"), taxRate = Rate.ofPercent(18), taxAmount = Money.parse("18.00"), total = Money.parse("118.00"))
        val note = b2bSale.copy(
            id = "CN", type = VoucherType.CREDIT_NOTE, number = "CN-0009", referenceVoucherId = b2bSale.id, lines = emptyList(), charges = listOf(freight),
            taxable = Money.parse("100.00"), tax = Money.parse("18.00"), total = Money.parse("118.00"),
        )
        assertEquals(listOf("7318" to Money.parse("900.00")), Gstr1.build(data(b2bSale, note)).hsn.map { it.code to it.amounts.taxable })
    }

    private fun tally(v: Voucher, parties: List<Party> = f.parties): String {
        val journal = LedgerJournalDerivation({ "J" }).derivePosted(v, f.ledger, null, f.at).map { AccountTransaction(it, v.type, v.number, v.partyId) }
        return TallyXml.export(
            ReportData(
                f.firm, FirmSettings(f.F), ReportPeriod.month("2026-10"), listOf(v), parties, f.items, f.units, f.accounts,
                journal, emptyList(), emptyList(),
            ),
        )
    }

    @Test
    fun tallySplitsEligibleGstOfABillWithBlockedCredit() {
        val blocked = purchase.lines[0].copy(id = "L-b", lineNumber = 2, itcEligible = false)
        val xml = tally(
            purchase.copy(
                lines = purchase.lines + blocked,
                taxable = purchase.taxable + purchase.taxable, tax = purchase.tax + purchase.tax, total = purchase.total + purchase.total,
            ),
        )
        assertTrue("<LEDGERNAME>Input IGST</LEDGERNAME>" in xml && "<AMOUNT>-180.00</AMOUNT>" in xml, xml)
        assertTrue("Input GST" !in xml, xml)
    }

    @Test
    fun tallyKeepsPartiesWithTheSameNameApart() {
        val parties = f.parties.map { if (it.id == "P2") it.copy(name = "ACME stores") else it }
        val xml = tally(b2bSale.copy(partyId = "P2"), parties)
        assertTrue("<PARTYLEDGERNAME>ACME stores (P2)</PARTYLEDGERNAME>" in xml && "<LEDGERNAME>ACME stores (P2)</LEDGERNAME>" in xml, xml)
        assertTrue("<LEDGERNAME>Acme Stores</LEDGERNAME>" in tally(b2bSale, parties))
    }

    @Test
    fun freeQuantityMovesStockAndLowersPurchaseCost() {
        val line = purchase.lines[0].copy(freeQuantity = Quantity.of(5)) // 20 billed + 5 free, taxable 1000
        val moves = StockMovementDerivation { "M" }.derivePosted(purchase.copy(lines = listOf(line)), f.items.associateBy { it.id }, FirmSettings(f.F), f.at)
        assertEquals(Quantity.of(25), moves.single().quantity)
        assertEquals(Money.parse("40.00"), moves.single().unitCost)
        val sale = b2bSale.copy(lines = listOf(b2bSale.lines[0].copy(freeQuantity = Quantity.of(1))))
        assertEquals(Quantity.of(-11), StockMovementDerivation { "M" }.derivePosted(sale, f.items.associateBy { it.id }, FirmSettings(f.F), f.at).single().quantity)
    }

    @Test
    fun documentFieldsRoundTripAndPrintInOrder() {
        val fields = listOf(DocumentField("Order ref", "A-17"), DocumentField("Site", "Gate 2"))
        assertEquals(fields, DocumentField.decode(DocumentField.encode(fields)))
        assertEquals(emptyList(), DocumentField.decode(null))
        val v = b2bSale.copy(poNumber = "PO-9", ewayBillNumber = "331000000001", customFields = fields)
        assertEquals(listOf("PO no.", "E-way bill no.", "Order ref", "Site"), v.detailRows().map { it.first })
        assertEquals(listOf("Supplier bill no." to "BS/77"), purchase.detailRows())
        assertEquals(listOf("Original invoice no." to "INV-0001"), f.vouchers.first { it.id == "V5" }.copy(referenceNumber = "INV-0001").detailRows())
        assertTrue(v.copy(export = ExportDetails(ExportType.SEZ_UNDER_LUT)).isIntraState("27").not())
        assertEquals(VoucherType.SALE, v.type)
    }
}
