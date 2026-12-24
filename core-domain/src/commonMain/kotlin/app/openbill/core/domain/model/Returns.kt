package app.openbill.core.domain.model

import app.openbill.core.model.Money
import app.openbill.core.model.Quantity
import app.openbill.core.model.Rounding
import app.openbill.core.model.RoundingMode

/** A credit or debit note made from an invoice or bill. */
fun Voucher.isReturn(): Boolean = referenceVoucherId != null && (type == VoucherType.CREDIT_NOTE || type == VoucherType.DEBIT_NOTE)

/**
 * What a return of one invoice line keeps, in the document's currency: its [rate], and its [discount] in
 * proportion to the returned part of [quantity]. The part that takes all of [leftQuantity] takes all of [leftDiscount].
 */
data class ReturnTerms(val rate: Money, val quantity: Quantity, val discount: Money, val leftQuantity: Quantity, val leftDiscount: Money) {
    fun discountFor(returned: Quantity): Money = if (returned >= leftQuantity) leftDiscount else minOf(leftDiscount, share(returned))

    /** True when [discount] was not changed by hand; the plain share stays valid after another return changed what is left. */
    fun keeps(returned: Quantity, discount: Money): Boolean = discount == discountFor(returned) || discount == share(returned)

    private fun share(returned: Quantity): Money = when {
        returned >= quantity -> discount
        returned.scaledUnits <= 0L -> Money.ZERO
        else -> Money.of(Rounding.multiplyDivide(discount.paise, returned.scaledUnits, quantity.scaledUnits, RoundingMode.HALF_UP))
    }
}

/**
 * Returns against an invoice or bill: a credit note for a sale, a debit note for a purchase, linked
 * by [Voucher.referenceVoucherId]. Each returned line names the invoice line in
 * [VoucherLine.sourceLineId]. Only posted returns count, so a cancelled one gives its quantity back.
 */
object Returns {
    private class Taken(var billed: Long = 0L, var free: Long = 0L, var discount: Long = 0L, var foreignDiscount: Long = 0L)

    /**
     * What is left to return on [invoice] after the posted [returns]: lines keep their price and tax, take the
     * remaining quantity, discount and serial numbers, and link back. Null when nothing is left.
     */
    fun remainingLines(invoice: Voucher, returns: List<Voucher>, newId: () -> String): List<VoucherLine>? {
        val posted = posted(returns)
        val taken = taken(invoice, posted)
        val serials = posted.flatMap { it.lines }.flatMap { l -> l.serialNumbers.map { l.itemId to it.trim() } }.toSet()
        // The discount not given back yet, so that the parts add up to the whole line.
        fun discountLeft(whole: Money, used: Long, rate: Money, quantity: Long) = Money.of(
            (whole.paise - used).coerceIn(0L, value(rate, quantity)),
        )
        return invoice.lines.sortedBy { it.lineNumber }.mapNotNull { l ->
            val t = taken.getValue(l.id)
            val billed = maxOf(0L, l.quantity.scaledUnits - t.billed)
            val free = maxOf(0L, l.freeQuantity.scaledUnits - t.free)
            if (billed + free == 0L) return@mapNotNull null
            l.copy(
                id = newId(), quantity = Quantity.ofScaledUnits(billed), freeQuantity = Quantity.ofScaledUnits(free), sourceLineId = l.id,
                discount = discountLeft(l.discount, t.discount, l.rate, billed),
                foreignDiscount = l.foreignDiscount?.let { discountLeft(it, t.foreignDiscount, l.foreignRate ?: l.rate, billed) },
                serialNumbers = l.serialNumbers.filterNot { (l.itemId to it.trim()) in serials },
            )
        }.mapIndexed { i, l -> l.copy(lineNumber = i + 1) }.ifEmpty { null }
    }

    /** The terms of the [invoice] line a return line takes back; null for a line that names none. */
    fun terms(invoice: Voucher, returns: List<Voucher>, sourceLineId: String?): ReturnTerms? {
        val line = invoice.lines.firstOrNull { it.id == sourceLineId } ?: return null
        val left = remainingLines(invoice, returns) { line.id }?.firstOrNull { it.sourceLineId == line.id }
        return ReturnTerms(
            rate = line.foreignRate ?: line.rate, quantity = line.quantity, discount = line.foreignDiscount ?: line.discount,
            leftQuantity = left?.quantity ?: Quantity.of(0), leftDiscount = left?.let { it.foreignDiscount ?: it.discount } ?: Money.ZERO,
        )
    }

    /** True when a return [line] credits the invoice line at its own price and discount, so nobody set a price. */
    fun keepsPrice(invoice: Voucher, returns: List<Voucher>, line: VoucherLine): Boolean {
        val source = invoice.lines.firstOrNull { it.id == line.sourceLineId && it.itemId == line.itemId } ?: return false
        if (line.rate != source.rate || line.foreignRate != source.foreignRate) return false
        if (line.taxMode != source.taxMode || line.taxRate != source.taxRate) return false
        // The stored rupee discount must be the foreign one converted.
        val foreign = line.foreignDiscount
        if ((foreign == null) != (source.foreignDiscount == null)) return false
        val rate = invoice.exchangeRate
        if (foreign != null && (rate == null || line.discount.paise != value(foreign, rate.scaledUnits))) return false
        return terms(invoice, returns, source.id)?.keeps(line.quantity, foreign ?: line.discount) == true
    }

    /**
     * True when [voucher] credits nothing but what [invoice] billed: the same customer and reverse charge, its lines at
     * [keepsPrice], and charges at the invoice's charge rates up to the value and tax that [returns] left.
     * Quantities are checked by [requireWithin].
     */
    fun keepsInvoice(invoice: Voucher, returns: List<Voucher>, voucher: Voucher): Boolean {
        fun rates(v: Voucher) = v.charges.flatMap { c -> c.portions.map { it.taxRate }.ifEmpty { listOf(c.taxRate) } }
        // Freight can also have been credited with a custom line.
        fun custom(v: Voucher) = v.lines.filter { l -> invoice.lines.none { it.id == l.sourceLineId || sameGoods(it, l) } }
        val earlier = posted(returns)
        // Freight returned in parts is rounded in each of them: one paisa per returned charge.
        val slack = (earlier + voucher).sumOf { it.charges.size }
        fun fits(ofCharge: (VoucherCharge) -> Money, ofLine: (VoucherLine) -> Money): Boolean {
            val used = earlier.sumOf { v -> v.charges.sumOf { ofCharge(it).paise } + custom(v).sumOf { ofLine(it).paise } }
            return used + voucher.charges.sumOf { ofCharge(it).paise } <= invoice.charges.sumOf { ofCharge(it).paise } + slack
        }
        return (invoice.partyId == null || voucher.partyId == invoice.partyId) &&
            voucher.reverseCharge == invoice.reverseCharge &&
            voucher.exchangeRate == invoice.exchangeRate &&
            voucher.lines.all { keepsPrice(invoice, returns, it) } &&
            rates(invoice).containsAll(rates(voucher)) &&
            (voucher.charges.isEmpty() || (fits({ it.taxableValue }, { it.taxable }) && fits({ it.taxAmount }, { it.tax })))
    }

    /** Refuses to cancel [invoice] under its posted [returns]: they would keep their stock and credit with nothing to take back. */
    fun requireNoneFor(invoice: Voucher, returns: List<Voucher>) {
        val standing = posted(returns)
        require(standing.isEmpty()) {
            "${invoice.number ?: "This document"} has a posted return: cancel ${standing.joinToString { it.number ?: it.id }} first"
        }
    }

    /** What the posted [returns] have not credited yet: more than zero after all goods came back when freight was billed too. */
    fun valueLeft(invoice: Voucher, returns: List<Voucher>): Money =
        Money.of(maxOf(0L, invoice.total.paise - posted(returns).sumOf { it.total.paise }))

    /**
     * The total of a return worth [exact] before round-off. Rounding every part on its own would drift from the
     * invoice, so [round] applies to all returned so far and this one takes the difference (which can be zero for a
     * few paise); the return that uses up the invoice's value credits exactly what is left. A return worth more than
     * what is left is only rounded: [requireWithin] refuses it.
     */
    fun total(invoice: Voucher, returns: List<Voucher>, exact: Money, round: (Money) -> Money): Money {
        val posted = posted(returns)
        val left = valueLeft(invoice, posted)
        val exactReturned = posted.sumOf { beforeRoundOff(it) }
        val exactLeft = beforeRoundOff(invoice) - exactReturned
        // Tax is rounded to the paisa on every line of every document.
        val slack = invoice.lines.size * (posted.size + 2L)
        return when {
            exact.paise > exactLeft + slack -> round(exact)
            // Capped, so that a cheap item still out is not taken for rounding.
            exact.paise >= exactLeft - minOf(slack, 49L) -> left
            else -> Money.of((round(Money.of(exactReturned + exact.paise)).paise - posted.sumOf { it.total.paise }).coerceIn(0L, left.paise))
        }
    }

    /**
     * Refuses to post [voucher] when [invoice] is cancelled, when it returns more of a line than [invoice] has left after the posted [returns], or
     * credits more than the invoice total. A line for something else than goods of the invoice (a price correction
     * typed by hand) has no quantity limit, only the total; an item that is not on the invoice cannot be returned.
     */
    fun requireWithin(invoice: Voucher, returns: List<Voucher>, voucher: Voucher) {
        if (invoice.type != VoucherType.SALE && invoice.type != VoucherType.PURCHASE) return
        val name = invoice.number ?: "the invoice"
        require(invoice.status != VoucherStatus.CANCELLED) { "$name is cancelled, so nothing can be returned against it" }
        val others = posted(returns).filter { it.id != voucher.id }
        voucher.lines.firstOrNull { l -> l.itemId != null && invoice.lines.none { it.itemId == l.itemId } }?.let {
            throw IllegalArgumentException("${it.description} is not on $name, so it cannot be returned against it")
        }
        val before = taken(invoice, others)
        val after = taken(invoice, others + voucher)
        for (l in invoice.lines) {
            val old = before.getValue(l.id)
            val new = after.getValue(l.id)
            // Data from before this check, or from two offline devices, may be over already: only this return's own excess is refused.
            requireLeft(l.description, name, "", l.quantity.scaledUnits, old.billed, new.billed)
            requireLeft(l.description, name, " free", l.freeQuantity.scaledUnits, old.free, new.free)
        }
        val credited = Money.of(others.sumOf { it.total.paise })
        require(voucher.total == Money.ZERO || credited + voucher.total <= invoice.total) {
            "$name is for ${invoice.total.formatInr()} and ${credited.formatInr()} is already credited; " +
                "at most ${valueLeft(invoice, others).formatInr()} is left, not ${voucher.total.formatInr()}"
        }
    }

    private fun requireLeft(description: String, name: String, kind: String, invoiced: Long, old: Long, new: Long) {
        fun text(units: Long) = Quantity.ofScaledUnits(units).format()
        require(new <= maxOf(invoiced, old)) {
            "$description: ${text(invoiced)}$kind on $name and ${text(old)} already returned; at most ${text(maxOf(0L, invoiced - old))} can be returned, not ${text(new - old)}"
        }
    }

    private fun posted(returns: List<Voucher>) = returns.filter {
        it.deletedAt == null && it.status == VoucherStatus.POSTED && (it.type == VoucherType.CREDIT_NOTE || it.type == VoucherType.DEBIT_NOTE)
    }

    private fun value(rate: Money, scaledUnits: Long): Long = Rounding.multiplyDivide(rate.paise, scaledUnits, 10_000L, RoundingMode.HALF_UP)

    private fun beforeRoundOff(v: Voucher): Long = v.total.paise - v.roundOff.paise

    /** Returned quantity and discount per invoice line id. */
    private fun taken(invoice: Voucher, returns: List<Voucher>): Map<String, Taken> {
        val taken = invoice.lines.associate { it.id to Taken() }
        val (linked, unlinked) = returns.flatMap { it.lines }.partition { l -> invoice.lines.any { it.id == l.sourceLineId && it.itemId == l.itemId } }
        fun add(id: String, line: VoucherLine, billed: Long, free: Long, withDiscount: Boolean) {
            val t = taken.getValue(id)
            t.billed += billed
            t.free += free
            if (withDiscount) {
                t.discount += line.discount.paise
                t.foreignDiscount += line.foreignDiscount?.paise ?: 0L
            }
        }
        linked.forEach { add(it.sourceLineId!!, it, it.quantity.scaledUnits, it.freeQuantity.scaledUnits, withDiscount = true) }
        // Lines added by hand, and returns from before the link was stored: fill the invoice's lines of the same goods in turn.
        for (l in unlinked) {
            var billed = l.quantity.scaledUnits
            var free = l.freeQuantity.scaledUnits
            val same = invoice.lines.filter { sameGoods(it, l) }.sortedByDescending { it.batchNumber == l.batchNumber && it.rate == l.rate }
            same.forEachIndexed { i, s ->
                val t = taken.getValue(s.id)
                val last = i == same.lastIndex
                val b = if (last) billed else minOf(billed, maxOf(0L, s.quantity.scaledUnits - t.billed))
                val f = if (last) free else minOf(free, maxOf(0L, s.freeQuantity.scaledUnits - t.free))
                add(s.id, l, b, f, withDiscount = i == 0)
                billed -= b
                free -= f
            }
        }
        return taken
    }

    private fun sameGoods(a: VoucherLine, b: VoucherLine) =
        a.itemId == b.itemId && (a.itemId != null || a.description.trim().equals(b.description.trim(), ignoreCase = true))
}
