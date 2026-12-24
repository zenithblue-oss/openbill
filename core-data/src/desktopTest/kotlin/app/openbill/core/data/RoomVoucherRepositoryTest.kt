package app.openbill.core.data

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.openbill.core.database.AuditEventEntity
import app.openbill.core.database.DatabaseTransactionRunner
import app.openbill.core.database.OpenBillDatabase
import app.openbill.core.database.VoucherNumberSequenceEntity
import app.openbill.core.domain.model.VoucherStatus
import app.openbill.core.model.Money
import app.openbill.core.model.Ulid
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate

class RoomVoucherRepositoryTest {
    private lateinit var db: OpenBillDatabase
    private lateinit var repository: RoomVoucherRepository
    private lateinit var firms: RoomFirmRepository
    private lateinit var parties: RoomPartyRepository

    @BeforeTest
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder<OpenBillDatabase>()
            .setDriver(BundledSQLiteDriver())
            .build()
        val runner = DatabaseTransactionRunner(db)
        repository = RoomVoucherRepository(db, runner)
        firms = RoomFirmRepository(db, runner)
        parties = RoomPartyRepository(db, runner)
    }

    @AfterTest
    fun tearDown() {
        db.close()
    }

    @Test
    fun chargeTaxBasisModeTreatmentAndSacRoundTrip(): Unit = runBlocking {
        seedMasterData()
        val charges = listOf(
            testCharge(id = "charge-principal", sortOrder = 0).copy(hsnSac = "9965"),
            testCharge(id = "charge-explicit", sortOrder = 1).copy(
                taxBasis = app.openbill.core.tax.ChargeTaxBasis.EXPLICIT_RATE,
                taxMode = app.openbill.core.tax.TaxMode.INCLUSIVE,
                amount = Money.of(590L),
            ),
            app.openbill.core.domain.model.VoucherCharge.nonTaxable(
                id = "charge-none",
                name = "Handling",
                amount = Money.of(100L),
                sortOrder = 2,
            ),
        )
        val draft = testVoucher(charges = charges)
        repository.saveDraft(draft)

        assertEquals(charges, repository.findVoucher(draft.id)?.charges)
        val rows = db.voucherDao().chargesFor(draft.id)
        assertEquals(listOf("principal_supply", "explicit_rate", "non_taxable"), rows.map { it.taxBasis })
        assertEquals(listOf("exclusive", "inclusive", "exclusive"), rows.map { it.taxMode })
        assertEquals(listOf("taxable", "taxable", "non_gst"), rows.map { it.treatment })
        assertEquals(listOf("9965", null, null), rows.map { it.hsnSac })
    }

    @Test
    fun foreignCurrencyFieldsRoundTrip(): Unit = runBlocking {
        seedMasterData()
        val draft = testVoucher(
            lines = listOf(testLine().copy(foreignRate = Money.of(150L), foreignDiscount = Money.of(10L))),
            charges = listOf(testCharge().copy(foreignAmount = Money.of(6L))),
        ).copy(
            export = app.openbill.core.domain.model.ExportDetails(
                app.openbill.core.domain.model.ExportType.EXPORT_UNDER_LUT,
                currency = "USD",
                exchangeRate = app.openbill.core.model.Quantity.parse("83.2512"),
            ),
        )
        repository.saveDraft(draft)

        val back = assertNotNull(repository.findVoucher(draft.id))
        assertEquals("USD", back.currency)
        assertEquals(app.openbill.core.model.Quantity.parse("83.2512"), back.exchangeRate)
        assertEquals(draft.lines, back.lines)
        assertEquals(draft.charges, back.charges)
        // Rupee documents keep the columns null.
        repository.saveDraft(testVoucher(id = "voucher-2", lines = listOf(testLine(id = "line-2")), charges = emptyList()))
        val inr = assertNotNull(repository.findVoucher("voucher-2"))
        assertNull(inr.currency)
        assertNull(inr.lines.single().foreignRate)
    }

    @Test
    fun proportionalChargePortionsRoundTripAndAreReplacedOnSave(): Unit = runBlocking {
        seedMasterData()
        val portion = { rate: Int, taxable: Long, tax: Long ->
            app.openbill.core.domain.model.VoucherChargePortion(
                treatment = app.openbill.core.tax.TaxTreatment.TAXABLE,
                taxRate = app.openbill.core.model.Rate.ofPercent(rate),
                cessRate = app.openbill.core.model.Rate.ofBasisPoints(0),
                taxableValue = Money.of(taxable),
                taxAmount = Money.of(tax),
                total = Money.of(taxable + tax),
            )
        }
        val charge = testCharge(id = "charge-split", sortOrder = 0).copy(
            amount = Money.of(12_000L),
            taxRate = app.openbill.core.model.Rate.ofPercent(18),
            taxAmount = Money.of(860L),
            total = Money.of(12_860L),
            portions = listOf(portion(5, 10_000L, 500L), portion(18, 2_000L, 360L)),
        )
        val draft = testVoucher(charges = listOf(charge))
        repository.saveDraft(draft)
        assertEquals(listOf(charge), repository.findVoucher(draft.id)?.charges)
        assertEquals(2, db.voucherDao().portionsFor(draft.id).size)

        repository.saveDraft(draft.copy(charges = listOf(testCharge(id = "charge-plain", sortOrder = 0))))
        assertTrue(db.voucherDao().portionsFor(draft.id).isEmpty())
    }

    @Test
    fun saveDraftReplacesLinesAndChargesAndObservesDateRange(): Unit = runBlocking {
        seedMasterData()
        val draft = testVoucher()
        repository.saveDraft(draft)
        assertEquals(draft, repository.findVoucher(draft.id))

        val updated = draft.copy(
            lines = listOf(testLine(id = "line-2", lineNumber = 1, rate = Money.of(9_000L))),
            charges = listOf(testCharge(id = "charge-2")),
            notes = "Updated draft",
            updatedAt = Instant.fromEpochMilliseconds(UPDATED_MILLIS + 1_000L),
        )
        repository.saveDraft(updated)

        assertEquals(updated, repository.findVoucher(draft.id))
        assertEquals(listOf("line-2"), db.voucherDao().linesFor(draft.id).map { it.id })
        assertEquals(listOf("charge-2"), db.voucherDao().chargesFor(draft.id).map { it.id })
        assertEquals(
            listOf(updated),
            repository.observeVouchers(
                firmId = "firm-1",
                fromDate = LocalDate(2026, 5, 1),
                toDate = LocalDate(2026, 5, 31),
            ).first(),
        )
        assertTrue(
            repository.observeVouchers(
                firmId = "firm-1",
                fromDate = LocalDate(2026, 6, 1),
                toDate = LocalDate(2026, 6, 30),
            ).first().isEmpty(),
        )
        assertEquals(updated, repository.observeVoucher(draft.id).first())
    }

    @Test
    fun deleteDraftRemovesDraftAndRejectsPostedVouchers(): Unit = runBlocking {
        seedMasterData()
        val draft = testVoucher()
        repository.saveDraft(draft)
        repository.deleteDraft(draft.id)
        assertNull(repository.findVoucher(draft.id))
        assertEquals(0, db.voucherDao().lineCount(draft.id))
        assertTrue(db.voucherDao().chargesFor(draft.id).isEmpty())

        val postedDraft = testVoucher(id = "voucher-2")
        repository.saveDraft(postedDraft)
        repository.post(postedDraft.id, POSTED_AT)
        val failure = runCatching { repository.deleteDraft(postedDraft.id) }
        assertIs<IllegalArgumentException>(failure.exceptionOrNull())
        assertEquals(VoucherStatus.POSTED, repository.findVoucher(postedDraft.id)?.status)

        val overwrite = runCatching { repository.saveDraft(postedDraft) }
        assertIs<IllegalArgumentException>(overwrite.exceptionOrNull())
        assertEquals(VoucherStatus.POSTED, repository.findVoucher(postedDraft.id)?.status)

        val missing = runCatching { repository.deleteDraft("missing") }
        assertIs<IllegalArgumentException>(missing.exceptionOrNull())
    }

    @Test
    fun postAllocatesNumberWritesAuditAndRejectsSecondPost(): Unit = runBlocking {
        seedMasterData()
        val draft = testVoucher()
        repository.saveDraft(draft)

        val posted = repository.post(draft.id, POSTED_AT)

        assertEquals(VoucherStatus.POSTED, posted.status)
        assertEquals("INV-0001", posted.number)
        assertEquals(POSTED_AT, posted.postedAt)
        assertEquals(POSTED_AT, posted.updatedAt)
        assertEquals(draft.lines, posted.lines)
        assertEquals(draft.charges, posted.charges)

        val entity = assertNotNull(db.voucherDao().findById(draft.id))
        assertEquals("posted", entity.status)
        assertEquals("INV-0001", entity.number)
        assertEquals(2L, entity.sync.revision)
        assertEquals(
            2L,
            db.voucherNumberSequenceDao().get("firm-1", "sale", "fy-1")?.nextNumber,
        )

        val audit = auditEvents(draft.id).single()
        assertEquals("voucher.posted", audit.action)
        assertEquals("voucher", audit.entityType)
        assertEquals(draft.id, audit.entityId)
        assertEquals(draft.id, audit.voucherId)
        assertEquals(POSTED_MILLIS, audit.createdAt)
        assertTrue(Ulid.isValid(audit.id))

        val second = runCatching { repository.post(draft.id, POSTED_AT) }
        assertIs<IllegalArgumentException>(second.exceptionOrNull())
        assertEquals(
            2L,
            db.voucherNumberSequenceDao().get("firm-1", "sale", "fy-1")?.nextNumber,
        )
        assertEquals(1, auditEvents(draft.id).size)
    }

    @Test
    fun sequencesAreScopedByFinancialYear(): Unit = runBlocking {
        seedMasterData()
        firms.saveFinancialYear(
            testFinancialYear(
                id = "fy-2",
                startDate = LocalDate(2027, 4, 1),
                endDate = LocalDate(2028, 3, 31),
            ),
        )

        repository.saveDraft(
            testVoucher(
                id = "voucher-1",
                lines = listOf(testLine(id = "line-1")),
                charges = listOf(testCharge(id = "charge-1")),
            ),
        )
        repository.saveDraft(
            testVoucher(
                id = "voucher-2",
                lines = listOf(testLine(id = "line-2")),
                charges = listOf(testCharge(id = "charge-2")),
            ),
        )
        repository.saveDraft(
            testVoucher(
                id = "voucher-3",
                financialYearId = "fy-2",
                date = LocalDate(2027, 5, 10),
                lines = listOf(testLine(id = "line-3")),
                charges = listOf(testCharge(id = "charge-3")),
            ),
        )

        val numbers = listOf("voucher-1", "voucher-2", "voucher-3").map {
            repository.post(it, POSTED_AT).number
        }

        assertEquals(listOf("INV-0001", "INV-0002", "INV-0001"), numbers)
        assertEquals(
            3L,
            db.voucherNumberSequenceDao().get("firm-1", "sale", "fy-1")?.nextNumber,
        )
        assertEquals(
            2L,
            db.voucherNumberSequenceDao().get("firm-1", "sale", "fy-2")?.nextNumber,
        )
    }

    @Test
    fun changedInvoicePrefixAppliesWithinTheYearAndNeverReusesANumber(): Unit = runBlocking {
        seedMasterData()
        // One year that is still running whenever this test runs, and one that ended.
        firms.saveFinancialYear(testFinancialYear(endDate = LocalDate(2099, 3, 31)))
        firms.saveFinancialYear(testFinancialYear(id = "fy-old", startDate = LocalDate(2020, 4, 1), endDate = LocalDate(2021, 3, 31)))
        val numbers = listOf("INV", "BILL", "INV").mapIndexed { i, prefix ->
            firms.saveSettings(testSettings(invoicePrefix = prefix))
            listOf("fy-1" to LocalDate(2026, 5, 10), "fy-old" to LocalDate(2021, 3, 31)).map { (year, date) ->
                val id = "$year-$i"
                repository.saveDraft(testVoucher(id = id, financialYearId = year, date = date, lines = listOf(testLine(id = "$id-l")), charges = emptyList()))
                repository.post(id, POSTED_AT).number
            }
        }
        assertEquals(listOf("INV-0001", "BILL-0002", "INV-0003"), numbers.map { it[0] })
        assertEquals(listOf("INV-0001", "INV-0002", "INV-0003"), numbers.map { it[1] }, "a late invoice keeps its year's prefix")
    }

    @Test
    fun cancelRetainsNumberWritesAuditAndRejectsDraft(): Unit = runBlocking {
        seedMasterData()
        val draft = testVoucher()
        repository.saveDraft(draft)
        repository.post(draft.id, POSTED_AT)

        val cancelled = repository.cancel(draft.id, "Customer cancelled", CANCELLED_AT)

        assertEquals(VoucherStatus.CANCELLED, cancelled.status)
        assertEquals("INV-0001", cancelled.number)
        assertEquals("Customer cancelled", cancelled.cancellationReason)
        assertEquals(CANCELLED_AT, cancelled.cancelledAt)
        assertEquals(POSTED_AT, cancelled.postedAt)
        assertEquals(CANCELLED_AT, cancelled.updatedAt)

        val entity = assertNotNull(db.voucherDao().findById(draft.id))
        assertEquals("cancelled", entity.status)
        assertEquals("INV-0001", entity.number)
        assertEquals("Customer cancelled", entity.cancellationReason)
        assertEquals(3L, entity.sync.revision)

        val audits = auditEvents(draft.id)
        assertEquals(2, audits.size)
        val cancellation = audits.single { it.action == "voucher.cancelled" }
        assertEquals(draft.id, cancellation.voucherId)
        assertEquals(CANCELLED_MILLIS, cancellation.createdAt)
        assertTrue(Ulid.isValid(cancellation.id))
        assertEquals(
            2L,
            db.voucherNumberSequenceDao().get("firm-1", "sale", "fy-1")?.nextNumber,
        )

        val draft2 = testVoucher(
            id = "voucher-2",
            lines = listOf(testLine(id = "line-2")),
            charges = listOf(testCharge(id = "charge-2")),
        )
        repository.saveDraft(draft2)
        val failure = runCatching {
            repository.cancel(draft2.id, "Not posted", CANCELLED_AT)
        }
        assertIs<IllegalArgumentException>(failure.exceptionOrNull())
        assertEquals(VoucherStatus.DRAFT, repository.findVoucher(draft2.id)?.status)
        assertTrue(auditEvents(draft2.id).isEmpty())
    }

    @Test
    fun saveDraftRollsBackVoucherAndLinesOnFailure(): Unit = runBlocking {
        seedMasterData()
        val original = testVoucher()
        repository.saveDraft(original)

        val broken = original.copy(
            lines = listOf(testLine(id = "bad-line", itemId = "missing-item")),
            charges = emptyList(),
            notes = "Should roll back",
            updatedAt = Instant.fromEpochMilliseconds(UPDATED_MILLIS + 2_000L),
        )
        val failure = runCatching { repository.saveDraft(broken) }
        assertTrue(failure.isFailure)

        assertEquals(original, repository.findVoucher(original.id))
        assertEquals(listOf("line-1"), db.voucherDao().linesFor(original.id).map { it.id })
        assertEquals(listOf("charge-1"), db.voucherDao().chargesFor(original.id).map { it.id })
    }

    @Test
    fun postRollsBackSequenceAndAuditWhenVoucherUpdateFails(): Unit = runBlocking {
        seedMasterData()
        db.voucherNumberSequenceDao().upsert(
            VoucherNumberSequenceEntity(
                firmId = "firm-1",
                documentType = "sale",
                financialYearId = "fy-1",
                nextNumber = 1L,
                prefix = "INV",
                padding = 4,
                createdAt = CREATED_MILLIS,
                updatedAt = UPDATED_MILLIS,
            ),
        )
        val conflicting = testVoucher(
            id = "voucher-conflict",
            lines = emptyList(),
            charges = emptyList(),
        ).toEntity(null).copy(
            number = "INV-0001",
            status = "posted",
            postedAt = POSTED_MILLIS,
        )
        db.voucherDao().insert(conflicting)

        val draft = testVoucher(
            id = "voucher-draft",
            lines = listOf(testLine(id = "line-draft")),
            charges = listOf(testCharge(id = "charge-draft")),
        )
        repository.saveDraft(draft)

        val failure = runCatching { repository.post(draft.id, POSTED_AT) }
        assertTrue(failure.isFailure)

        val unchanged = assertNotNull(repository.findVoucher(draft.id))
        assertEquals(VoucherStatus.DRAFT, unchanged.status)
        assertNull(unchanged.number)
        assertNull(unchanged.postedAt)
        assertEquals(
            1L,
            db.voucherNumberSequenceDao().get("firm-1", "sale", "fy-1")?.nextNumber,
        )
        assertTrue(auditEvents(draft.id).isEmpty())
    }

    private suspend fun seedMasterData(invoicePrefix: String = "INV") {
        firms.saveFirm(testFirm())
        firms.saveSettings(testSettings(invoicePrefix = invoicePrefix))
        firms.saveFinancialYear(testFinancialYear())
        parties.saveParty(testParty())
    }

    private suspend fun auditEvents(voucherId: String): List<AuditEventEntity> =
        db.auditDao().observeForEntity("firm-1", "voucher", voucherId).first().filter { it.action != "voucher.draft_created" }
}
