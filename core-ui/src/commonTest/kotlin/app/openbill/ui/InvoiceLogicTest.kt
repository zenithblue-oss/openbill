package app.openbill.ui

import app.openbill.core.domain.model.ReturnTerms
import app.openbill.core.domain.model.Voucher
import app.openbill.core.domain.model.VoucherCharge
import app.openbill.core.model.Money
import app.openbill.core.model.Quantity
import app.openbill.core.model.Rate
import app.openbill.core.model.RoundingMode
import app.openbill.core.tax.TaxMode
import app.openbill.core.tax.ChargeTaxBasis
import app.openbill.ui.invoice.ChargeForm
import app.openbill.ui.invoice.ChargeRules
import app.openbill.ui.invoice.DocFieldsForm
import app.openbill.ui.invoice.DraftCharge
import app.openbill.ui.invoice.DraftLine
import app.openbill.ui.invoice.InvoiceEditorState
import app.openbill.ui.invoice.InvoiceMath
import app.openbill.ui.invoice.LineForm
import app.openbill.ui.invoice.LineRules
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InvoiceLogicTest {
    private fun line(qty: String, rate: String, gst: Int, discount: String = "0", mode: TaxMode = TaxMode.EXCLUSIVE) = DraftLine(
        key = "k$qty$rate",
        itemId = null,
        description = "Thing",
        hsnSac = null,
        unit = null,
        quantity = Quantity.parse(qty),
        rate = Money.parse(rate),
        discount = Money.parse(discount),
        gstRate = Rate.ofPercent(gst),
        taxMode = mode,
    )

    @Test
    fun aNewChargeOnAReturnStartsAsTheInvoicesOwn() {
        val at = kotlin.time.Instant.fromEpochMilliseconds(0)
        val freight = VoucherCharge("c1", "Freight", Money.of(5_000), taxRate = Rate.ofPercent(12), taxMode = TaxMode.INCLUSIVE)
        val packing = VoucherCharge("c2", "Packing", Money.of(1_000), sortOrder = 1, taxBasis = ChargeTaxBasis.NON_TAXABLE, treatment = app.openbill.core.tax.TaxTreatment.NON_GST)
        val invoice = Voucher(
            id = "i", firmId = "f", financialYearId = "fy", type = app.openbill.core.domain.model.VoucherType.SALE, date = kotlinx.datetime.LocalDate(2026, 5, 1),
            placeOfSupplyStateCode = "27", charges = listOf(freight, packing), createdAt = at, updatedAt = at,
        )
        val state = InvoiceEditorState(placeOfSupply = "27", dateText = "2026-05-01", lines = listOf(line("1", "100", 5)))
        assertEquals(ChargeForm(name = "Freight", basis = ChargeTaxBasis.EXPLICIT_RATE, gstRate = Rate.ofPercent(12), inclusive = true), ChargeRules.forReturn(invoice, state))
        val withFreight = state.copy(charges = listOf(DraftCharge("k", "Freight", Money.of(5_000))))
        assertEquals("Packing" to ChargeTaxBasis.NON_TAXABLE, ChargeRules.forReturn(invoice, withFreight).let { it.name to it.basis })
    }

    @Test
    fun alternateUnitQuantityConvertsToThePrimaryUnit() {
        assertEquals("24", LineRules.fromAltUnits("2", Quantity.of(12)))
        assertEquals("6", LineRules.fromAltUnits("0.5", Quantity.of(12)))
        assertNull(LineRules.fromAltUnits("two", Quantity.of(12)))
        val boxes = LineRules.useAltUnits(LineForm(quantity = "2", altUnit = "BOX", altFactor = Quantity.of(12)))
        assertEquals("24", boxes.quantity)
        assertEquals("24", LineRules.useAltUnits(boxes).quantity, "a second tap")
        assertEquals("36", LineRules.useAltUnits(LineRules.withQuantity(boxes, "3")).quantity, "another quantity typed")
    }

    @Test
    fun itemPriceOfferIsBeforeGstAndIsNotRepeated() {
        val at = kotlin.time.Instant.fromEpochMilliseconds(0)
        val item = app.openbill.core.domain.model.Item(
            id = "i", firmId = "f", name = "Thing", unitId = "u",
            salePrice = Money.parse("52.50"), purchasePrice = Money.parse("40"), createdAt = at, updatedAt = at,
        )
        fun offer(rate: String, gst: Int, mode: TaxMode, purchase: Boolean = false, of: app.openbill.core.domain.model.Item = item, list: List<Money> = emptyList()) =
            LineRules.changedItemPrice(line("3", rate, gst, discount = "1", mode = mode), of, purchase, list)

        assertEquals(Money.parse("63"), offer("63", 5, TaxMode.EXCLUSIVE))
        assertEquals(Money.parse("60"), offer("63", 5, TaxMode.INCLUSIVE))
        assertEquals(Money.parse("60"), offer("63", 5, TaxMode.INCLUSIVE, purchase = true))
        assertNull(offer("42", 5, TaxMode.INCLUSIVE, purchase = true), "40 before GST is the purchase price already")
        assertNull(offer("0", 5, TaxMode.EXCLUSIVE))
        assertNull(offer("63", 5, TaxMode.INCLUSIVE, list = listOf(Money.parse("60"))), "a party's special rate")

        // 100 including 18 % is 84.7457...: once saved as 84.75, neither way of typing it asks again.
        val price = offer("100", 18, TaxMode.INCLUSIVE)
        assertEquals(Money.parse("84.75"), price)
        val saved = item.copy(salePrice = price!!)
        assertNull(offer("100", 18, TaxMode.INCLUSIVE, of = saved))
        assertNull(offer("84.75", 18, TaxMode.EXCLUSIVE, of = saved))
    }

    @Test
    fun grossMultipliesQuantityAndRateInPaise() {
        assertEquals(Money.parse("312.50"), InvoiceMath.gross(Quantity.parse("2.5"), Money.parse("125")))
        assertEquals(Money.parse("0.33"), InvoiceMath.gross(Quantity.parse("0.333"), Money.parse("1")))
    }

    @Test
    fun intraStateSplitsIntoCgstAndSgst() {
        val s = InvoiceMath.summarize(listOf(line("2", "500", 18)), "29", "29", true, RoundingMode.HALF_UP)
        assertTrue(s.isIntraState)
        assertEquals(Money.parse("1000"), s.taxable)
        assertEquals(Money.parse("90"), s.cgst)
        assertEquals(Money.parse("90"), s.sgst)
        assertEquals(Money.ZERO, s.igst)
        assertEquals(Money.parse("1180"), s.grandTotal)
    }

    @Test
    fun interStateUsesIgstAndRoundsOff() {
        val s = InvoiceMath.summarize(listOf(line("1", "99.99", 5)), "29", "27", true, RoundingMode.HALF_UP)
        assertEquals(Money.parse("5.00"), s.igst)
        assertEquals(Money.ZERO, s.cgst)
        // 99.99 + 5.00 = 104.99 -> 105.00
        assertEquals(Money.parse("0.01"), s.roundOff)
        assertEquals(Money.parse("105"), s.grandTotal)
        assertEquals(s.taxable + s.totalTax + s.roundOff, s.grandTotal)
    }

    @Test
    fun voucherLinesCarryComputedAmountsThatReconcile() {
        val lines = listOf(line("3", "120", 12, discount = "10"), line("1", "1180", 18, mode = TaxMode.INCLUSIVE))
        val s = InvoiceMath.summarize(lines, "27", "27", true, RoundingMode.HALF_UP)
        val stored = InvoiceMath.toVoucherLines(lines, s) { it.key }
        assertEquals(listOf(1, 2), stored.map { it.lineNumber })
        assertEquals(Money.parse("1000"), stored[1].taxable)
        assertEquals(s.taxable, stored.fold(Money.ZERO) { a, l -> a + l.taxable })
        val rebuilt = InvoiceMath.summarizeStored(stored, "27", "27", s.roundOff, s.grandTotal, RoundingMode.HALF_UP)
        assertEquals(s.cgst, rebuilt.cgst)
        assertEquals(s.sgst, rebuilt.sgst)
    }

    @Test
    fun settingACurrencyKeepsTheRupeeValueOfEnteredLines() {
        fun InvoiceEditorState.after(change: (InvoiceEditorState) -> InvoiceEditorState) = change(this).repriced(this)
        fun InvoiceEditorState.currency(code: String) = after { it.copy(fields = it.fields.copy(currency = code)) }
        fun InvoiceEditorState.rate(text: String) = after { it.copy(fields = it.fields.copy(exchangeRate = text)) }
        fun InvoiceEditorState.prices() = lines.map { it.rate.format() }
        val percent = line("3", "100", 18).copy(discount = Money.parse("30"), discountPercent = Rate.ofPercent(10))
        val rupees = InvoiceEditorState(
            placeOfSupply = "96", dateText = "2026-12-24",
            fields = DocFieldsForm(exportType = app.openbill.core.domain.model.ExportType.EXPORT_WITH_TAX),
            lines = listOf(line("2", "1000", 18, discount = "171"), percent, line("1000", "101", 18, discount = "101000")),
            charges = listOf(DraftCharge(key = "c", name = "Freight", amount = Money.parse("855"))),
        )

        // Typed key by key: 1,000 / 85.50 = 11.70, 100 / 85.50 = 1.17, 101 / 85.50 = 1.18; the half-typed 8 and 85 leave no trace.
        val usd = listOf("8", "85", "85.5", "85.50").fold(rupees.currency("USD").also { assertEquals(rupees.lines, it.lines) }) { s, t -> s.rate(t) }
        assertEquals(listOf("11.70", "1.17", "1.18"), usd.prices())
        // 171 / 85.50 = 2.00; 10% of 3.51 = 0.35; a discount on all of 1,180.00 stays at that value (101,000 / 85.50 = 1,181.29).
        assertEquals(listOf("2.00", "0.35", "1180.00"), usd.lines.map { it.discount.format() })
        assertEquals("10.00", usd.charges.single().amount.format())

        // Later only the rate changes, even through an empty field: the foreign prices stay.
        val at90 = usd.after { it.copy(notes = "x") }.rate("").rate("9").rate("90")
        assertEquals(usd.lines, at90.lines)
        assertEquals(usd.charges, at90.charges)

        // The currency removed right after the new rate, also letter by letter: 11.70 x 90 = 1,053.00, not x 85.50.
        assertEquals("1053.00", at90.currency("").prices().first())
        assertEquals("1053.00", at90.currency("US").currency("U").currency("").prices().first())
        assertEquals(usd.lines, at90.currency("US").currency("USD").lines)

        // Another currency, or none, keeps the rupee value: 11.70 x 90 = 1,053.00, at 100 to the euro 10.53.
        val settled = at90.after { it.copy(notes = "y") }
        assertEquals("10.53", settled.currency("EUR").rate("100").prices().first())
        assertEquals("1053.00", settled.currency("").prices().first())
        assertEquals("1053.00", settled.after { it.copy(fields = it.fields.copy(exportType = null)) }.prices().first())
        // Cleared again in one go, the rupee lines come back as they were.
        assertEquals(rupees.lines, usd.currency("").lines)
    }

    @Test
    fun aPriceThatRoundingChangesByMoreThanOnePercentIsNamed() {
        fun InvoiceEditorState.after(change: (InvoiceEditorState) -> InvoiceEditorState) = change(this).repriced(this)
        fun InvoiceEditorState.rate(text: String) = after { it.copy(fields = it.fields.copy(exchangeRate = text)) }
        fun usd(rate: String) = InvoiceEditorState(
            placeOfSupply = "96", dateText = "2026-12-24", lines = listOf(line("10000", rate, 18)),
            fields = DocFieldsForm(exportType = app.openbill.core.domain.model.ExportType.EXPORT_WITH_TAX, currency = "USD"),
        ).rate("8").rate("83")

        // 0.50 / 83 = 0.006, so USD 0.01: 10,000 pieces are 100.00 x 83 = 8,300. Nothing pops up while the rate is typed.
        val bolts = usd("0.50")
        assertEquals("0.01", bolts.lines.single().rate.format())
        assertNull(bolts.rateNotice)
        val notice = bolts.after { it.copy(notes = "x") }
        assertTrue("Thing: ₹5,000.00 is now ₹8,300.00" in notice.rateNotice!!, notice.rateNotice)
        assertNull(notice.copy(rateNotice = null).after { it.copy(notes = "y") }.rateNotice, "shown once")
        assertTrue(notice.zeroPriced.isEmpty())

        // 0.40 / 83 = 0.0048, so USD 0.00: named, and held back until the price is set.
        val nuts = usd("0.40").after { it.copy(notes = "x") }
        assertTrue("Thing: ₹4,000.00 is now ₹0.00" in nuts.rateNotice!!, nuts.rateNotice)
        assertEquals(nuts.lines, nuts.rate("84").after { it.copy(notes = "y") }.zeroPriced)
        assertTrue(nuts.after { s -> s.copy(lines = s.lines.map { it.copy(rate = Money.parse("0.01")) }) }.zeroPriced.isEmpty())

        // Saved in the line form at 0, it is meant.
        assertTrue(nuts.after { it.withLine(it.lines.single()) }.zeroPriced.isEmpty())

        // 100 / 83 = 1.20, worth 99.60: under 1 %.
        val fine = usd("100").after { it.copy(notes = "x") }
        assertEquals("1.20", fine.lines.single().rate.format())
        assertNull(fine.rateNotice)
    }

    @Test
    fun aPriceEnteredAsZeroIsNeverHeldBack() {
        fun InvoiceEditorState.after(change: (InvoiceEditorState) -> InvoiceEditorState) = change(this).repriced(this)
        fun InvoiceEditorState.free() = zeroPriced.isEmpty() && rateNotice == null && roundingNotes.isEmpty()
        val sample = line("5", "0", 18)
        val export = DocFieldsForm(exportType = app.openbill.core.domain.model.ExportType.EXPORT_WITH_TAX, currency = "USD")
        // Free samples next to a normal line, entered before and after the exchange rate.
        val invoice = InvoiceEditorState(placeOfSupply = "96", dateText = "2026-12-24", fields = export, lines = listOf(line("2", "1000", 18), sample))
            .after { it.copy(fields = it.fields.copy(exchangeRate = "83")) }
            .after { it.withLine(sample.copy(key = "later")) }
        assertEquals(listOf("12.05", "0.00", "0.00"), invoice.lines.map { it.rate.format() })
        assertTrue(invoice.free())
        assertTrue(invoice.after { it.copy(fields = it.fields.copy(currency = "")) }.after { it.copy(notes = "x") }.free())

        // Their return (or a reopened draft) starts from the stored foreign lines, with the rate already set.
        val note = InvoiceEditorState(
            type = app.openbill.core.domain.model.VoucherType.CREDIT_NOTE, placeOfSupply = "96", dateText = "2026-12-24",
            fields = export.copy(exchangeRate = "83"), lines = invoice.lines,
        )
        assertTrue(note.after { it.withLine(sample.copy(quantity = Quantity.of(1))) }.after { it.copy(notes = "x") }.free())
    }

    @Test
    fun foreignCurrencyLinesAreTaxedInRupeesAndRoundTrip() {
        val fx = Quantity.parse("83.25")
        val export = app.openbill.core.domain.model.ExportType.EXPORT_WITH_TAX
        val lines = listOf(line("3", "12.50", 18, discount = "1.50"))
        val charges = listOf(DraftCharge(key = "c1", name = "Freight", amount = Money.parse("10"), basis = ChargeTaxBasis.EXPLICIT_RATE, gstRate = Rate.ofPercent(18), inclusive = false))
        val usd = InvoiceMath.summarize(lines, "27", "27", false, RoundingMode.HALF_UP, charges, export = export)
        val inr = InvoiceMath.summarize(lines, "27", "27", false, RoundingMode.HALF_UP, charges, export = export, exchangeRate = fx)
        // Rule 34: 37.50 USD -> 3,121.88; discount 1.50 USD -> 124.88; taxable 2,997.00; IGST 18% on rupees.
        assertEquals(Money.parse("3121.88"), inr.gross)
        assertEquals(Money.parse("2997.00"), inr.taxable)
        // IGST: 18% of 2,997.00 (539.46) plus 18% of freight 10 USD = 832.50 (149.85).
        assertEquals(Money.parse("689.31"), inr.igst)
        assertEquals(Money.parse("36.00"), usd.taxable)
        val stored = InvoiceMath.toVoucherLines(lines, inr, export = export, exchangeRate = fx) { it.key }
        assertEquals(Money.parse("12.50"), stored[0].foreignRate)
        assertEquals(Money.parse("1040.63"), stored[0].rate)
        assertEquals(Money.parse("2997.00"), stored[0].taxable)
        val storedCharges = InvoiceMath.toVoucherCharges(charges, inr, fx) { it.key }
        assertEquals(Money.parse("832.50"), storedCharges[0].amount)
        assertEquals(Money.parse("10"), storedCharges[0].foreignAmount)
        val rebuilt = InvoiceMath.summarizeStored(stored, "27", "27", Money.ZERO, inr.grandTotal, RoundingMode.HALF_UP, storedCharges, forceInterState = true, exchangeRate = fx)
        assertEquals(inr.gross, rebuilt.gross)
        assertEquals(inr.igst, rebuilt.igst)
        // Reopening the draft gives back the foreign values the user typed.
        assertEquals(Money.parse("12.50"), InvoiceMath.fromVoucherLine(stored[0], null).rate)
        assertEquals(Money.parse("1.50"), InvoiceMath.fromVoucherLine(stored[0], null).discount)
        assertEquals(Money.parse("10"), InvoiceMath.fromVoucherCharge(storedCharges[0]).amount)
        assertEquals(Money.parse("1000"), InvoiceMath.fromInr(Money.parse("83250"), fx))

        // PDF: every line money column is in USD; the totals block stays in rupees.
        val firm = app.openbill.ui.pdf.SampleInvoice.demoFirm("27")
        val at = kotlin.time.Instant.fromEpochMilliseconds(0)
        val voucher = app.openbill.core.domain.model.Voucher(
            id = "v", firmId = firm.id, financialYearId = "fy", type = app.openbill.core.domain.model.VoucherType.SALE,
            date = kotlinx.datetime.LocalDate(2026, 11, 6), placeOfSupplyStateCode = "27", lines = stored,
            total = inr.grandTotal, createdAt = at, updatedAt = at,
            export = app.openbill.core.domain.model.ExportDetails(export, currency = "USD", exchangeRate = fx),
        )
        val doc = app.openbill.ui.invoice.InvoiceDocument.build(voucher, firm, app.openbill.core.domain.model.FirmSettings(firmId = firm.id), null, emptyMap())
        val row = doc.lines.single()
        assertEquals(listOf("USD 12.50", "USD 1.50", "USD 36.00", "USD 6.48", "USD 42.48", "USD 6.48"), listOf(row.rate, row.discount, row.taxable, row.tax, row.amount, row.igst))
        assertEquals("USD 1.50", doc.lineTotals!!.discount)
        assertEquals("USD 36.00", doc.lineTotals!!.taxable)
        assertTrue(doc.totals.any { it.first == "IGST" && it.second.startsWith("₹") })
    }

    @Test
    fun lineDiscountAcceptsAmountOrPercent() {
        assertEquals(Money.parse("25"), LineRules.discountAmount("25", Money.parse("200")))
        assertEquals(Money.parse("20"), LineRules.discountAmount("10%", Money.parse("200")))
        assertEquals(Money.ZERO, LineRules.discountAmount("", Money.parse("200")))
        assertNull(LineRules.discountAmount("abc", Money.parse("200")))
    }

    @Test
    fun lineValidationRejectsBadInput() {
        val (bad, errors) = LineRules.validate(LineForm(description = "", quantity = "0", rate = "x")) { "id" }
        assertNull(bad)
        assertTrue(errors.keys.containsAll(listOf("description", "quantity", "rate")))

        val (tooMuch, e2) = LineRules.validate(LineForm(description = "A", quantity = "1", rate = "100", discount = "150")) { "id" }
        assertNull(tooMuch)
        assertTrue("discount" in e2)

        val (ok, e3) = LineRules.validate(
            LineForm(description = "A", quantity = "2", rate = "50", discount = "10%", gstRate = Rate.ofPercent(18), inclusive = true),
        ) { "new-id" }
        assertNotNull(ok)
        assertTrue(e3.isEmpty())
        assertEquals("new-id", ok.key)
        assertEquals(Money.parse("10"), ok.discount)
        assertEquals(TaxMode.INCLUSIVE, ok.taxMode)
    }

    @Test
    fun percentDiscountSurvivesEditingAndReappliesToNewQuantity() {
        val (first, _) = LineRules.validate(LineForm(description = "Bulb", quantity = "3", rate = "99", discount = "10%")) { "k1" }
        assertNotNull(first)
        assertEquals(Money.parse("29.70"), first.discount)
        assertEquals(Rate.ofPercent(10), first.discountPercent)

        val reopened = LineRules.fromDraft(first)
        assertEquals("10%", reopened.discount)

        val (edited, _) = LineRules.validate(reopened.copy(quantity = "5")) { "unused" }
        assertNotNull(edited)
        assertEquals("k1", edited.key)
        assertEquals(Money.parse("49.50"), edited.discount)
    }

    @Test
    fun amountDiscountHasNoPercent() {
        val (line, _) = LineRules.validate(LineForm(description = "Bulb", quantity = "3", rate = "99", discount = "25")) { "k1" }
        assertNotNull(line)
        assertNull(line.discountPercent)
        assertEquals("25.00", LineRules.fromDraft(line).discount)
    }

    @Test
    fun returnDiscountFollowsTheQuantityUntilTypedByHand() {
        val terms = ReturnTerms(Money.parse("100"), Quantity.of(10), Money.parse("10"), leftQuantity = Quantity.of(7), leftDiscount = Money.parse("7.01"))
        val line = line("7", "100", 18, discount = "7.01")
        val form = LineRules.asReturn(LineRules.fromDraft(line), line, terms)
        val three = LineRules.withQuantity(LineRules.withQuantity(form, ""), "3")
        assertEquals("3.00", three.discount)
        assertEquals("7.01", LineRules.withQuantity(three, "7").discount, "all that is left takes the rest")
        assertEquals("5", LineRules.withQuantity(three.copy(discount = "5"), "2").discount, "typed by hand")
        assertEquals("7.01", LineRules.withQuantity(LineRules.fromDraft(line), "3").discount, "not a return")

        val freeOnly = LineRules.withQuantity(form, "0").copy(freeQuantity = "2")
        assertEquals(emptyMap(), LineRules.validate(freeOnly) { "k" }.second)
        assertTrue("quantity" in LineRules.validate(freeOnly.copy(returnTerms = null)) { "k" }.second, "only on a return")
        assertTrue("quantity" in LineRules.validate(freeOnly.copy(freeQuantity = "")) { "k" }.second)
    }

    private fun charge(amount: String, basis: ChargeTaxBasis, gst: Int = 0, inclusive: Boolean = false) =
        DraftCharge("c", "Freight", Money.parse(amount), basis, Rate.ofPercent(gst), inclusive)

    @Test
    fun nonTaxableChargeAddsToTotalWithoutTax() {
        val s = InvoiceMath.summarize(listOf(line("1", "1000", 18)), "27", "27", true, RoundingMode.HALF_UP, listOf(charge("50", ChargeTaxBasis.NON_TAXABLE)))
        assertEquals(Money.parse("180"), s.totalTax)
        assertEquals(Money.parse("1230"), s.grandTotal)
    }

    @Test
    fun explicitRateChargeAddsTaxAndPersistsReconciled() {
        val lines = listOf(line("1", "1000", 5))
        val charges = listOf(charge("100", ChargeTaxBasis.EXPLICIT_RATE, 18))
        val s = InvoiceMath.summarize(lines, "27", "27", true, RoundingMode.HALF_UP, charges)
        assertEquals(Money.parse("68"), s.totalTax) // 50 + 18
        assertEquals(Money.parse("1168"), s.grandTotal)
        assertEquals(Money.parse("9"), s.cgst - Money.parse("25"))
        val stored = InvoiceMath.toVoucherCharges(charges, s) { it.key }
        assertEquals(Money.parse("118"), stored[0].total)
        val rebuilt = InvoiceMath.summarizeStored(InvoiceMath.toVoucherLines(lines, s) { it.key }, "27", "27", s.roundOff, s.grandTotal, RoundingMode.HALF_UP, stored)
        assertEquals(s.cgst, rebuilt.cgst)
        assertEquals(s.totalTax, rebuilt.totalTax)
    }

    @Test
    fun principalSupplyChargeFollowsLineRate() {
        val s = InvoiceMath.summarize(listOf(line("1", "1000", 12)), "27", "29", true, RoundingMode.HALF_UP, listOf(charge("100", ChargeTaxBasis.PRINCIPAL_SUPPLY)))
        assertEquals(Money.parse("132"), s.igst) // 120 + 12
        assertEquals(Money.parse("1232"), s.grandTotal)
    }

    @Test
    fun serialTrackedLinesNeedOneSerialPerUnitAndBatchLinesABatch() {
        val base = LineForm(description = "Phone", quantity = "2", rate = "100", trackSerial = true)
        assertTrue(LineRules.validate(base.copy(serials = "A1"), { "k" }).second.containsKey("serials"))
        val (line, errors) = LineRules.validate(base.copy(serials = "A1, A2"), { "k" })
        assertTrue(errors.isEmpty())
        assertEquals(listOf("A1", "A2"), line!!.serialNumbers)
        val batch = LineForm(description = "Syrup", quantity = "1", rate = "10", trackBatch = true)
        assertTrue(LineRules.validate(batch, { "k" }).second.containsKey("batch"))
        assertEquals("B7", LineRules.validate(batch.copy(batchNumber = "B7"), { "k" }).first!!.batchNumber)
    }

    @Test
    fun inventoryRoutesSurviveTheirKeys() {
        val routes = listOf(
            app.openbill.ui.nav.Route.InvoiceEditor(null, app.openbill.core.domain.model.VoucherType.PURCHASE),
            app.openbill.ui.nav.Route.InvoiceEditor(null, app.openbill.core.domain.model.VoucherType.DEBIT_NOTE, returnOf = "v1"),
            app.openbill.ui.nav.Route.InvoiceEditor("d1"),
            app.openbill.ui.nav.Route.StockSummary(lowOnly = true),
            app.openbill.ui.nav.Route.ItemStock("i1"),
            app.openbill.ui.nav.Route.StockEntry("i1", transfer = true),
            app.openbill.ui.nav.Route.StockEntry(null, transfer = false),
            app.openbill.ui.nav.Route.BarcodeLabels(listOf("a", "b")),
            app.openbill.ui.nav.Route.Purchases,
            app.openbill.ui.nav.Route.Godowns,
        )
        routes.forEach { assertEquals(it, app.openbill.ui.nav.Route.fromKey(it.key)) }
    }
}
