package app.openbill.core.domain.service

import app.openbill.core.domain.model.FirmLedgerAccounts
import app.openbill.core.domain.model.JournalEntry
import app.openbill.core.domain.model.Voucher
import app.openbill.core.domain.model.VoucherStatus
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.domain.model.isPayment
import app.openbill.core.domain.model.postsLedger
import app.openbill.core.domain.model.isReturn
import app.openbill.core.model.Money
import app.openbill.core.model.Ulid
import kotlin.time.Instant
import kotlinx.datetime.LocalDate

class LedgerJournalDerivation(
    private val entryId: (Instant) -> String = {
        Ulid.create(it.toEpochMilliseconds()).toString()
    },
) {
    fun derivePosted(
        voucher: Voucher,
        accounts: FirmLedgerAccounts,
        paymentAccountId: String?,
        at: Instant,
    ): List<JournalEntry> {
        require(voucher.firmId == accounts.firmId) {
            "Voucher and ledger accounts belong to different firms"
        }
        require(voucher.type.postsLedger()) {
            "Voucher type ${voucher.type} does not post to the ledger"
        }
        require(voucher.status == VoucherStatus.POSTED) {
            "Only posted vouchers can derive journal entries"
        }
        require(voucher.total > Money.ZERO || (voucher.total == Money.ZERO && voucher.isReturn())) { "Voucher total must be positive" }

        val entries = when (voucher.type) {
            VoucherType.SALE -> saleEntries(voucher, accounts, at, creditControl = true)
            VoucherType.CREDIT_NOTE -> saleEntries(voucher, accounts, at, creditControl = false)
            VoucherType.PURCHASE -> purchaseEntries(voucher, accounts, at, debitControl = true)
            VoucherType.DEBIT_NOTE -> purchaseEntries(voucher, accounts, at, debitControl = false)
            // A settlement discount ([Voucher.discount]) settles part of the total without money
            // moving: it posts to the discount account in [Voucher.ledgerAccountId]. A negative
            // one is an exchange gain on a foreign-currency invoice (more rupees moved than the
            // invoice's outstanding), posted to the other side of the exchange account.
            VoucherType.PAYMENT_IN -> {
                val accountId = requirePaymentAccount(voucher, paymentAccountId)
                val d = voucher.discount
                listOfNotNull(
                    entry(voucher, accountId, debit = voucher.total - d, at = at),
                    discountAccount(voucher)?.let { if (d > Money.ZERO) entry(voucher, it, debit = d, at = at) else entry(voucher, it, credit = -d, at = at) },
                    entry(voucher, accounts.accountsReceivable.id, credit = voucher.total, at = at),
                )
            }

            VoucherType.PAYMENT_OUT -> {
                val accountId = requirePaymentAccount(voucher, paymentAccountId)
                val d = voucher.discount
                listOfNotNull(
                    entry(voucher, accounts.accountsPayable.id, debit = voucher.total, at = at),
                    entry(voucher, accountId, credit = voucher.total - d, at = at),
                    discountAccount(voucher)?.let { if (d > Money.ZERO) entry(voucher, it, credit = d, at = at) else entry(voucher, it, debit = -d, at = at) },
                )
            }

            VoucherType.EXPENSE -> {
                val paidFrom = requireMoneyAccount(voucher, paymentAccountId)
                val category = requireNotNull(voucher.ledgerAccountId) { "Expense needs a category" }
                require(voucher.roundOff == Money.ZERO) { "Expenses cannot have round-off" }
                require(voucher.taxable + voucher.tax == voucher.total) {
                    "Expense total must equal taxable value plus GST"
                }
                listOfNotNull(
                    entry(voucher, category, debit = voucher.taxable, at = at),
                    entry(voucher, accounts.inputGst.id, debit = voucher.tax, at = at),
                    entry(voucher, paidFrom, credit = voucher.total, at = at),
                )
            }

            VoucherType.CONTRA -> {
                val from = requireMoneyAccount(voucher, paymentAccountId)
                val to = requireNotNull(voucher.ledgerAccountId) { "Transfer needs a destination account" }
                require(to != from) { "Transfer accounts must differ" }
                require(voucher.taxable == Money.ZERO && voucher.tax == Money.ZERO && voucher.roundOff == Money.ZERO) {
                    "Transfers cannot have tax or round-off"
                }
                listOfNotNull(
                    entry(voucher, to, debit = voucher.total, at = at),
                    entry(voucher, from, credit = voucher.total, at = at),
                )
            }

            else -> error("Unsupported ledger voucher type ${voucher.type}")
        }

        requireBalanced(entries)
        return entries
    }

    /** [cancellationDate] is the user's local date of the cancellation. */
    fun deriveReversal(
        voucher: Voucher,
        entries: List<JournalEntry>,
        at: Instant,
        cancellationDate: LocalDate,
    ): List<JournalEntry> {
        val label = voucher.number ?: voucher.id
        return entries
            .filter { it.voucherId == voucher.id }
            .map { entry ->
                entry.copy(
                    id = entryId(at),
                    date = cancellationDate,
                    debit = entry.credit,
                    credit = entry.debit,
                    narration = "Reversal of $label",
                    createdAt = at,
                )
            }
    }

    private fun saleEntries(
        voucher: Voucher,
        accounts: FirmLedgerAccounts,
        at: Instant,
        creditControl: Boolean,
    ): List<JournalEntry> {
        val charges = includedCharges(voucher)
        val salesAmount = voucher.taxable + charges.amount
        // Reverse charge: the recipient pays the GST, so the supplier books none.
        val gstAmount = if (voucher.reverseCharge) Money.ZERO else voucher.tax + charges.tax
        val controlEntry = if (creditControl) {
            entry(voucher, accounts.accountsReceivable.id, debit = voucher.total, at = at)
        } else {
            entry(voucher, accounts.accountsReceivable.id, credit = voucher.total, at = at)
        }
        return listOfNotNull(
            controlEntry,
            if (creditControl) {
                entry(voucher, accounts.sales.id, credit = salesAmount, at = at)
            } else {
                entry(voucher, accounts.sales.id, debit = salesAmount, at = at)
            },
            if (creditControl) {
                entry(voucher, accounts.outputGst.id, credit = gstAmount, at = at)
            } else {
                entry(voucher, accounts.outputGst.id, debit = gstAmount, at = at)
            },
            roundOffEntry(voucher, accounts, at, credit = creditControl),
        )
    }

    private fun purchaseEntries(
        voucher: Voucher,
        accounts: FirmLedgerAccounts,
        at: Instant,
        debitControl: Boolean,
    ): List<JournalEntry> {
        val charges = includedCharges(voucher)
        val gstAmount = voucher.tax + charges.tax
        // GST without input credit is part of the purchase cost.
        val blockedGst = voucher.lines.filter { !it.itcEligible }.fold(Money.ZERO) { t, l -> t + l.tax }
        val purchaseAmount = voucher.taxable + charges.amount + blockedGst
        val creditGst = gstAmount - blockedGst
        val controlEntry = if (debitControl) {
            entry(voucher, accounts.accountsPayable.id, credit = voucher.total, at = at)
        } else {
            entry(voucher, accounts.accountsPayable.id, debit = voucher.total, at = at)
        }
        return listOfNotNull(
            controlEntry,
            if (debitControl) {
                entry(voucher, accounts.purchases.id, debit = purchaseAmount, at = at)
            } else {
                entry(voucher, accounts.purchases.id, credit = purchaseAmount, at = at)
            },
            if (debitControl) {
                entry(voucher, accounts.inputGst.id, debit = creditGst, at = at)
            } else {
                entry(voucher, accounts.inputGst.id, credit = creditGst, at = at)
            },
            // Reverse charge: the firm owes the GST itself instead of paying it to the supplier.
            // ponytail: booked to output GST; a separate RCM payable ledger if CAs ask for one.
            when {
                !voucher.reverseCharge -> null
                debitControl -> entry(voucher, accounts.outputGst.id, credit = gstAmount, at = at)
                else -> entry(voucher, accounts.outputGst.id, debit = gstAmount, at = at)
            },
            roundOffEntry(voucher, accounts, at, credit = !debitControl),
        )
    }

    private fun roundOffEntry(
        voucher: Voucher,
        accounts: FirmLedgerAccounts,
        at: Instant,
        credit: Boolean,
    ): JournalEntry? = when {
        voucher.roundOff > Money.ZERO && credit ->
            entry(voucher, accounts.roundOff.id, credit = voucher.roundOff, at = at)

        voucher.roundOff > Money.ZERO ->
            entry(voucher, accounts.roundOff.id, debit = voucher.roundOff, at = at)

        voucher.roundOff < Money.ZERO && credit ->
            entry(voucher, accounts.roundOff.id, debit = -voucher.roundOff, at = at)

        voucher.roundOff < Money.ZERO ->
            entry(voucher, accounts.roundOff.id, credit = -voucher.roundOff, at = at)

        else -> null
    }

    private data class IncludedCharges(
        val amount: Money,
        val tax: Money,
    )

    /**
     * Additional charges post to the same income (sales) or expense (purchases) account as
     * the lines, and their GST to the same output or input GST account: under GST valuation
     * a charge billed with the supply is part of the value of that supply, so OpenBill does
     * not use a separate "other charges" ledger. A non-taxable charge posts its value with no
     * GST.
     *
     * Two header conventions are accepted. Preferred: the header taxable value and tax already
     * include the charges (as returned by `InvoiceTaxCalculator`), so `total` equals
     * `taxable + tax + roundOff` and nothing extra is posted. Legacy: the header covers lines
     * only and `total` additionally includes every charge's [VoucherCharge.total]; the
     * charges' taxable value ([VoucherCharge.taxableValue]) and tax are then added here.
     * Any other combination is rejected.
     */
    private fun includedCharges(voucher: Voucher): IncludedCharges {
        // Under reverse charge the total the party pays leaves the tax out.
        val headerBase = voucher.taxable + (if (voucher.reverseCharge) Money.ZERO else voucher.tax) + voucher.roundOff
        val chargeTaxable = voucher.charges.fold(Money.ZERO) { total, charge ->
            total + charge.taxableValue
        }
        val chargeTax = voucher.charges.fold(Money.ZERO) { total, charge ->
            total + charge.taxAmount
        }
        val chargeTotal = voucher.charges.fold(Money.ZERO) { total, charge ->
            total + charge.total
        }
        val extra = voucher.total - headerBase
        return when {
            extra == Money.ZERO -> IncludedCharges(Money.ZERO, Money.ZERO)
            extra == chargeTotal -> IncludedCharges(chargeTaxable, chargeTax)
            else -> throw IllegalArgumentException(
                "Voucher ${voucher.id} totals are inconsistent with its header, charges, and round-off",
            )
        }
    }

    private fun requirePaymentAccount(voucher: Voucher, paymentAccountId: String?): String {
        require(voucher.type.isPayment()) { "Voucher is not a payment" }
        require(paymentAccountId != null) { "Payment vouchers require a payment account" }
        require(voucher.taxable == Money.ZERO && voucher.tax == Money.ZERO) {
            "Payment vouchers cannot have taxable value or tax"
        }
        require(voucher.roundOff == Money.ZERO) {
            "Payment vouchers cannot have round-off"
        }
        return paymentAccountId
    }

    private fun discountAccount(voucher: Voucher): String? {
        if (voucher.discount == Money.ZERO) return null
        require(voucher.discount <= voucher.total) { "Discount must be within the settled amount" }
        return requireNotNull(voucher.ledgerAccountId) { "Settlement discount needs a discount account" }
    }

    private fun requireMoneyAccount(voucher: Voucher, paymentAccountId: String?): String =
        requireNotNull(paymentAccountId) { "${voucher.type} vouchers require a payment account" }

    private fun entry(
        voucher: Voucher,
        accountId: String,
        debit: Money = Money.ZERO,
        credit: Money = Money.ZERO,
        at: Instant,
    ): JournalEntry? {
        require(debit >= Money.ZERO && credit >= Money.ZERO) {
            "Journal entry amounts cannot be negative"
        }
        if (debit == Money.ZERO && credit == Money.ZERO) return null
        return JournalEntry(
            id = entryId(at),
            firmId = voucher.firmId,
            voucherId = voucher.id,
            accountId = accountId,
            date = voucher.date,
            debit = debit,
            credit = credit,
            narration = null,
            createdAt = at,
        )
    }

    private fun requireBalanced(entries: List<JournalEntry>) {
        val debit = entries.fold(Money.ZERO) { total, entry -> total + entry.debit }
        val credit = entries.fold(Money.ZERO) { total, entry -> total + entry.credit }
        require(debit == credit) {
            "Journal entries do not balance: debit $debit, credit $credit"
        }
    }
}
