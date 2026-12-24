package app.openbill.core.data

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.openbill.core.database.DatabaseTransactionRunner
import app.openbill.core.database.OpenBillDatabase
import app.openbill.core.domain.model.StockDirection
import app.openbill.core.domain.model.VoucherStatus
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.model.Quantity
import app.openbill.core.domain.model.SerialStatus
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

class RoomStockPostingTest {
    private lateinit var db: OpenBillDatabase
    private lateinit var repository: RoomVoucherRepository
    private lateinit var firms: RoomFirmRepository
    private lateinit var catalog: RoomCatalogRepository
    private lateinit var stock: RoomStockRepository
    private lateinit var parties: RoomPartyRepository

    @BeforeTest
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder<OpenBillDatabase>()
            .setDriver(BundledSQLiteDriver())
            .build()
        val runner = DatabaseTransactionRunner(db)
        repository = RoomVoucherRepository(db, runner)
        firms = RoomFirmRepository(db, runner)
        catalog = RoomCatalogRepository(db, runner)
        stock = RoomStockRepository(db)
        parties = RoomPartyRepository(db, runner)
    }

    @AfterTest
    fun tearDown() {
        db.close()
    }

    @Test
    fun salePostingCreatesNegativeStock(): Unit = runBlocking {
        seedMasterData(negativeStockAllowed = true)
        val draft = voucher(
            VoucherType.SALE,
            line = testLine(itemId = ITEM_ID, quantity = Quantity.of(5)),
        )
        repository.saveDraft(draft)

        val posted = repository.post(draft.id, POSTED_AT)

        assertEquals(VoucherStatus.POSTED, posted.status)
        assertEquals(Quantity.of(5) * -1L, balance())
        val movements = movements(draft.id)
        assertEquals(1, movements.size)
        assertEquals(Quantity.of(5) * -1L, movements.single().quantity)
        assertEquals("line-1", movements.single().voucherLineId)
        assertEquals("godown-1", movements.single().godownId)
        assertEquals(draft.date, movements.single().date)
        assertEquals(Quantity.of(5) * -1L, stock.observeBalance("firm-1", ITEM_ID, "godown-1").first())
    }

    @Test
    fun purchasePostingCreatesPositiveStock(): Unit = runBlocking {
        seedMasterData()
        val draft = voucher(
            VoucherType.PURCHASE,
            line = testLine(itemId = ITEM_ID, quantity = Quantity.of(5)),
        )
        repository.saveDraft(draft)

        repository.post(draft.id, POSTED_AT)

        assertEquals(Quantity.of(5), balance())
        assertEquals(Quantity.of(5), movements(draft.id).single().quantity)

        // Recorded quantities would lose their meaning, so unit and tracking are fixed from here on.
        listOf(testItem().copy(unitId = "unit-2"), testItem().copy(trackBatch = true), testItem().copy(trackSerial = true)).forEach {
            assertIs<IllegalArgumentException>(runCatching { catalog.saveItem(it) }.exceptionOrNull())
        }
        catalog.saveItem(testItem(name = "Renamed"))
        assertEquals("Renamed", catalog.findItem(ITEM_ID)?.name)
    }

    @Test
    fun purchaseIsAcceptedWhileStockStaysNegativeAndSalesAreNot(): Unit = runBlocking {
        seedMasterData(negativeStockAllowed = true)
        repository.saveDraft(voucher(VoucherType.SALE, id = "s1", line = testLine(id = "s1l", itemId = ITEM_ID, quantity = Quantity.of(10))))
        repository.post("s1", POSTED_AT)
        firms.saveSettings(testSettings(negativeStockAllowed = false))

        repository.saveDraft(voucher(VoucherType.PURCHASE, id = "p1", line = testLine(id = "p1l", itemId = ITEM_ID, quantity = Quantity.of(5))))
        repository.post("p1", POSTED_AT)
        assertEquals(Quantity.of(5) * -1L, balance())

        repository.saveDraft(voucher(VoucherType.SALE, id = "s2", line = testLine(id = "s2l", itemId = ITEM_ID, quantity = Quantity.of(1))))
        assertIs<IllegalArgumentException>(runCatching { repository.post("s2", POSTED_AT) }.exceptionOrNull())
    }

    @Test
    fun creditNotePostingCreatesPositiveStock(): Unit = runBlocking {
        seedMasterData()
        val draft = voucher(
            VoucherType.CREDIT_NOTE,
            line = testLine(itemId = ITEM_ID, quantity = Quantity.of(3)),
        )
        repository.saveDraft(draft)

        repository.post(draft.id, POSTED_AT)

        assertEquals(Quantity.of(3), balance())
        assertEquals(Quantity.of(3), movements(draft.id).single().quantity)
    }

    @Test
    fun aReturnWhoseGoodsWereSoldAgainSaysWhyItCannotBeCancelled(): Unit = runBlocking {
        seedMasterData()
        repository.saveDraft(voucher(VoucherType.CREDIT_NOTE, id = "cn", line = testLine(id = "cnl", itemId = ITEM_ID, quantity = Quantity.of(3))))
        repository.post("cn", POSTED_AT)
        repository.saveDraft(voucher(VoucherType.SALE, id = "s1", line = testLine(id = "s1l", itemId = ITEM_ID, quantity = Quantity.of(3))))
        repository.post("s1", POSTED_AT)
        val refused = runCatching { repository.cancel("cn", "wrong", POSTED_AT) }.exceptionOrNull()
        assertIs<IllegalArgumentException>(refused)
        assertEquals(true, refused.message?.startsWith("The goods of this return are no longer in stock"), refused.message)
    }

    @Test
    fun debitNotePostingCreatesNegativeStock(): Unit = runBlocking {
        seedMasterData(negativeStockAllowed = true)
        val draft = voucher(
            VoucherType.DEBIT_NOTE,
            line = testLine(itemId = ITEM_ID, quantity = Quantity.of(3)),
        )
        repository.saveDraft(draft)

        repository.post(draft.id, POSTED_AT)

        assertEquals(Quantity.of(3) * -1L, balance())
        assertEquals(Quantity.of(3) * -1L, movements(draft.id).single().quantity)
    }

    @Test
    fun adjustmentsUseExplicitLineDirectionAndPersistIt(): Unit = runBlocking {
        seedMasterData()
        val inward = voucher(
            VoucherType.STOCK_ADJUSTMENT,
            id = "adjustment-in",
            line = testLine(
                itemId = ITEM_ID,
                quantity = Quantity.of(5),
                stockDirection = StockDirection.INWARD,
            ),
        )
        val outward = voucher(
            VoucherType.STOCK_ADJUSTMENT,
            id = "adjustment-out",
            line = testLine(
                id = "line-out",
                itemId = ITEM_ID,
                quantity = Quantity.of(2),
                stockDirection = StockDirection.OUTWARD,
            ),
        )
        repository.saveDraft(inward)
        repository.saveDraft(outward)

        repository.post(inward.id, POSTED_AT)
        repository.post(outward.id, POSTED_AT)

        assertEquals(Quantity.of(3), balance())
        assertEquals(
            StockDirection.INWARD,
            repository.findVoucher(inward.id)?.lines?.single()?.stockDirection,
        )
        assertEquals(
            "inward",
            db.voucherDao().linesFor(inward.id).single().stockDirection,
        )
        assertEquals(
            listOf(Quantity.of(5), Quantity.of(2) * -1L),
            listOf(movements(inward.id).single().quantity, movements(outward.id).single().quantity),
        )
    }

    @Test
    fun cancellationWritesExactOppositesAndReturnsBalanceToZero(): Unit = runBlocking {
        seedMasterData(negativeStockAllowed = true)
        val draft = voucher(
            VoucherType.SALE,
            line = testLine(itemId = ITEM_ID, quantity = Quantity.of(5), batchId = null),
        )
        repository.saveDraft(draft)
        repository.post(draft.id, POSTED_AT)

        val original = movements(draft.id).single()
        val cancellationAt = Instant.parse("2026-05-20T10:00:00Z")
        repository.cancel(draft.id, "Customer request", cancellationAt)

        val allMovements = movements(draft.id)
        assertEquals(2, allMovements.size)
        assertEquals(original, allMovements.first())
        val reversal = allMovements.last()
        assertEquals(original.quantity * -1L, reversal.quantity)
        assertEquals(original.godownId, reversal.godownId)
        assertEquals(original.voucherLineId, reversal.voucherLineId)
        assertEquals(
            cancellationAt.toLocalDateTime(TimeZone.currentSystemDefault()).date,
            reversal.date,
        )
        assertEquals(Quantity.of(0), original.quantity + reversal.quantity)
        assertEquals(Quantity.of(0), balance())
        assertEquals(VoucherStatus.CANCELLED, repository.findVoucher(draft.id)?.status)
    }

    @Test
    fun noNegativeStockRejectionRollsBackStatusNumberSequenceAuditAndStock(): Unit = runBlocking {
        seedMasterData(negativeStockAllowed = false)
        val draft = voucher(
            VoucherType.SALE,
            line = testLine(itemId = ITEM_ID, quantity = Quantity.of(5)),
        )
        repository.saveDraft(draft)

        val failure = runCatching { repository.post(draft.id, POSTED_AT) }
        assertIs<IllegalArgumentException>(failure.exceptionOrNull())

        val stored = repository.findVoucher(draft.id)
        assertEquals(VoucherStatus.DRAFT, stored?.status)
        assertNull(stored?.number)
        assertNull(stored?.postedAt)
        assertNull(db.voucherNumberSequenceDao().get("firm-1", "sale", "fy-1"))
        assertTrue(db.auditDao().observeForEntity("firm-1", "voucher", draft.id).first().none { it.action != "voucher.draft_created" })
        assertTrue(movements(draft.id).isEmpty())
        assertEquals(Quantity.of(0), balance())
    }

    @Test
    fun cancellationReversalThatWouldGoNegativeIsRejectedAndRolledBack(): Unit = runBlocking {
        seedMasterData(negativeStockAllowed = false)
        val purchase = voucher(
            VoucherType.PURCHASE,
            id = "purchase-1",
            line = testLine(id = "purchase-line", itemId = ITEM_ID, quantity = Quantity.of(5)),
        )
        val sale = voucher(
            VoucherType.SALE,
            id = "sale-1",
            line = testLine(id = "sale-line", itemId = ITEM_ID, quantity = Quantity.of(4)),
        )
        repository.saveDraft(purchase)
        repository.saveDraft(sale)
        repository.post(purchase.id, POSTED_AT)
        repository.post(sale.id, POSTED_AT)
        assertEquals(Quantity.of(1), balance())

        val failure = runCatching {
            repository.cancel(purchase.id, "Supplier return", POSTED_AT)
        }
        assertIs<IllegalArgumentException>(failure.exceptionOrNull())

        assertEquals(VoucherStatus.POSTED, repository.findVoucher(purchase.id)?.status)
        assertEquals(1, movements(purchase.id).size)
        assertEquals(Quantity.of(1), balance())
        assertEquals(1, db.auditDao().observeForEntity("firm-1", "voucher", purchase.id).first().count { it.action != "voucher.draft_created" })
    }

    @Test
    fun duplicatePostAndCancelDoNotDuplicateMovements(): Unit = runBlocking {
        seedMasterData(negativeStockAllowed = true)
        val draft = voucher(
            VoucherType.SALE,
            line = testLine(itemId = ITEM_ID, quantity = Quantity.of(5)),
        )
        repository.saveDraft(draft)
        repository.post(draft.id, POSTED_AT)

        assertIs<IllegalArgumentException>(
            runCatching { repository.post(draft.id, POSTED_AT) }.exceptionOrNull(),
        )
        assertEquals(1, movements(draft.id).size)

        repository.cancel(draft.id, "Customer request", POSTED_AT)

        assertIs<IllegalArgumentException>(
            runCatching { repository.cancel(draft.id, "Customer request", POSTED_AT) }
                .exceptionOrNull(),
        )
        assertEquals(2, movements(draft.id).size)
        assertEquals(Quantity.of(0), balance())
    }

    @Test
    fun servicesAndUntrackedItemsDoNotCreateMovements(): Unit = runBlocking {
        seedMasterData()
        catalog.saveItem(
            testItem(
                id = "service-1",
                name = "Installation",
                isService = true,
                trackInventory = false,
            ),
        )
        catalog.saveItem(testItem(id = "untracked-1", name = "Freight", trackInventory = false))
        val draft = voucher(
            VoucherType.SALE,
            lines = listOf(
                testLine(id = "service-line", itemId = "service-1"),
                testLine(id = "untracked-line", lineNumber = 2, itemId = "untracked-1"),
            ),
        )
        repository.saveDraft(draft)

        repository.post(draft.id, POSTED_AT)

        assertTrue(movements(draft.id).isEmpty())
        assertEquals(Quantity.of(0), balance())
    }

    @Test
    fun serialNumbersMoveInAndOutAndDuplicatesAreRejected(): Unit = runBlocking {
        seedMasterData()
        catalog.saveItem(testItem().copy(trackSerial = true))
        val purchase = voucher(
            VoucherType.PURCHASE,
            id = "p1",
            line = testLine(id = "p1l", itemId = ITEM_ID, quantity = Quantity.of(2)).copy(serialNumbers = listOf("IMEI1", "IMEI2")),
        )
        repository.saveDraft(purchase)
        repository.post(purchase.id, POSTED_AT)
        val again = voucher(
            VoucherType.PURCHASE,
            id = "p2",
            line = testLine(id = "p2l", itemId = ITEM_ID, quantity = Quantity.of(1)).copy(serialNumbers = listOf("IMEI2")),
        )
        repository.saveDraft(again)
        assertIs<IllegalArgumentException>(runCatching { repository.post(again.id, POSTED_AT) }.exceptionOrNull())
        assertEquals(VoucherStatus.DRAFT, repository.findVoucher(again.id)?.status)

        val sale = voucher(
            VoucherType.SALE,
            id = "s1",
            line = testLine(id = "s1l", itemId = ITEM_ID, quantity = Quantity.of(1)).copy(serialNumbers = listOf("IMEI1")),
        )
        repository.saveDraft(sale)
        repository.post(sale.id, POSTED_AT)
        val statuses = { runBlocking { stock.observeSerials(ITEM_ID).first().associate { it.serialNumber to it.status } } }
        assertEquals(mapOf("IMEI1" to SerialStatus.OUT, "IMEI2" to SerialStatus.IN_STOCK), statuses())
        assertEquals(Quantity.of(1), balance())

        repository.cancel(sale.id, "Customer request", POSTED_AT)
        assertEquals(SerialStatus.IN_STOCK, statuses()["IMEI1"])

        // Serial tracking switched off by mistake can come back: every entry has its serials.
        catalog.saveItem(testItem())
        catalog.saveItem(testItem().copy(trackSerial = true))
        assertEquals(true, catalog.findItem(ITEM_ID)?.trackSerial)
    }

    @Test
    fun batchesAreCreatedPerGodownAndCheckedPerBatch(): Unit = runBlocking {
        seedMasterData()
        catalog.saveGodown(testGodown(id = "godown-2", name = "Shop").copy(isDefault = false))
        catalog.saveItem(testItem().copy(trackBatch = true))
        val purchase = voucher(
            VoucherType.PURCHASE,
            id = "p1",
            line = testLine(id = "p1l", itemId = ITEM_ID, quantity = Quantity.of(5))
                .copy(batchNumber = "B1", expiryDate = LocalDate(2027, 1, 31)),
        )
        repository.saveDraft(purchase)
        repository.post(purchase.id, POSTED_AT)
        val batch = stock.observeBatches(ITEM_ID).first().single()
        assertEquals("B1", batch.batchNumber)
        assertEquals(LocalDate(2027, 1, 31), batch.expiryDate)
        // Near-expiry: in stock and due by the date asked; nothing due before it.
        assertEquals(listOf(batch to Quantity.of(5)), stock.observeExpiringBatches("firm-1", LocalDate(2027, 1, 31)).first())
        assertEquals(0, stock.observeExpiringBatches("firm-1", LocalDate(2027, 1, 30)).first().size)
        assertEquals(batch.id, movements(purchase.id).single().batchId)

        val wrongBatch = voucher(
            VoucherType.SALE,
            id = "s1",
            line = testLine(id = "s1l", itemId = ITEM_ID, quantity = Quantity.of(1)).copy(batchNumber = "B2"),
        )
        repository.saveDraft(wrongBatch)
        assertIs<IllegalArgumentException>(runCatching { repository.post(wrongBatch.id, POSTED_AT) }.exceptionOrNull())
        assertEquals(1, stock.observeBatches(ITEM_ID).first().size)

        val transfer = testVoucher(
            id = "t1",
            type = VoucherType.STOCK_TRANSFER,
            lines = listOf(
                testLine(id = "t1l", itemId = ITEM_ID, quantity = Quantity.of(2), godownId = "godown-1")
                    .copy(batchNumber = "B1", toGodownId = "godown-2"),
            ),
            charges = emptyList(),
        ).copy(partyId = null)
        repository.saveDraft(transfer)
        repository.post(transfer.id, POSTED_AT)
        assertEquals(Quantity.of(3), balance())
        assertEquals(Quantity.of(2), stock.balance("firm-1", ITEM_ID, "godown-2"))
        assertEquals(2, stock.observeBatches(ITEM_ID).first().size)
        // Purchase cost carries into the movement for valuation.
        assertTrue(movements(purchase.id).single().unitCost != null)

        // Tracking switched off by mistake can come back: every entry has its batch.
        catalog.saveItem(testItem())
        catalog.saveItem(testItem().copy(trackBatch = true))

        // The next purchase of the batch corrects a wrong expiry; a sale or a sales return does not.
        listOf(
            VoucherType.PURCHASE to LocalDate(2027, 2, 28),
            VoucherType.SALE to LocalDate(2030, 1, 1),
            VoucherType.CREDIT_NOTE to LocalDate(2030, 1, 1),
        ).forEach { (type, expiry) ->
            val id = "fix-${type.name}"
            repository.saveDraft(
                voucher(
                    type,
                    id = id,
                    line = testLine(id = "$id-l", itemId = ITEM_ID, quantity = Quantity.of(1)).copy(batchNumber = "B1", expiryDate = expiry),
                ),
            )
            repository.post(id, POSTED_AT)
            assertEquals(LocalDate(2027, 2, 28), stock.observeBatches(ITEM_ID).first().single { it.id == batch.id }.expiryDate)
        }
        // So does an adjustment that adds stock.
        repository.saveDraft(
            voucher(
                VoucherType.STOCK_ADJUSTMENT,
                id = "adj",
                line = testLine(id = "adj-l", itemId = ITEM_ID, quantity = Quantity.of(1), stockDirection = StockDirection.INWARD)
                    .copy(batchNumber = "B1", expiryDate = LocalDate(2027, 3, 31)),
            ),
        )
        repository.post("adj", POSTED_AT)
        assertEquals(LocalDate(2027, 3, 31), stock.observeBatches(ITEM_ID).first().single { it.id == batch.id }.expiryDate)

        // Stock moved without a batch while tracking was off: now it stays off.
        catalog.saveItem(testItem())
        repository.saveDraft(voucher(VoucherType.PURCHASE, id = "loose", line = testLine(id = "loose-l", itemId = ITEM_ID, quantity = Quantity.of(1))))
        repository.post("loose", POSTED_AT)
        assertIs<IllegalArgumentException>(runCatching { catalog.saveItem(testItem().copy(trackBatch = true)) }.exceptionOrNull())
    }

    private suspend fun seedMasterData(
        negativeStockAllowed: Boolean = false,
        defaultGodownId: String? = "godown-1",
    ) {
        firms.saveFirm(testFirm())
        firms.saveSettings(
            testSettings(
                defaultGodownId = defaultGodownId,
                negativeStockAllowed = negativeStockAllowed,
            ),
        )
        firms.saveFinancialYear(testFinancialYear())
        parties.saveParty(testParty())
        catalog.saveCategory(testCategory())
        catalog.saveUnit(testUnit())
        catalog.saveGodown(testGodown())
        catalog.saveItem(testItem())
    }

    private fun voucher(
        type: VoucherType,
        id: String = "voucher-1",
        line: app.openbill.core.domain.model.VoucherLine = testLine(itemId = ITEM_ID),
        lines: List<app.openbill.core.domain.model.VoucherLine> = listOf(line),
    ) = testVoucher(
        id = id,
        type = type,
        lines = lines,
        charges = emptyList(),
    )

    private suspend fun movements(voucherId: String) =
        db.stockMovementDao().movementsForVoucher(voucherId).map { it.toDomain() }

    private suspend fun balance(): Quantity = stock.balance("firm-1", ITEM_ID, "godown-1")

    private companion object {
        const val ITEM_ID = "item-1"
        val POSTED_AT: Instant = Instant.parse("2026-05-10T09:00:00Z")
    }
}
