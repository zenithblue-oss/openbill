package app.openbill.core.domain.usecase

import app.openbill.core.domain.fake.InMemoryVoucherRepository
import app.openbill.core.domain.model.Returns
import app.openbill.core.domain.model.Voucher
import app.openbill.core.domain.model.VoucherCharge
import app.openbill.core.domain.model.VoucherLine
import app.openbill.core.domain.model.VoucherStatus
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.model.Money
import app.openbill.core.model.Quantity
import app.openbill.core.model.Rate
import app.openbill.core.model.RoundingMode
import app.openbill.core.tax.ChargeTaxBasis
import app.openbill.core.tax.TaxMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate

class ReturnsTest {
    private val at = Instant.fromEpochMilliseconds(1_700_000_000_000)
    private val repo = InMemoryVoucherRepository()
    private var seq = 0
    private fun id() = "id-${seq++}"

    private fun line(id: String, item: String?, qty: Long, rate: Long, source: String? = null, free: Long = 0, discount: Long = 0) = VoucherLine(
        id = id, lineNumber = 1, itemId = item, description = item ?: "Fitting service", quantity = Quantity.of(qty), rate = Money.of(rate),
        freeQuantity = Quantity.of(free), discount = Money.of(discount), total = Money.of(rate * qty - discount), sourceLineId = source,
    )

    private fun voucher(id: String, type: VoucherType, vararg lines: VoucherLine, ref: String? = null) = Voucher(
        id = id, firmId = "f", financialYearId = "fy", type = type, date = LocalDate(2026, 5, 1), partyId = "p", referenceVoucherId = ref,
        placeOfSupplyStateCode = "27", lines = lines.mapIndexed { i, l -> l.copy(lineNumber = i + 1) },
        total = Money.of(lines.sumOf { it.total.paise }), createdAt = at, updatedAt = at,
    )

    private suspend fun post(v: Voucher): Voucher {
        repo.saveDraft(v)
        return repo.post(v.id, at)
    }

    private suspend fun left(invoice: Voucher) = Returns.remainingLines(invoice, repo.observeConversions(invoice.id).first(), ::id)

    private fun List<VoucherLine>?.quantities() = this?.map { it.sourceLineId to it.quantity.scaledUnits / 10_000 }

    @Test
    fun aReturnTakesBackOnlyWhatIsLeft(): Unit = runBlocking {
        for ((sale, note) in listOf(VoucherType.SALE to VoucherType.CREDIT_NOTE, VoucherType.PURCHASE to VoucherType.DEBIT_NOTE)) {
            val inv = post(voucher("inv-$sale", sale, line("b-$sale", "bolt", 10, 10_000), line("s-$sale", null, 1, 50_000)))
            // Posted before returns stored their invoice line: it holds the line of the order the invoice came from.
            post(voucher("old-$sale", note, line("o-$sale", "bolt", 3, 10_000, source = "order-line"), ref = inv.id))
            assertEquals(listOf<Pair<String?, Long>>("b-$sale" to 7L, "s-$sale" to 1L), left(inv).quantities())

            repo.saveDraft(voucher("all-$sale", note, line("a1-$sale", "bolt", 10, 10_000, "b-$sale"), line("a2-$sale", null, 1, 50_000, "s-$sale"), ref = inv.id))
            val refused = assertFailsWith<IllegalArgumentException> { repo.post("all-$sale", at) }
            assertTrue("at most 7 can be returned, not 10" in refused.message.orEmpty(), refused.message)
            assertEquals(VoucherStatus.DRAFT, repo.findVoucher("all-$sale")!!.status)

            // The same draft, edited to what is left.
            post(voucher("all-$sale", note, *left(inv)!!.map { it.copy(total = Money.of(it.rate.paise * it.quantity.scaledUnits / 10_000)) }.toTypedArray(), ref = inv.id))
            assertNull(left(inv), "nothing is left")
        }
    }

    @Test
    fun aCancelledReturnGivesItsQuantityBackAndIsCheckedAgainOnRestore(): Unit = runBlocking {
        val inv = post(voucher("inv", VoucherType.SALE, line("l", "bolt", 10, 10_000)))
        post(voucher("r1", VoucherType.CREDIT_NOTE, line("r1-l", "bolt", 6, 10_000, "l"), ref = "inv"))
        repo.saveDraft(voucher("r2", VoucherType.CREDIT_NOTE, line("r2-l", "bolt", 6, 10_000, "l"), ref = "inv"))
        assertFailsWith<IllegalArgumentException>("the second of two drafts") { repo.post("r2", at) }

        repo.cancel("r1", "wrong", at)
        assertEquals(listOf<Pair<String?, Long>>("l" to 10L), left(inv).quantities())
        repo.post("r2", at)
        assertFailsWith<IllegalArgumentException> { repo.restoreCancelled("r1", "wrong", "back", at) }
        repo.cancel("r2", "wrong", at)
        assertEquals(VoucherStatus.POSTED, repo.restoreCancelled("r1", "wrong", "back", at).status)
    }

    @Test
    fun linesOfOneItemKeepTheirOwnQuantityFreeUnitsDiscountAndSerials(): Unit = runBlocking {
        val inv = post(
            voucher(
                "inv", VoucherType.SALE, line("a", "phone", 2, 10_000, discount = 1_001).copy(serialNumbers = listOf("S1", "S2")),
                line("b", "phone", 5, 8_000, free = 2).copy(batchNumber = "B2"),
            ),
        )
        // Added by hand without a link: the line with the same rate and batch takes it.
        post(voucher("r1", VoucherType.CREDIT_NOTE, line("r1-l", "phone", 4, 8_000, free = 1).copy(batchNumber = "B2"), ref = "inv"))
        post(voucher("r2", VoucherType.CREDIT_NOTE, line("r2-l", "phone", 1, 10_000, "a", discount = 501).copy(serialNumbers = listOf("S1")), ref = "inv"))
        val (a, b) = left(inv)!!
        assertEquals(Quantity.of(1), a.quantity)
        assertEquals(Money.of(500), a.discount, "the discount not given back yet")
        assertEquals(listOf("S2"), a.serialNumbers)
        assertEquals(listOf(Quantity.of(1), Quantity.of(1)), listOf(b.quantity, b.freeQuantity))
        assertEquals("B2", b.batchNumber)

        repo.saveDraft(voucher("r3", VoucherType.CREDIT_NOTE, line("r3-l", "phone", 2, 100, "a"), ref = "inv"))
        assertFailsWith<IllegalArgumentException>("the other line's quantity does not help") { repo.post("r3", at) }
        repo.saveDraft(voucher("r4", VoucherType.CREDIT_NOTE, line("r4-l", "phone", 1, 100, "b", free = 2), ref = "inv"))
        assertFailsWith<IllegalArgumentException>("free units count") { repo.post("r4", at) }
    }

    @Test
    fun aPriceCorrectionIsLimitedByTheInvoiceTotalOnly(): Unit = runBlocking {
        post(voucher("inv", VoucherType.SALE, line("l", "bolt", 10, 10_000)))
        fun correction(id: String, amount: Long) = voucher(id, VoucherType.CREDIT_NOTE, line("$id-l", null, 1, amount).copy(description = "Price correction"), ref = "inv")
        post(correction("c1", 30_000))
        repo.saveDraft(correction("c2", 70_001))
        assertFailsWith<IllegalArgumentException> { repo.post("c2", at) }
        post(correction("c3", 70_000))
        repo.saveDraft(voucher("nut", VoucherType.CREDIT_NOTE, line("n", "nut", 1, 0), ref = "inv"))
        assertFailsWith<IllegalArgumentException>("an item that was never invoiced") { repo.post("nut", at) }
        // Without an invoice there is nothing to compare with.
        post(voucher("free", VoucherType.CREDIT_NOTE, line("f", "nut", 1, 100)))
    }

    @Test
    fun aCancelledInvoiceAndAPostedReturnExcludeEachOther(): Unit = runBlocking {
        for ((sale, note) in listOf(VoucherType.SALE to VoucherType.CREDIT_NOTE, VoucherType.PURCHASE to VoucherType.DEBIT_NOTE)) {
            val inv = "inv-$sale"
            post(voucher(inv, sale, line("l-$sale", "bolt", 10, 10_000)))
            fun note(id: String) = voucher("$id-$sale", note, line("$id-$sale-l", "bolt", 3, 10_000, "l-$sale"), ref = inv)
            val posted = post(note("r"))
            repo.saveDraft(note("draft"))

            val refused = assertFailsWith<IllegalArgumentException> { repo.cancel(inv, "wrong", at) }
            assertTrue("cancel ${posted.number} first" in refused.message.orEmpty(), refused.message)
            repo.cancel(posted.id, "wrong", at)
            repo.cancel(inv, "wrong", at)

            assertTrue("is cancelled" in assertFailsWith<IllegalArgumentException> { repo.post("draft-$sale", at) }.message.orEmpty())
            assertFailsWith<IllegalArgumentException> { repo.restoreCancelled(posted.id, "wrong", "back", at) }
            repo.restoreCancelled(inv, "wrong", "back", at)
            repo.restoreCancelled(posted.id, "wrong", "back", at)
        }
    }

    @Test
    fun theDiscountFollowsTheReturnedQuantityAndTheLastPartTakesTheRest(): Unit = runBlocking {
        val inv = post(voucher("inv", VoucherType.SALE, line("l", "bolt", 3, 10_000, discount = 1_000)))
        suspend fun returns() = repo.observeConversions("inv").first()
        fun part(id: String, discount: Long) = line(id, "bolt", 1, 10_000, "l", discount = discount)
        for ((id, discount) in listOf("r1" to 333L, "r2" to 333L, "r3" to 334L)) {
            assertEquals(Money.of(discount), Returns.terms(inv, returns(), "l")!!.discountFor(Quantity.of(1)), id)
            assertTrue(Returns.keepsPrice(inv, returns(), part("$id-l", discount)))
            assertFalse(Returns.keepsPrice(inv, returns(), part("$id-l", 0)), "crediting the discount too is a price change")
            assertFalse(Returns.keepsPrice(inv, returns(), part("$id-l", discount).copy(rate = Money.of(10_001))))
            assertFalse(Returns.keepsPrice(inv, returns(), part("$id-l", discount).copy(sourceLineId = null)))
            assertFalse(Returns.keepsPrice(inv, returns(), part("$id-l", discount).copy(taxMode = TaxMode.INCLUSIVE)))
            assertFalse(Returns.keepsPrice(inv, returns(), part("$id-l", discount).copy(taxRate = Rate.ofPercent(18))))
            post(voucher(id, VoucherType.CREDIT_NOTE, part("$id-l", discount), ref = "inv"))
        }
        assertNull(Returns.terms(inv, returns(), "other"))
    }

    @Test
    fun partReturnsAddUpToTheRoundedInvoice() {
        fun doc(id: String, type: VoucherType, exact: Long, total: Long, lines: Int = 1) = voucher(
            id, type, *Array(lines) { line("$id-$it", null, 1, exact) },
        ).copy(total = Money.of(total), roundOff = Money.of(total - exact), status = VoucherStatus.POSTED, number = id, postedAt = at)

        fun rupee(m: Money) = m.roundToRupee(RoundingMode.HALF_UP)

        fun parts(count: Int, exact: Long, invoice: Voucher): List<Long> {
            val posted = mutableListOf<Voucher>()
            repeat(count) { posted += doc("r$it", VoucherType.CREDIT_NOTE, exact, Returns.total(invoice, posted, Money.of(exact), ::rupee).paise) }
            assertTrue(posted.all { it.roundOff > Money.of(-100) && it.roundOff < Money.of(100) }, "never a whole rupee of round-off")
            return posted.map { it.total.paise }
        }

        // 118.80 billed as 119 in parts of 39.60; the second invoice also has 0.10 that is kept.
        assertEquals(listOf(4_000L, 3_900L, 4_000L), parts(3, 3_960, doc("i1", VoucherType.SALE, 11_880, 11_900)))
        assertEquals(listOf(4_000L, 3_900L, 4_000L), parts(3, 3_960, doc("i2", VoucherType.SALE, 11_890, 11_900, lines = 2)))
        // 118.20 billed as 118 in parts of 39.40.
        assertEquals(listOf(3_900L, 4_000L, 3_900L), parts(3, 3_940, doc("i3", VoucherType.SALE, 11_820, 11_800)))
        // Many small parts neither run ahead of the invoice nor stop before its end.
        assertEquals(listOf(100L, 0L, 100L, 0L, 100L, 100L, 0L, 100L, 0L, 100L), parts(10, 60, doc("i4", VoucherType.SALE, 600, 600)))
        assertEquals(10_500L, parts(10, 1_050, doc("i5", VoucherType.SALE, 10_500, 10_500)).sum())

        // 60 lines: a 1.00 bag kept back is not rounding, 0.40 of paisa differences is.
        val long = doc("i7", VoucherType.SALE, 118_100, 118_100, lines = 60)
        assertEquals(Money.of(118_000), Returns.total(long, emptyList(), Money.of(118_000), ::rupee))
        assertEquals(Money.of(100), Returns.total(long, listOf(doc("b1", VoucherType.CREDIT_NOTE, 118_000, 118_000)), Money.of(100), ::rupee))
        val drifted = doc("i8", VoucherType.SALE, 118_060, 118_100, lines = 60)
        assertEquals(Money.of(59_100), Returns.total(drifted, listOf(doc("b2", VoucherType.CREDIT_NOTE, 59_000, 59_000)), Money.of(59_020), ::rupee))

        val invoice = doc("i6", VoucherType.SALE, 11_880, 11_900)
        assertEquals(Money.of(20_000), Returns.total(invoice, emptyList(), Money.of(19_960), ::rupee), "too much is left for posting to refuse")
    }

    @Test
    fun aDuplicatedReturnStaysLimitedByItsInvoice(): Unit = runBlocking {
        post(voucher("inv", VoucherType.SALE, line("l", "bolt", 10, 10_000)))
        val note = post(voucher("cn", VoucherType.CREDIT_NOTE, line("cn-l", "bolt", 10, 10_000, "l"), ref = "inv"))
        val copy = note.duplicateAsDraft("copy", note.date, "fy", { "copy-$it" }, at)
        assertEquals("inv", copy.referenceVoucherId)
        assertEquals("l", copy.lines.single().sourceLineId)
        repo.saveDraft(copy)
        assertFailsWith<IllegalArgumentException> { repo.post("copy", at) }
        // A note without an invoice is a document like any other.
        val loose = post(voucher("loose", VoucherType.CREDIT_NOTE, line("loose-l", "bolt", 1, 100)))
        post(loose.duplicateAsDraft("loose-2", loose.date, "fy", { "loose-2-$it" }, at))
    }

    private fun freight(id: String, taxable: Long, percent: Int, tax: Long = taxable * percent / 100, sortOrder: Int = 0) = VoucherCharge(
        id = id, name = "Freight $percent", amount = Money.of(taxable), taxRate = Rate.ofPercent(percent), taxAmount = Money.of(tax),
        total = Money.of(taxable + tax), sortOrder = sortOrder, taxBasis = ChargeTaxBasis.EXPLICIT_RATE,
    )

    @Test
    fun aReturnOfOnlyAChargePostsAndAnEmptyOneDoesNot(): Unit = runBlocking {
        for ((sale, note) in listOf(VoucherType.SALE to VoucherType.CREDIT_NOTE, VoucherType.PURCHASE to VoucherType.DEBIT_NOTE)) {
            post(voucher("inv-$sale", sale, line("l-$sale", "bolt", 10, 10_000)).copy(charges = listOf(freight("c-$sale", 10_000, 18)), total = Money.of(111_800)))
            post(voucher("goods-$sale", note, line("g-$sale", "bolt", 10, 10_000, "l-$sale"), ref = "inv-$sale"))

            repo.saveDraft(voucher("empty-$sale", note, ref = "inv-$sale"))
            val refused = assertFailsWith<IllegalArgumentException> { PostVoucher(repo)("empty-$sale", at) }
            assertTrue("at least one line" in refused.message.orEmpty(), refused.message)

            repo.saveDraft(voucher("freight-$sale", note, ref = "inv-$sale").copy(charges = listOf(freight("f-$sale", 10_000, 18)), total = Money.of(11_800)))
            assertEquals(VoucherStatus.POSTED, PostVoucher(repo)("freight-$sale", at).status)
        }
    }

    @Test
    fun aReturnKeepsTheCustomerReverseChargeAndChargesOfItsInvoice() {
        val inv = voucher("inv", VoucherType.SALE, line("l", "bolt", 10, 10_000))
            .copy(reverseCharge = true, charges = listOf(freight("c1", 10_000, 18), freight("c2", 100_000, 5, sortOrder = 1)))
        fun note(vararg charges: VoucherCharge) =
            voucher("r", VoucherType.CREDIT_NOTE, line("r-l", "bolt", 1, 10_000, "l"), ref = "inv").copy(reverseCharge = true, charges = charges.toList())
        fun posted(v: Voucher) = v.copy(id = "old", status = VoucherStatus.POSTED, number = "CN-1", postedAt = at)

        assertTrue(Returns.keepsInvoice(inv, emptyList(), note()))
        assertFalse(Returns.keepsInvoice(inv, emptyList(), note().copy(partyId = "other")), "another customer")
        assertFalse(Returns.keepsInvoice(inv, emptyList(), note().copy(partyId = null)), "no customer")
        assertTrue(Returns.keepsInvoice(inv.copy(partyId = null), emptyList(), note()), "a counter sale has none")
        assertFalse(Returns.keepsInvoice(inv, emptyList(), note().copy(reverseCharge = false)), "GST the customer never paid us")

        // Billed: 100.00 + 18.00 and 1,000.00 + 50.00, so 1,100.00 + 68.00.
        assertTrue(Returns.keepsInvoice(inv, emptyList(), note(freight("a", 10_000, 18), freight("b", 100_000, 5, sortOrder = 1))))
        assertFalse(Returns.keepsInvoice(inv, emptyList(), note(freight("a", 110_000, 18))), "198.00 GST")
        val first = posted(note(freight("a", 10_000, 18)))
        assertTrue(Returns.keepsInvoice(inv, listOf(first), note(freight("b", 100_000, 5))))
        assertFalse(Returns.keepsInvoice(inv, listOf(first), note(freight("b", 30_000, 18))), "54.00 GST, 50.00 left")

        // 50.00 with 18 % is 42.37 + 7.63; each half is 21.19 + 3.81.
        val fifty = inv.copy(charges = listOf(freight("c", 4_237, 18, tax = 763)))
        val half = freight("h", 2_119, 18, tax = 381)
        assertTrue(Returns.keepsInvoice(fifty, listOf(posted(note(half))), note(half)))
        assertFalse(Returns.keepsInvoice(fifty, listOf(posted(note(half))), note(freight("h", 2_121, 18, tax = 381))), "more than rounding")
    }

    @Test
    fun freightIsCreditedAfterTheGoodsAndFreeUnitsComeBackAlone(): Unit = runBlocking {
        // 1,000 of goods and 100 of freight.
        val inv = post(voucher("inv", VoucherType.SALE, line("l", "bolt", 10, 10_000, free = 2)).copy(total = Money.of(110_000)))
        suspend fun returns() = repo.observeConversions("inv").first()
        post(voucher("goods", VoucherType.CREDIT_NOTE, line("g", "bolt", 10, 10_000, "l"), ref = "inv"))

        val free = left(inv)!!.single()
        assertEquals(listOf(Quantity.of(0), Quantity.of(2)), listOf(free.quantity, free.freeQuantity))
        repo.saveDraft(voucher("free", VoucherType.CREDIT_NOTE, free.copy(total = Money.ZERO), ref = "inv"))
        assertEquals(VoucherStatus.POSTED, PostVoucher(repo)("free", at).status)

        assertNull(left(inv))
        assertEquals(Money.of(10_000), Returns.valueLeft(inv, returns()))
        post(voucher("freight", VoucherType.CREDIT_NOTE, line("f", null, 1, 10_000).copy(description = "Freight"), ref = "inv"))
        assertEquals(Money.ZERO, Returns.valueLeft(inv, returns()))
    }
}
