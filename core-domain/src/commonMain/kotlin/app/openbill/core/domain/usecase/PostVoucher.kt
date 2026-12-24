package app.openbill.core.domain.usecase

import app.openbill.core.domain.model.Voucher
import app.openbill.core.domain.model.VoucherStatus
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.domain.model.isPayment
import app.openbill.core.domain.model.isReturn
import app.openbill.core.domain.model.requiresParty
import app.openbill.core.domain.model.usesPaymentAccount
import app.openbill.core.domain.repository.VoucherRepository
import app.openbill.core.model.Money
import kotlin.time.Instant

/**
 * Posts a draft: allocates its number and derives stock and ledger effects. Quotations,
 * proformas and delivery challans are "issued" this way (numbered, no ledger or stock).
 */
class PostVoucher(private val vouchers: VoucherRepository) {
    suspend operator fun invoke(voucherId: String, at: Instant): Voucher {
        val voucher = vouchers.findVoucher(voucherId)
            ?: throw IllegalArgumentException("Unknown voucher: $voucherId")
        require(voucher.deletedAt == null) { "Deleted vouchers cannot be posted" }
        require(voucher.status == VoucherStatus.DRAFT) { "Only drafts can be posted" }
        require(voucher.number == null) { "Voucher already has a number" }
        // Freight can be returned alone, after the goods.
        require(voucher.lines.isNotEmpty() || voucher.type.usesPaymentAccount() || (voucher.isReturn() && voucher.charges.isNotEmpty())) {
            "Voucher must have at least one line"
        }
        require(voucher.placeOfSupplyStateCode.length == 2) {
            "Voucher place of supply state code must have two characters"
        }
        if (voucher.type !in STOCK_ONLY_TYPES) {
            // Free units, or a part worth less than the round-off, come back without a credit.
            require(voucher.total > Money.ZERO || (voucher.total == Money.ZERO && voucher.isReturn())) { "Voucher total must be positive" }
        }
        if (voucher.type.requiresParty()) {
            require(voucher.partyId != null) { "Voucher must have a party to post to the ledger" }
        }
        if (voucher.type.isPayment() || voucher.type == VoucherType.CONTRA) {
            require(voucher.taxable == Money.ZERO && voucher.tax == Money.ZERO) {
                "Payment vouchers cannot have taxable value or tax"
            }
            require(voucher.roundOff == Money.ZERO) {
                "Payment vouchers cannot have round-off"
            }
        }
        return vouchers.post(voucherId, at)
    }

    private companion object {
        val STOCK_ONLY_TYPES = setOf(VoucherType.STOCK_ADJUSTMENT, VoucherType.STOCK_TRANSFER, VoucherType.DELIVERY_CHALLAN)
    }
}
