package app.openbill.core.domain.repository

import app.openbill.core.domain.model.Voucher
import app.openbill.core.domain.model.VoucherStatus
import app.openbill.core.domain.model.VoucherTally
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.model.Money
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

interface VoucherRepository {
    /** The last [limit] rupee rates [itemId] was sold to [partyId] at on posted sales, newest first. */
    suspend fun lastSaleRates(partyId: String, itemId: String, limit: Int = 3): List<Pair<LocalDate, Money>> = emptyList()

    fun observeVouchers(
        firmId: String,
        fromDate: LocalDate,
        toDate: LocalDate,
    ): Flow<List<Voucher>>

    /**
     * The newest [limit] non-deleted vouchers of [types], optionally of [status], whose number,
     * reference or party name contains [query]. Headers only: lines and charges are empty, so
     * open a row with [findVoucher]. Lists grow [limit] as they scroll.
     */
    fun observeVoucherPage(
        firmId: String,
        types: Set<VoucherType>,
        status: VoucherStatus?,
        query: String,
        limit: Int,
    ): Flow<List<Voucher>> = observeVouchers(firmId, LocalDate(1900, 1, 1), LocalDate(9999, 12, 31)).map { all ->
        val q = query.trim()
        all.filter {
            it.deletedAt == null && it.type in types && (status == null || it.status == status) &&
                (q.isEmpty() || it.number?.contains(q, true) == true || it.referenceNumber?.contains(q, true) == true)
        }.take(limit)
    }

    /** Non-deleted vouchers of [types] and [status] dated [fromDate]..[toDate], optionally of one party, with lines: the registers. */
    fun observeRegister(
        firmId: String,
        types: Set<VoucherType>,
        status: VoucherStatus,
        partyId: String?,
        fromDate: LocalDate,
        toDate: LocalDate,
    ): Flow<List<Voucher>> = observeVouchers(firmId, fromDate, toDate).map { all ->
        all.filter { it.deletedAt == null && it.type in types && it.status == status && (partyId == null || it.partyId == partyId) }
    }

    /** Count and total by status of non-deleted vouchers of [types] dated [fromDate]..[toDate]. */
    fun observeVoucherStats(
        firmId: String,
        types: Set<VoucherType>,
        fromDate: LocalDate,
        toDate: LocalDate,
    ): Flow<Map<VoucherStatus, VoucherTally>> = observeVouchers(firmId, fromDate, toDate).map { all ->
        all.filter { it.deletedAt == null && it.type in types }.groupBy { it.status }
            .mapValues { (_, l) -> VoucherTally(l.size, l.fold(Money.ZERO) { a, v -> a + v.total }) }
    }

    fun observeVoucher(id: String): Flow<Voucher?>

    /** Non-deleted vouchers made from [sourceId] (its referenceVoucherId), with lines: order and quotation conversions, returns. */
    fun observeConversions(sourceId: String): Flow<List<Voucher>>

    /** POS bills on hold: non-deleted drafts with [Voucher.heldAt], oldest first, with lines. */
    fun observeHeldBills(firmId: String): Flow<List<Voucher>> =
        observeVouchers(firmId, LocalDate(1900, 1, 1), LocalDate(9999, 12, 31)).map { all ->
            all.filter { it.heldAt != null && it.status == VoucherStatus.DRAFT && it.deletedAt == null }.sortedBy { it.heldAt }
        }

    suspend fun findVoucher(id: String): Voucher?

    suspend fun saveDraft(voucher: Voucher)

    suspend fun deleteDraft(id: String)

    suspend fun post(voucherId: String, at: Instant): Voucher

    suspend fun cancel(voucherId: String, reason: String, at: Instant): Voucher

    suspend fun restoreCancelled(
        voucherId: String,
        cancellationReason: String,
        restoreReason: String,
        at: Instant,
    ): Voucher

    /**
     * "Close remaining" on a posted sales/purchase order: what is not yet delivered is closed
     * (status Closed, [note] printed on the order) and no further conversion posts. Needs
     * [app.openbill.core.domain.model.Permission.CANCEL_DELETE]; audit-logged with the closed quantities.
     */
    suspend fun shortCloseOrder(orderId: String, note: String?, at: Instant): Voucher

    suspend fun softDeleteDraft(id: String, at: Instant): Voucher

    suspend fun restoreDraft(id: String, at: Instant): Voucher

    suspend fun purgeDraft(id: String)

    fun observeRecycleBin(firmId: String): Flow<List<Voucher>>
}
