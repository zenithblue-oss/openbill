package app.openbill.core.data

import app.openbill.core.database.AuditEventEntity
import app.openbill.core.database.BatchEntity
import app.openbill.core.database.SerialNumberEntity
import app.openbill.core.domain.model.Access
import app.openbill.core.domain.model.Item
import app.openbill.core.domain.model.Permission
import app.openbill.core.domain.model.PermissionDeniedException
import app.openbill.core.domain.model.SerialStatus
import app.openbill.core.domain.service.InventoryRules
import app.openbill.core.database.DatabaseTransactionRunner
import app.openbill.core.database.OpenBillDatabase
import app.openbill.core.database.VoucherChargeEntity
import app.openbill.core.database.VoucherChargePortionEntity
import app.openbill.core.database.VoucherEntity
import app.openbill.core.database.VoucherLineEntity
import app.openbill.core.domain.model.VoucherTally
import app.openbill.core.model.Money
import app.openbill.core.database.VoucherNumberSequenceEntity
import app.openbill.core.domain.model.FirmSettings
import app.openbill.core.domain.model.JournalEntry
import app.openbill.core.domain.model.StockDirection
import app.openbill.core.domain.model.StockMovement
import app.openbill.core.domain.model.Voucher
import app.openbill.core.domain.model.VoucherNumbering
import app.openbill.core.domain.model.OrderFulfilment
import app.openbill.core.domain.model.Orders
import app.openbill.core.domain.model.Returns
import app.openbill.core.domain.model.isExchangeAccount
import app.openbill.core.domain.model.isOrder
import app.openbill.core.domain.model.VoucherStatus
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.domain.model.requireBooksOpen
import app.openbill.core.domain.model.isPayment
import app.openbill.core.domain.model.isPaymentAccount
import app.openbill.core.domain.model.postsLedger
import app.openbill.core.domain.model.requireLedgerAccount
import app.openbill.core.domain.model.requireRecordRight
import app.openbill.core.domain.model.requiresParty
import app.openbill.core.domain.model.usesPaymentAccount
import app.openbill.core.domain.repository.VoucherRepository
import app.openbill.core.domain.service.LedgerJournalDerivation
import app.openbill.core.domain.service.StockMovementDerivation
import app.openbill.core.model.Quantity
import app.openbill.core.model.Rounding
import app.openbill.core.model.RoundingMode
import app.openbill.core.model.Ulid
import app.openbill.core.tax.TaxMode
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

class RoomVoucherRepository(
    private val database: OpenBillDatabase,
    private val transactions: DatabaseTransactionRunner = DatabaseTransactionRunner(database),
    private val ledger: RoomLedgerRepository = RoomLedgerRepository(database, transactions),
) : VoucherRepository {
    private val vouchers get() = database.voucherDao()

    override suspend fun lastSaleRates(partyId: String, itemId: String, limit: Int): List<Pair<LocalDate, Money>> =
        vouchers.lastSaleRates(partyId, itemId, limit).map { LocalDate.parse(it.date) to Money.of(it.rate) }
    private val sequences get() = database.voucherNumberSequenceDao()
    private val audits get() = database.auditDao()
    private val settings get() = database.firmSettingsDao()
    private val items get() = database.itemDao()
    private val stockMovements get() = database.stockMovementDao()
    private val paymentDetails get() = database.paymentDetailsDao()
    private val batches get() = database.batchDao()
    private val serials get() = database.serialNumberDao()
    private val derivation = StockMovementDerivation()
    private val ledgerDerivation = LedgerJournalDerivation()

    override fun observeVouchers(
        firmId: String,
        fromDate: LocalDate,
        toDate: LocalDate,
    ): Flow<List<Voucher>> = vouchers.observeByFirmAndDateRange(
        firmId = firmId,
        fromDate = fromDate.toString(),
        toDate = toDate.toString(),
    ).map { values -> withDetails(values) }

    override fun observeVoucherPage(
        firmId: String,
        types: Set<VoucherType>,
        status: VoucherStatus?,
        query: String,
        limit: Int,
    ): Flow<List<Voucher>> = vouchers.observePage(
        firmId = firmId,
        types = types.map { it.name.lowercase() },
        status = status?.code(),
        query = query.trim(),
        limit = limit,
    ).map { values -> values.map { it.toDomain(emptyList(), emptyList()) } }

    override fun observeRegister(
        firmId: String,
        types: Set<VoucherType>,
        status: VoucherStatus,
        partyId: String?,
        fromDate: LocalDate,
        toDate: LocalDate,
    ): Flow<List<Voucher>> = vouchers.observeRegister(
        firmId = firmId,
        types = types.map { it.name.lowercase() },
        status = status.code(),
        partyId = partyId,
        fromDate = fromDate.toString(),
        toDate = toDate.toString(),
    ).map { values -> withDetails(values) }

    override fun observeVoucherStats(
        firmId: String,
        types: Set<VoucherType>,
        fromDate: LocalDate,
        toDate: LocalDate,
    ): Flow<Map<VoucherStatus, VoucherTally>> = vouchers.observeStats(
        firmId = firmId,
        types = types.map { it.name.lowercase() },
        fromDate = fromDate.toString(),
        toDate = toDate.toString(),
    ).map { rows -> rows.associate { decodeEnum<VoucherStatus>(it.status, "voucher status") to VoucherTally(it.count, Money.of(it.total)) } }

    /** Lines, charges and portions of many vouchers in a few IN queries instead of three per voucher. */
    private suspend fun withDetails(values: List<VoucherEntity>): List<Voucher> {
        val lines = HashMap<String, MutableList<VoucherLineEntity>>()
        val charges = HashMap<String, MutableList<VoucherChargeEntity>>()
        val portions = HashMap<String, MutableList<VoucherChargePortionEntity>>()
        values.map { it.id }.chunked(500).forEach { ids ->
            vouchers.linesForAll(ids).groupByTo(lines) { it.voucherId }
            vouchers.chargesForAll(ids).groupByTo(charges) { it.voucherId }
            vouchers.portionsForAll(ids).groupByTo(portions) { it.voucherId }
        }
        return values.map { it.toDomain(lines[it.id].orEmpty(), charges[it.id].orEmpty(), portions[it.id].orEmpty()) }
    }

    override fun observeVoucher(id: String): Flow<Voucher?> =
        vouchers.observeById(id).map { value ->
            value?.toDomain(vouchers.linesFor(value.id), vouchers.chargesFor(value.id), vouchers.portionsFor(value.id))
        }

    override fun observeRecycleBin(firmId: String): Flow<List<Voucher>> =
        vouchers.observeRecycleBin(firmId).map { values -> withDetails(values) }

    override suspend fun findVoucher(id: String): Voucher? {
        val voucher = vouchers.findById(id) ?: return null
        return voucher.toDomain(vouchers.linesFor(id), vouchers.chargesFor(id), vouchers.portionsFor(id))
    }

    override suspend fun saveDraft(voucher: Voucher) {
        Access.require(Permission.CREATE_VOUCHERS)
        if (voucher.type == VoucherType.STOCK_ADJUSTMENT || voucher.type == VoucherType.STOCK_TRANSFER) Access.require(Permission.MANAGE_MASTERS)
        voucher.type.requireRecordRight()
        require(voucher.status == VoucherStatus.DRAFT) { "Only drafts can be saved here" }
        require(voucher.number == null) { "Draft voucher must not have a number" }
        transactions.write("voucher.saveDraft") {
            requireInvoicedReturn(voucher)
            requireListPrices(voucher)
            requireNoWriteOff(voucher)
            val existing = vouchers.findById(voucher.id)
            if (existing != null) {
                require(
                    decodeEnum<VoucherStatus>(existing.status, "voucher status") ==
                        VoucherStatus.DRAFT,
                ) {
                    "Only drafts can be saved here"
                }
            }
            val existingLines = if (existing == null) {
                emptyMap()
            } else {
                vouchers.linesFor(voucher.id).associateBy { it.id }
            }
            val entity = voucher.toEntity(existing)
            if (existing == null) {
                vouchers.insert(entity)
                audits.insert(auditEvent(entity, DRAFT_CREATED_ACTION, Clock.System.now()))
            } else {
                vouchers.update(entity)
            }

            vouchers.deleteLinesFor(voucher.id)
            vouchers.deleteChargesFor(voucher.id)
            if (voucher.lines.isNotEmpty()) {
                vouchers.insertLines(
                    voucher.lines.map { it.toEntity(voucher.id, voucher, existingLines[it.id]) },
                )
            }
            if (voucher.charges.isNotEmpty()) {
                vouchers.insertCharges(voucher.charges.map { it.toEntity(voucher.id) })
                vouchers.insertChargePortions(voucher.charges.flatMap { it.portionEntities(voucher.id) })
            }
        }
    }

    /**
     * Without [Permission.MANAGE_MASTERS] (cashiers), sales-side lines of a stocked item keep one of
     * its own prices (or the party's special rate) and carry no line discount, so a price can only
     * be changed in the item or the party's rates.
     * On a foreign-currency invoice the entered rate must be a list price converted at the
     * invoice's exchange rate (as the editor fills it in), so conversion is not a price change.
     * The exchange rate itself is a price too: a cashier keeps the currency and rate already on
     * this draft or on the document it was made from (an order or quotation), and sets no other.
     * Free quantity, tax-inclusive rates and a GST rate other than the item's follow the same rule.
     * A return from an invoice keeps the price and discount of the invoice line it takes back instead, see [requireInvoicedReturn].
     */
    private suspend fun requireListPrices(voucher: Voucher) {
        if (Access.can(Permission.MANAGE_MASTERS) || voucher.type !in SALES_SIDE) return
        val fx = voucher.exchangeRate
        if (fx != null) {
            val allowed = listOfNotNull(voucher.id, voucher.referenceVoucherId).mapNotNull { vouchers.findById(it) }
                .any { it.currency == voucher.currency && it.exchangeRate == fx.scaledUnits }
            if (!allowed) throw PermissionDeniedException(Permission.MANAGE_MASTERS, Access.role)
        }
        val sources = listOfNotNull(voucher.id, voucher.referenceVoucherId).mapNotNull { findVoucher(it) }.filter { it.type in SALES_SIDE }
        val zeroRated = voucher.export?.type?.withTax == false
        val saved = sources.filter { it.id == voucher.id }
        val source = sources.filter { it.id != voucher.id }
        // What other bills made from the same order already give away is no longer free here; drafts reserve theirs.
        val isReturn = voucher.type == VoucherType.CREDIT_NOTE
        val siblings = if (source.isEmpty() || (!isReturn && voucher.lines.none { it.freeQuantity.scaledUnits > 0L })) {
            emptyList()
        } else {
            withDetails(vouchers.byReference(source.single().id))
                .filter { it.id != voucher.id && it.deletedAt == null && it.status != VoucherStatus.CANCELLED }
        }
        fun List<Voucher>.linesOf(itemId: String) = flatMap { it.lines }.filter { it.itemId == itemId }
        fun List<Voucher>.freeOf(itemId: String) = linesOf(itemId).sumOf { it.freeQuantity.scaledUnits }
        fun List<Voucher>.billedOf(itemId: String) = linesOf(itemId).sumOf { it.quantity.scaledUnits }
        val bill = listOf(voucher)
        for (line in voucher.lines) {
            val item = line.itemId?.let { items.findById(it) } ?: continue
            val approved = sources.flatMap { it.lines }.filter { it.itemId == item.id }
            val free = bill.freeOf(item.id)
            val freeKept = free == 0L || free <= source.freeOf(item.id) - siblings.freeOf(item.id) ||
                (free <= saved.freeOf(item.id) && saved.billedOf(item.id) <= bill.billedOf(item.id))
            val termsKept = freeKept &&
                (line.taxMode == TaxMode.EXCLUSIVE || approved.any { it.taxMode == line.taxMode })
            // A zero-rated source holds 0%, which is no approval for a taxed document.
            val taxKept = line.taxRate.units == item.taxRateUnits || (zeroRated && line.taxRate.units == 0L) ||
                sources.filter { it.export?.type?.withTax != false }.flatMap { it.lines }.any { it.itemId == item.id && it.taxRate == line.taxRate }
            if (!termsKept || !taxKept) throw PermissionDeniedException(Permission.MANAGE_MASTERS, Access.role)
            // A return keeps the invoice's own price and discount, whatever the list says now.
            if (isReturn) continue
            // The party's own special rate for the item counts as a list price too.
            val partyPrice = voucher.partyId?.let { database.partyDao().findPrice(it, item.id)?.price }
            val prices = listOfNotNull(item.salePrice, item.wholesalePrice, partyPrice).filter { it != 0L }
            if (prices.isEmpty()) continue
            val listed = if (fx != null && line.foreignRate != null) {
                // Same rounding as the editor's InvoiceMath.fromInr.
                line.foreignRate!!.paise in prices.map { Rounding.multiplyDivide(it, 10_000L, fx.scaledUnits, RoundingMode.HALF_UP) } &&
                    (line.foreignDiscount?.paise ?: 0L) == 0L
            } else {
                line.rate.paise in prices
            }
            if (!listed || line.discount.paise != 0L) {
                throw PermissionDeniedException(Permission.MANAGE_MASTERS, Access.role)
            }
        }
    }

    /**
     * Without [Permission.MANAGE_MASTERS] a sales return credits only what its invoice billed: no custom line or charge
     * of its own, and no return without an invoice. Asked again on posting, as the draft can be a manager's.
     */
    private suspend fun requireInvoicedReturn(voucher: Voucher) {
        if (Access.can(Permission.MANAGE_MASTERS) || voucher.type != VoucherType.CREDIT_NOTE) return
        val invoice = voucher.referenceVoucherId?.let { findVoucher(it) }?.takeIf { it.type == VoucherType.SALE && it.status != VoucherStatus.DRAFT }
        if (invoice == null || !Returns.keepsInvoice(invoice, withDetails(vouchers.byReference(invoice.id)).filter { it.id != voucher.id }, voucher)) {
            throw PermissionDeniedException(
                Permission.MANAGE_MASTERS, Access.role,
                "A sales return by a ${Access.role.label.lowercase()} can only take back what the invoice billed: for the same customer, at its prices and GST rates, and no more charges than are left. A manager or the owner must save and post this one",
            )
        }
    }

    /** A settlement discount writes off a balance, so it needs price rights; an exchange difference only follows from the rates. */
    private suspend fun requireNoWriteOff(voucher: Voucher) {
        if (Access.can(Permission.MANAGE_MASTERS) || !voucher.type.isPayment() || voucher.discount == Money.ZERO) return
        val account = voucher.ledgerAccountId?.let { ledgerDao().findAccountById(it) }?.toDomain()
        if (account == null || !isExchangeAccount(account)) throw PermissionDeniedException(Permission.MANAGE_MASTERS, Access.role)
    }

    override suspend fun deleteDraft(id: String) {
        Access.require(Permission.CREATE_VOUCHERS)
        transactions.write("voucher.deleteDraft") {
            val entity = vouchers.findById(id)
                ?: throw IllegalArgumentException("Unknown voucher: $id")
            require(decodeEnum<VoucherStatus>(entity.status, "voucher status") == VoucherStatus.DRAFT) {
                "Only drafts can be deleted here"
            }
            val at = Clock.System.now()
            audits.insert(
                auditEvent(
                    entity,
                    DRAFT_DELETED_ACTION,
                    at,
                    AuditDetails.json("permanent" to true),
                ),
            )
            vouchers.deleteLinesFor(id)
            vouchers.deleteChargesFor(id)
            vouchers.deleteById(id)
        }
    }

    override suspend fun post(voucherId: String, at: Instant): Voucher = transactions.write("voucher.post") {
        Access.require(Permission.CREATE_VOUCHERS)
        val entity = vouchers.findById(voucherId)
            ?: throw IllegalArgumentException("Unknown voucher: $voucherId")
        require(decodeEnum<VoucherStatus>(entity.status, "voucher status") == VoucherStatus.DRAFT) {
            "Only drafts can be posted"
        }
        require(entity.number == null) { "Draft voucher must not have a number" }
        requireOpen(entity.firmId, entity.date)

        val lines = vouchers.linesFor(voucherId)
        val charges = vouchers.chargesFor(voucherId)
        val voucher = entity.toDomain(lines, charges)
        voucher.type.requireRecordRight()
        if (lines.any { it.sourceLineId != null }) {
            val order = entity.referenceVoucherId?.let { vouchers.findById(it) }
            require(order?.shortClosedAt == null) { "Order ${order?.number.orEmpty()} was closed; what it still had pending is no longer billed from it".replace("  ", " ") }
        }
        requireWithinInvoice(voucher)
        requireInvoicedReturn(voucher)
        val firmSettings = settingsFor(entity.firmId)
        val type = decodeEnum<VoucherType>(entity.type, "voucher type")
        // Business setting: a sale that takes the customer past its credit limit is refused (the editor warns otherwise).
        if (type == VoucherType.SALE && firmSettings.blockOverCreditLimit) {
            val party = entity.partyId?.let { database.partyDao().findById(it) }?.toDomain(emptyList())
            val over = party?.let { p -> p.overCreditLimit(ledger.partyBalance(entity.firmId, p.id, LocalDate(9999, 12, 31)).net, voucher.total) }
            require(over == null) { "${party?.name} would be ${over?.formatInr()} over the credit limit of ${party?.creditLimit?.formatInr()}; collect a payment or raise the limit first" }
        }
        val movements = derivePosted(voucher, firmSettings, at)
        enforceStock(movements, firmSettings)
        applySerials(voucher, firmSettings, at, reverse = false)

        val number = allocateNumber(entity, type, at)
        val atMillis = at.toEpochMillis()
        val updated = entity.copy(
            status = VoucherStatus.POSTED.code(),
            number = number,
            postedAt = atMillis,
            sync = entity.sync.copy(
                updatedAt = atMillis,
                revision = entity.sync.revision + 1L,
            ),
        )
        val posted = updated.toDomain(lines, charges)
        val journalEntries = deriveJournalPosted(posted, at)
        vouchers.update(updated)
        vouchers.touchLines(voucherId)
        vouchers.touchCharges(voucherId)
        vouchers.touchPortions(voucherId)
        vouchers.touchPaymentDetails(voucherId)
        if (movements.isNotEmpty()) {
            stockMovements.insertAll(movements.map { it.toEntity() })
        }
        if (journalEntries.isNotEmpty()) {
            ledgerDao().insertEntries(journalEntries.map { it.toEntity() })
        }
        audits.insert(auditEvent(updated, POSTED_ACTION, at))
        refreshOrder(updated.referenceVoucherId)
        posted
    }

    /** A return takes back no more than its invoice still has. Only posting asks: synced rows from another device are never refused for this. */
    private suspend fun requireWithinInvoice(voucher: Voucher) {
        if (voucher.type != VoucherType.CREDIT_NOTE && voucher.type != VoucherType.DEBIT_NOTE) return
        val invoice = voucher.referenceVoucherId?.let { findVoucher(it) } ?: return
        Returns.requireWithin(invoice, withDetails(vouchers.byReference(invoice.id)), voucher)
    }

    override fun observeConversions(sourceId: String): Flow<List<Voucher>> =
        vouchers.observeByReference(sourceId).map { values -> withDetails(values) }

    override fun observeHeldBills(firmId: String): Flow<List<Voucher>> =
        vouchers.observeHeld(firmId).map { values -> withDetails(values) }

    /**
     * Recomputes an order's fulfilment cache inside the caller's write transaction. Sync calls it
     * after applying pulled ops: fulfilment never travels in ops, each replica derives it (docs/10-server.md 6.2.2).
     */
    suspend fun refreshOrderFulfilment(orderId: String?) = refreshOrder(orderId)

    /** Keeps an order's fulfilment in step after one of its conversions is posted, cancelled or restored (inside the write). */
    private suspend fun refreshOrder(orderId: String?) {
        val order = orderId?.let { vouchers.findById(it) } ?: return
        if (!decodeEnum<VoucherType>(order.type, "voucher type").isOrder()) return
        val fulfilment = Orders.fulfilment(order.toDomain(vouchers.linesFor(order.id), emptyList()), withDetails(vouchers.byReference(order.id)))
        val code = fulfilment.takeIf { it != OrderFulfilment.NONE }?.name?.lowercase()
        if (code != order.fulfilment) vouchers.setFulfilment(order.id, code)
    }

    override suspend fun shortCloseOrder(orderId: String, note: String?, at: Instant): Voucher = transactions.write("order.shortClose") {
        Access.require(Permission.CANCEL_DELETE)
        val entity = vouchers.findById(orderId) ?: throw IllegalArgumentException("Unknown voucher: $orderId")
        val order = entity.toDomain(vouchers.linesFor(orderId), emptyList())
        require(Orders.canShortClose(order)) { "Only an open or partly fulfilled order can be closed" }
        val clean = note?.replace('\n', ' ')?.trim()?.ifEmpty { null }
        require(clean == null || clean.length <= Orders.SHORT_CLOSE_NOTE_MAX) { "Keep the note under ${Orders.SHORT_CLOSE_NOTE_MAX} characters" }
        val pending = Orders.pending(order, withDetails(vouchers.byReference(orderId))).filterValues { it.scaledUnits > 0L }
        require(pending.isNotEmpty()) { "Nothing is pending on this order" }
        check(vouchers.shortClose(orderId, maxOf(at.toEpochMillis(), entity.sync.updatedAt), clean) == 1) { "This order was already closed" }
        val lines = order.lines.associateBy { it.id }
        audits.insert(
            auditEvent(
                entity, SHORT_CLOSED_ACTION, at,
                AuditDetails.json(
                    "note" to clean,
                    "closed" to pending.entries.joinToString("; ") { (id, q) -> "${lines[id]?.description ?: id}: ${q.format()}" },
                ),
            ),
        )
        vouchers.findById(orderId)!!.toDomain(vouchers.linesFor(orderId), vouchers.chargesFor(orderId), vouchers.portionsFor(orderId))
    }

    override suspend fun cancel(
        voucherId: String,
        reason: String,
        at: Instant,
    ): Voucher = transactions.write("voucher.cancel") {
        Access.require(Permission.CANCEL_DELETE)
        val entity = vouchers.findById(voucherId)
            ?: throw IllegalArgumentException("Unknown voucher: $voucherId")
        require(decodeEnum<VoucherStatus>(entity.status, "voucher status") == VoucherStatus.POSTED) {
            "Only posted vouchers can be cancelled"
        }
        require(reason.isNotBlank()) { "Cancellation reason cannot be blank" }
        requireOpen(entity.firmId, entity.date)
        // The reversal is dated today, so today must be open too.
        val cancellationDate = at.toLocalDateTime(TimeZone.currentSystemDefault()).date
        requireOpen(entity.firmId, cancellationDate.toString())

        val lines = vouchers.linesFor(voucherId)
        val charges = vouchers.chargesFor(voucherId)
        val voucher = entity.toDomain(lines, charges)
        Returns.requireNoneFor(voucher, withDetails(vouchers.byReference(voucherId)))
        val firmSettings = settingsFor(entity.firmId)
        val originalMovements = stockMovements.movementsForVoucher(voucherId)
            .map { it.toDomain() }
        val reversals = derivation.deriveCancellation(voucher, originalMovements, at, cancellationDate)
        val soldAgain = "The goods of this return are no longer in stock, so it cannot be cancelled. ".takeIf { voucher.type == VoucherType.CREDIT_NOTE }
        enforceStock(reversals, firmSettings, soldAgain.orEmpty())
        applySerials(voucher, firmSettings, at, reverse = true)
        val journalReversals = deriveJournalCancelled(voucher, at, cancellationDate)

        // A device clock behind the one that posted (docs/10-server.md 6.4) never makes the history go backwards.
        val atMillis = maxOf(at.toEpochMillis(), entity.sync.updatedAt)
        val updated = entity.copy(
            status = VoucherStatus.CANCELLED.code(),
            cancellationReason = reason,
            cancelledAt = atMillis,
            sync = entity.sync.copy(
                updatedAt = atMillis,
                revision = entity.sync.revision + 1L,
            ),
        )
        // Before its entries, so a sync server checks the voucher itself first and can say why it refuses.
        vouchers.update(updated)
        if (reversals.isNotEmpty()) {
            stockMovements.insertAll(reversals.map { it.toEntity() })
        }
        if (journalReversals.isNotEmpty()) {
            ledgerDao().insertEntries(journalReversals.map { it.toEntity() })
        }
        audits.insert(auditEvent(updated, CANCELLED_ACTION, at))
        refreshOrder(updated.referenceVoucherId)
        updated.toDomain(lines, charges)
    }

    override suspend fun restoreCancelled(
        voucherId: String,
        cancellationReason: String,
        restoreReason: String,
        at: Instant,
    ): Voucher = transactions.write("voucher.restore") {
        Access.require(Permission.CANCEL_DELETE)
        val entity = vouchers.findById(voucherId)
            ?: throw IllegalArgumentException("Unknown voucher: $voucherId")
        require(decodeEnum<VoucherStatus>(entity.status, "voucher status") == VoucherStatus.CANCELLED) {
            "Only cancelled vouchers can be restored"
        }
        require(entity.sync.deletedAt == null) { "Deleted vouchers cannot be restored" }
        requireOpen(entity.firmId, entity.date)
        val restoreDate = at.toLocalDateTime(TimeZone.currentSystemDefault()).date
        requireOpen(entity.firmId, restoreDate.toString())
        val recordedReason = entity.cancellationReason
        require(!recordedReason.isNullOrBlank()) {
            "Cancelled voucher has no cancellation reason"
        }
        require(cancellationReason.trim() == recordedReason.trim()) {
            "Cancellation reason does not match the recorded reason"
        }
        val trimmedRestoreReason = restoreReason.trim()
        require(trimmedRestoreReason.isNotEmpty()) { "Restore reason cannot be blank" }
        // A cancelled payment's allocations stop counting; another payment may have settled the
        // invoice since. Restoring must not push the invoice past its total.
        if (decodeEnum<VoucherType>(entity.type, "voucher type").isPayment()) {
            val allocations = database.paymentAllocationDao()
            for (a in allocations.allocationsForPayment(voucherId)) {
                val invoice = vouchers.findById(a.invoiceVoucherId) ?: continue
                require(allocations.effectiveTotalAllocatedForInvoice(invoice.id) + a.amount <= invoice.total) {
                    "${invoice.number ?: "The invoice"} was settled by another payment after this one was cancelled; restoring it would over-allocate the invoice"
                }
            }
            require(allocations.totalAllocatedForPayment(voucherId) <= entity.total) {
                "An invoice this payment settled was restored after its money went to another; restoring the payment would over-allocate it"
            }
        }
        // The other way round: money freed by cancelling an invoice may have settled another one since.
        for (a in database.paymentAllocationDao().allocationsForInvoice(voucherId)) {
            val payment = vouchers.findById(a.paymentVoucherId) ?: continue
            if (decodeEnum<VoucherStatus>(payment.status, "voucher status") != VoucherStatus.POSTED) continue
            require(database.paymentAllocationDao().totalAllocatedForPayment(payment.id) + a.amount <= payment.total) {
                "${payment.number ?: "The payment"} was used for another invoice after this one was cancelled; cancel that payment before restoring"
            }
        }

        val lines = vouchers.linesFor(voucherId)
        val charges = vouchers.chargesFor(voucherId)
        val cancelled = entity.toDomain(lines, charges)
        val posted = cancelled.copy(status = VoucherStatus.POSTED)
        requireWithinInvoice(posted)
        val firmSettings = settingsFor(entity.firmId)
        val movements = derivePosted(posted, firmSettings, at).map { it.copy(date = restoreDate) }
        enforceStock(movements, firmSettings)
        applySerials(posted, firmSettings, at, reverse = false)
        val journalEntries = deriveJournalPosted(posted, at).map { it.copy(date = restoreDate) }

        val atMillis = maxOf(at.toEpochMillis(), entity.sync.updatedAt)
        val updated = entity.copy(
            status = VoucherStatus.POSTED.code(),
            restoredAt = atMillis,
            sync = entity.sync.copy(
                updatedAt = atMillis,
                revision = entity.sync.revision + 1L,
            ),
        )
        // Before its entries, so a sync server checks the voucher itself first and can say why it refuses.
        vouchers.update(updated)
        if (movements.isNotEmpty()) {
            stockMovements.insertAll(movements.map { it.toEntity() })
        }
        if (journalEntries.isNotEmpty()) {
            ledgerDao().insertEntries(journalEntries.map { it.toEntity() })
        }
        audits.insert(
            auditEvent(
                updated,
                RESTORED_ACTION,
                at,
                AuditDetails.json(
                    "cancellationReason" to recordedReason,
                    "restoreReason" to trimmedRestoreReason,
                    "restoredAt" to atMillis,
                ),
            ),
        )
        refreshOrder(updated.referenceVoucherId)
        updated.toDomain(lines, charges)
    }

    override suspend fun softDeleteDraft(id: String, at: Instant): Voucher = transactions.write("voucher.trashDraft") {
        Access.require(Permission.CREATE_VOUCHERS)
        val entity = vouchers.findById(id)
            ?: throw IllegalArgumentException("Unknown voucher: $id")
        require(decodeEnum<VoucherStatus>(entity.status, "voucher status") == VoucherStatus.DRAFT) {
            "Only drafts can be moved to the recycle bin"
        }
        require(entity.sync.deletedAt == null) { "Draft is already in the recycle bin" }
        val atMillis = at.toEpochMillis()
        val changed = vouchers.softDeleteDraft(id, atMillis)
        require(changed == 1) { "Only drafts can be moved to the recycle bin" }
        val updated = vouchers.findById(id)
            ?: throw IllegalStateException("Draft disappeared while moving to the recycle bin")
        audits.insert(
            auditEvent(
                updated,
                DRAFT_DELETED_ACTION,
                at,
                AuditDetails.json("permanent" to false),
            ),
        )
        updated.toDomain(vouchers.linesFor(id), vouchers.chargesFor(id), vouchers.portionsFor(id))
    }

    override suspend fun restoreDraft(id: String, at: Instant): Voucher = transactions.write("voucher.untrashDraft") {
        Access.require(Permission.CREATE_VOUCHERS)
        val entity = vouchers.findById(id)
            ?: throw IllegalArgumentException("Unknown voucher: $id")
        require(decodeEnum<VoucherStatus>(entity.status, "voucher status") == VoucherStatus.DRAFT) {
            "Only drafts can be restored from the recycle bin"
        }
        require(entity.sync.deletedAt != null) { "Draft is not in the recycle bin" }
        val atMillis = at.toEpochMilliseconds()
        val changed = vouchers.restoreDraft(id, atMillis)
        require(changed == 1) { "Only drafts can be restored from the recycle bin" }
        val updated = vouchers.findById(id)
            ?: throw IllegalStateException("Draft disappeared while leaving the recycle bin")
        audits.insert(auditEvent(updated, DRAFT_RESTORED_ACTION, at))
        updated.toDomain(vouchers.linesFor(id), vouchers.chargesFor(id), vouchers.portionsFor(id))
    }

    override suspend fun purgeDraft(id: String) {
        Access.require(Permission.CANCEL_DELETE)
        transactions.write("voucher.purgeDraft") {
            val entity = vouchers.findById(id)
                ?: throw IllegalArgumentException("Unknown voucher: $id")
            require(decodeEnum<VoucherStatus>(entity.status, "voucher status") == VoucherStatus.DRAFT) {
                "Only drafts can be purged"
            }
            require(entity.sync.deletedAt != null) { "Only recycle bin drafts can be purged" }
            val at = Clock.System.now()
            audits.insert(
                auditEvent(
                    entity,
                    PURGED_ACTION,
                    at,
                    AuditDetails.json("permanent" to true),
                ),
            )
            vouchers.deleteLinesFor(id)
            vouchers.deleteChargesFor(id)
            paymentDetails.delete(id)
            val changed = vouchers.purgeSoftDeletedDraft(id)
            require(changed == 1) { "Only recycle bin drafts can be purged" }
        }
    }

    private fun ledgerDao() = database.ledgerDao()

    private suspend fun deriveJournalPosted(
        voucher: Voucher,
        at: Instant,
    ): List<JournalEntry> {
        if (!voucher.type.postsLedger()) return emptyList()
        if (voucher.type.requiresParty()) {
            require(voucher.partyId != null) {
                "Voucher must have a party to post to the ledger"
            }
        }
        val paymentAccountId = if (voucher.type.usesPaymentAccount()) {
            val details = paymentDetails.findForVoucher(voucher.id)
                ?: throw IllegalArgumentException(
                    "Payment details are required before posting",
                )
            val account = ledgerDao().findAccountById(details.accountId)
                ?: throw IllegalArgumentException("Unknown account: ${details.accountId}")
            require(account.firmId == voucher.firmId) {
                "Payment account belongs to a different firm"
            }
            val domainAccount = account.toDomain()
            require(domainAccount.deletedAt == null) { "Payment account is deleted" }
            require(domainAccount.type.isPaymentAccount) {
                "Payment account must be a cash, bank, or asset account"
            }
            account.id
        } else {
            null
        }
        requireLedgerAccount(
            voucher,
            voucher.ledgerAccountId?.let { ledgerDao().findAccountById(it)?.toDomain() },
            paymentAccountId,
        )
        val accounts = ledger.ensureSystemAccountsLocked(voucher.firmId, at)
        return ledgerDerivation.derivePosted(voucher, accounts, paymentAccountId, at)
    }

    private suspend fun deriveJournalCancelled(
        voucher: Voucher,
        at: Instant,
        cancellationDate: LocalDate,
    ): List<JournalEntry> {
        if (!voucher.type.postsLedger()) return emptyList()
        val entries = ledgerDao().entriesForVoucher(voucher.id).map { it.toDomain() }
        return ledgerDerivation.deriveReversal(voucher, entries, at, cancellationDate)
    }

    private suspend fun settingsFor(firmId: String): FirmSettings =
        settings.findByFirm(firmId)?.toDomain() ?: FirmSettings(firmId = firmId)

    private suspend fun itemsOf(voucher: Voucher): Map<String, Item> =
        voucher.lines.mapNotNull { it.itemId }.distinct()
            .mapNotNull { itemId -> items.findById(itemId)?.let { item -> itemId to item.toDomain() } }
            .toMap()

    private suspend fun derivePosted(
        voucher: Voucher,
        settings: FirmSettings,
        at: Instant,
    ): List<StockMovement> {
        val itemsById = itemsOf(voucher)
        // Batch rows are created on demand (per item, godown and batch number) inside the
        // posting transaction, so a rejected posting leaves none behind.
        val batchIds = mutableMapOf<Triple<String, String, String>, String>()
        for (line in voucher.lines) {
            val item = line.itemId?.let { itemsById[it] } ?: continue
            val number = line.batchNumber?.trim()?.ifEmpty { null } ?: continue
            if (!item.trackInventory || item.isService) continue
            val godowns = listOfNotNull(line.godownId ?: settings.defaultGodownId, line.toGodownId)
            for (godown in godowns) {
                val key = Triple(item.id, godown, number)
                val existing = batches.findByNumber(item.id, godown, number)
                val expiry = line.expiryDate?.toString()
                // Goods received with another expiry correct the batch; restoring an old document must not undo that.
                // A sales return does not: its line carries the expiry printed on the original sale.
                val received = voucher.type == VoucherType.PURCHASE ||
                    (voucher.type == VoucherType.STOCK_ADJUSTMENT && line.stockDirection == StockDirection.INWARD)
                if (existing != null && expiry != null && expiry != existing.expiryDate && voucher.status == VoucherStatus.DRAFT && received) {
                    batches.update(
                        existing.copy(
                            expiryDate = expiry,
                            sync = existing.sync.copy(updatedAt = at.toEpochMillis(), revision = existing.sync.revision + 1),
                        ),
                    )
                }
                batchIds[key] = existing?.id ?: Ulid.derived("batch", item.id, godown, number).toString().also { id ->
                    batches.insert(
                        BatchEntity(
                            id = id,
                            itemId = item.id,
                            godownId = godown,
                            batchNumber = number,
                            expiryDate = line.expiryDate?.toString(),
                            sync = syncFor(at, at, null, null),
                        ),
                    )
                }
            }
        }
        return derivation.derivePosted(voucher, itemsById, settings, at) { line, godown ->
            line.batchNumber?.trim()?.let { batchIds[Triple(line.itemId!!, godown, it)] } ?: line.batchId
        }
    }

    /** Moves each serial number in or out of stock; [reverse] undoes a posting (cancellation). */
    private suspend fun applySerials(voucher: Voucher, settings: FirmSettings, at: Instant, reverse: Boolean) {
        val itemsById = itemsOf(voucher)
        for (line in voucher.lines) {
            val item = line.itemId?.let { itemsById[it] } ?: continue
            if (!item.trackSerial || line.serialNumbers.isEmpty()) continue
            val direction = StockMovementDerivation.directionOf(voucher.type, line) ?: continue
            val inward = when (direction) {
                StockMovementDerivation.LineDirection.INWARD -> !reverse
                StockMovementDerivation.LineDirection.OUTWARD -> reverse
                StockMovementDerivation.LineDirection.TRANSFER -> null
            }
            for (raw in line.serialNumbers) {
                val serial = raw.trim()
                val existing = serials.findByNumber(item.id, serial)
                val next = InventoryRules.serialTransition(
                    item.name,
                    serial,
                    existing?.let { decodeEnum<SerialStatus>(it.status, "serial status") },
                    inward,
                    allowUnknown = settings.negativeStockAllowed,
                ).name.lowercase()
                if (existing == null) {
                    serials.insert(
                        SerialNumberEntity(
                            id = Ulid.derived("serial", item.id, serial).toString(),
                            itemId = item.id,
                            serialNumber = serial,
                            status = next,
                            voucherLineId = line.id,
                            sync = syncFor(at, at, null, null),
                        ),
                    )
                } else {
                    serials.update(
                        existing.copy(
                            status = next,
                            voucherLineId = line.id,
                            sync = existing.sync.copy(updatedAt = at.toEpochMillis(), revision = existing.sync.revision + 1),
                        ),
                    )
                }
            }
        }
    }

    private suspend fun enforceStock(
        movements: List<StockMovement>,
        settings: FirmSettings,
        reason: String = "",
    ) {
        if (settings.negativeStockAllowed) return
        val balances = mutableMapOf<StockKey, Quantity>()
        for (movement in movements) {
            // Batch stock is checked per batch; everything else per item and godown.
            val key = StockKey(movement.firmId, movement.itemId, movement.godownId, movement.batchId)
            val current = balances.getOrPut(key) {
                Quantity.ofScaledUnits(
                    movement.batchId?.let { stockMovements.balanceForBatch(it) }
                        ?: stockMovements.balanceForItemGodown(
                            movement.firmId,
                            movement.itemId,
                            movement.godownId,
                        ),
                )
            }
            val next = current + movement.quantity
            // Goods coming in are never refused, even while the balance is still below zero.
            require(movement.quantity >= Quantity.of(0) || next >= Quantity.of(0)) {
                val name = runCatching { items.findById(movement.itemId)?.name }.getOrNull() ?: movement.itemId
                val godown = runCatching { database.catalogDao().findGodownById(movement.godownId)?.name }.getOrNull() ?: movement.godownId
                reason + "Insufficient stock for $name in $godown (available ${current.format()}); " +
                    "allow negative stock in settings to override"
            }
            balances[key] = next
        }
    }

    private suspend fun allocateNumber(
        voucher: VoucherEntity,
        type: VoucherType,
        at: Instant,
    ): String {
        val documentType = type.documentTypeCode()
        val atMillis = at.toEpochMillis()
        val existing = sequences.get(voucher.firmId, documentType, voucher.financialYearId)
        // A synced device numbers in its own series (docs/10-server.md 6.5); standalone keeps the bare prefix.
        val sequence = existing ?: VoucherNumberSequenceEntity(
            firmId = voucher.firmId,
            documentType = documentType,
            financialYearId = voucher.financialYearId,
            nextNumber = 1L,
            prefix = VoucherNumbering.seriesPrefix(
                prefixFor(type, settings.findByFirm(voucher.firmId)?.invoicePrefix),
                database.syncDao().state()?.series,
            ),
            padding = DEFAULT_PADDING,
            createdAt = atMillis,
            updatedAt = atMillis,
        ).also { sequences.upsert(it) }
        val allocated = sequences.increment(
            firmId = voucher.firmId,
            documentType = documentType,
            financialYearId = voucher.financialYearId,
            updatedAt = atMillis,
        )
        return VoucherNumbering.format(sequence.prefix, allocated, sequence.padding)
    }

    private fun prefixFor(type: VoucherType, invoicePrefix: String?): String = when (type) {
        VoucherType.SALE -> invoicePrefix ?: "INV"
        VoucherType.PURCHASE -> "PUR"
        VoucherType.CREDIT_NOTE -> "CRN"
        VoucherType.DEBIT_NOTE -> "DBN"
        VoucherType.QUOTATION -> "QTN"
        VoucherType.PROFORMA -> "PRF"
        VoucherType.PAYMENT_IN -> "RCP"
        VoucherType.PAYMENT_OUT -> "PAY"
        VoucherType.EXPENSE -> "EXP"
        VoucherType.STOCK_ADJUSTMENT -> "ADJ"
        VoucherType.STOCK_TRANSFER -> "TRF"
        VoucherType.DELIVERY_CHALLAN -> "DC"
        VoucherType.CONTRA -> "CTR"
        VoucherType.SALES_ORDER -> "SO"
        VoucherType.PURCHASE_ORDER -> "PO"
    }

    /** Books lock: posting, cancelling and restoring are refused inside the locked period. */
    private suspend fun requireOpen(firmId: String, date: String) {
        requireBooksOpen(LocalDate.parse(date), database.lockedThrough(firmId))
    }

    private fun auditEvent(
        voucher: VoucherEntity,
        action: String,
        at: Instant,
        detailsJson: String? = null,
    ): AuditEventEntity = AuditEventEntity(
        id = Ulid.create(at.toEpochMilliseconds()).toString(),
        firmId = voucher.firmId,
        entityType = VOUCHER_ENTITY_TYPE,
        entityId = voucher.id,
        voucherId = voucher.id,
        action = action,
        detailsJson = detailsJson,
        actor = Access.actorId,
        createdAt = at.toEpochMilliseconds(),
    )

    private data class StockKey(
        val firmId: String,
        val itemId: String,
        val godownId: String,
        val batchId: String?,
    )

    private companion object {
        const val DEFAULT_PADDING = 4
        val SALES_SIDE = setOf(
            VoucherType.SALE, VoucherType.CREDIT_NOTE, VoucherType.QUOTATION, VoucherType.PROFORMA,
            VoucherType.DELIVERY_CHALLAN, VoucherType.SALES_ORDER,
        )
        const val VOUCHER_ENTITY_TYPE = "voucher"
        const val POSTED_ACTION = "voucher.posted"
        const val SHORT_CLOSED_ACTION = "voucher.short_closed"
        const val CANCELLED_ACTION = "voucher.cancelled"
        const val RESTORED_ACTION = "voucher.restored"
        const val DRAFT_CREATED_ACTION = "voucher.draft_created"
        const val DRAFT_DELETED_ACTION = "voucher.draft_deleted"
        const val DRAFT_RESTORED_ACTION = "voucher.draft_restored"
        const val PURGED_ACTION = "voucher.purged"
    }
}
