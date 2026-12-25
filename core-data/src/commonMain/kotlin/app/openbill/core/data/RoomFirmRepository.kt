package app.openbill.core.data

import app.openbill.core.database.AuditTriggers
import app.openbill.core.database.DatabaseTransactionRunner
import app.openbill.core.database.OpenBillDatabase
import app.openbill.core.database.VoucherNumberSequenceEntity
import app.openbill.core.domain.model.Access
import app.openbill.core.domain.model.FinancialYear
import app.openbill.core.domain.model.Firm
import app.openbill.core.domain.model.FirmSettings
import app.openbill.core.domain.model.Permission
import app.openbill.core.domain.model.VoucherNumbering
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.domain.model.booksLockedThrough
import app.openbill.core.domain.repository.FirmRepository
import app.openbill.core.domain.repository.SyncActiveException
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

class RoomFirmRepository(
    private val database: OpenBillDatabase,
    private val transactions: DatabaseTransactionRunner = DatabaseTransactionRunner(database),
) : FirmRepository {
    private val firms get() = database.firmDao()
    private val settings get() = database.firmSettingsDao()
    private val financialYears get() = database.financialYearDao()

    override fun observeFirms(): Flow<List<Firm>> =
        firms.observeActive().map { values -> values.map { it.toDomain() } }

    override suspend fun findFirm(id: String): Firm? = firms.findById(id)?.toDomain()

    override suspend fun saveFirm(firm: Firm) {
        Access.require(Permission.SETTINGS)
        transactions.write("firm.save") {
            val existing = firms.findById(firm.id)
            // Adding a business stays with the owner even when managers may change settings.
            if (existing == null) Access.require(Permission.OWNER_CONTROLS)
            val entity = firm.toEntity(existing)
            if (existing == null) {
                firms.insert(entity)
            } else {
                firms.update(entity)
            }
            audit(firm.id, "firm", firm.id, if (existing == null) "firm.created" else "firm.updated", null, Clock.System.now())
        }
    }

    override suspend fun archiveFirm(id: String, at: Instant) {
        Access.require(Permission.OWNER_CONTROLS)
        transactions.write("firm.archive") {
            firms.softDelete(
                id = id,
                deletedAt = at.toEpochMillis(),
                updatedAt = at.toEpochMillis(),
            )
        }
    }

    /**
     * Children before parents so RESTRICT keys never fire. audit_events is append-only, so its
     * delete trigger is dropped and recreated inside the same transaction (docs/03 section 5):
     * any failure rolls back both the rows and the trigger change.
     */
    override suspend fun eraseFirm(id: String, whileSynced: Boolean): List<String> {
        Access.require(Permission.OWNER_CONTROLS)
        val inVouchers = "voucherId IN (SELECT id FROM vouchers WHERE firmId = ?)"
        val inItems = "itemId IN (SELECT id FROM items WHERE firmId = ?)"
        val deletes = listOf(
            "audit_events", "attachments", "party_item_prices", "journal_entries", "payment_details", "payment_allocations", "stock_movements",
        ).map { "DELETE FROM $it WHERE firmId = ?" } +
            listOf("voucher_charge_portions", "voucher_charges", "voucher_lines").map { "DELETE FROM $it WHERE $inVouchers" } +
            listOf("DELETE FROM vouchers WHERE firmId = ?", "DELETE FROM voucher_number_sequences WHERE firmId = ?") +
            listOf("serial_numbers", "batches").map { "DELETE FROM $it WHERE $inItems" } +
            listOf("items", "item_categories", "units", "godowns").map { "DELETE FROM $it WHERE firmId = ?" } +
            "DELETE FROM party_addresses WHERE partyId IN (SELECT id FROM parties WHERE firmId = ?)" +
            listOf("parties", "accounts", "financial_years", "firm_settings").map { "DELETE FROM $it WHERE firmId = ?" } +
            "DELETE FROM firms WHERE id = ?" +
            // Erasure is local and total: no copy of the firm's rows stays in unsent sync ops.
            "DELETE FROM sync_outbox WHERE firmId = ?"
        return transactions.writeWith("firm.erase") { c ->
            // Checked inside the transaction, so a connection made a moment ago cannot slip past it.
            val synced = c.usePrepared("SELECT enabled FROM sync_state WHERE id = 1") { s -> s.step() && s.getLong(0) == 1L }
            if (synced && !whileSynced) {
                throw SyncActiveException("This device is synced with a server. Deleting a business here would take it out of step with the other devices: disconnect from the sync server first (Settings > Sync server).")
            }
            val owners = c.usePrepared("SELECT id FROM vouchers WHERE firmId = ?1 UNION SELECT id FROM parties WHERE firmId = ?1 UNION SELECT id FROM items WHERE firmId = ?1") { s ->
                s.bindText(1, id)
                buildList { while (s.step()) add(s.getText(0)) }
            }
            c.usePrepared("DROP TRIGGER IF EXISTS audit_events_no_delete") { it.step() }
            deletes.forEach { sql -> c.usePrepared(sql) { s -> s.bindText(1, id); s.step() } }
            AuditTriggers.statements.forEach { sql -> c.usePrepared(sql) { it.step() } }
            owners
        }
    }

    override fun observeSettings(firmId: String): Flow<FirmSettings?> =
        settings.observeByFirm(firmId).map { it?.toDomain() }

    override suspend fun findSettings(firmId: String): FirmSettings? =
        settings.findByFirm(firmId)?.toDomain()

    override suspend fun saveSettings(settings: FirmSettings) {
        Access.require(Permission.SETTINGS)
        transactions.write("settings.save") {
            val existing = this@RoomFirmRepository.settings.findByFirm(settings.firmId)
            val now = Clock.System.now()
            // Who may change settings is the owner's call, even for a manager allowed to change the rest.
            val switchChanged = settings.managersChangeSettings != (existing?.managersChangeSettings ?: false)
            if (switchChanged) Access.require(Permission.OWNER_CONTROLS)
            this@RoomFirmRepository.settings.upsert(settings.toEntity(existing, now))
            if (existing != null && settings.invoicePrefix.trimEnd() != existing.invoicePrefix.trimEnd()) {
                changeInvoicePrefix(settings.firmId, settings.invoicePrefix, now)
            }
            if (switchChanged) {
                audit(settings.firmId, "settings", "managersChangeSettings", "settings.managers_change_settings", AuditDetails.json("on" to settings.managersChangeSettings), now)
            }
            val oldLock = existing?.lockDate
            val newLock = settings.lockDate?.toString()
            if (oldLock != newLock) {
                audit(settings.firmId, "firm", settings.firmId, "books.lock_changed", AuditDetails.json("from" to oldLock, "to" to newLock), now)
            } else {
                audit(settings.firmId, "firm", settings.firmId, "settings.saved", null, now)
            }
        }
    }

    /** Years already numbered go on in the new prefix: the counter never restarts and skips past any number that prefix has used. */
    private suspend fun changeInvoicePrefix(firmId: String, invoicePrefix: String, at: Instant) {
        val sequences = database.voucherNumberSequenceDao()
        val type = VoucherType.SALE.documentTypeCode()
        val prefix = VoucherNumbering.seriesPrefix(invoicePrefix, database.syncDao().state()?.series)
        val today = at.toLocalDateTime(TimeZone.currentSystemDefault()).date.toString()
        for (sequence in sequences.allYears(firmId, type)) {
            // A late invoice of a finished year keeps that year's prefix.
            if (financialYears.findById(sequence.financialYearId)?.let { it.endDate < today } == true) continue
            sequences.upsert(sequence.copy(prefix = prefix, nextNumber = goOnFrom(sequence, prefix), updatedAt = at.toEpochMillis()))
        }
    }

    /** The counter of [sequence] under a new [prefix]: never back, and past any number that prefix has used. */
    private suspend fun goOnFrom(sequence: VoucherNumberSequenceEntity, prefix: String): Long {
        val stem = VoucherNumbering.format(prefix, 1L, 1).dropLast(1)
        val used = database.voucherDao().numbersIn(sequence.firmId, sequence.documentType, sequence.financialYearId)
            .filter { it.startsWith(stem) }.mapNotNull { it.removePrefix(stem).toLongOrNull() }.maxOrNull() ?: 0L
        return maxOf(sequence.nextNumber, used + 1L)
    }

    override suspend fun nextInvoiceNumber(firmId: String, invoicePrefix: String, date: LocalDate): String {
        val prefix = VoucherNumbering.seriesPrefix(invoicePrefix, database.syncDao().state()?.series)
        val year = financialYears.observeForFirm(firmId).first().firstOrNull { date.toString() in it.startDate..it.endDate }
        val sequence = year?.let { database.voucherNumberSequenceDao().get(firmId, VoucherType.SALE.documentTypeCode(), it.id) }
        return when {
            sequence == null -> VoucherNumbering.format(prefix, 1L, 4)
            // An unchanged prefix is not saved again, so the counter goes on exactly as it is.
            invoicePrefix.trimEnd() == settings.findByFirm(firmId)?.invoicePrefix?.trimEnd() -> VoucherNumbering.format(sequence.prefix, sequence.nextNumber, sequence.padding)
            else -> VoucherNumbering.format(prefix, goOnFrom(sequence, prefix), sequence.padding)
        }
    }

    override fun observeFinancialYears(firmId: String): Flow<List<FinancialYear>> =
        financialYears.observeForFirm(firmId).map { values -> values.map { it.toDomain() } }

    override suspend fun findFinancialYear(id: String): FinancialYear? =
        financialYears.findById(id)?.toDomain()

    override suspend fun saveFinancialYear(financialYear: FinancialYear) {
        transactions.write("financialYear.save") {
            val existing = financialYears.findById(financialYear.id)
            val now = Clock.System.now()
            val entity = financialYear.toEntity(existing, now)
            if (existing == null) {
                financialYears.insert(entity)
            } else {
                financialYears.update(entity)
                if ((existing.closedAt == null) != (entity.closedAt == null)) {
                    val action = if (entity.closedAt != null) "financial_year.closed" else "financial_year.reopened"
                    audit(
                        financialYear.firmId, "financial_year", financialYear.id, action,
                        AuditDetails.json("startDate" to entity.startDate, "endDate" to entity.endDate), now,
                    )
                }
            }
        }
    }

    private suspend fun audit(firmId: String, type: String, id: String, action: String, details: String?, at: Instant) =
        database.audit(firmId, type, id, action, details, at)
}

/** Last date of the firm's locked books, or null when nothing is locked. */
internal suspend fun OpenBillDatabase.lockedThrough(firmId: String): LocalDate? = booksLockedThrough(
    firmSettingsDao().findByFirm(firmId)?.lockDate?.let(LocalDate::parse),
    financialYearDao().latestClosedEndDate(firmId)?.let(LocalDate::parse),
)
