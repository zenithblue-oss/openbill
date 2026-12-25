package app.openbill.core.domain.repository

import app.openbill.core.domain.model.FinancialYear
import app.openbill.core.domain.model.Firm
import app.openbill.core.domain.model.FirmSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

/** The action would take this device out of step with its sync server: disconnect first. */
class SyncActiveException(message: String) : IllegalStateException(message)

interface FirmRepository {
    fun observeFirms(): Flow<List<Firm>>

    suspend fun findFirm(id: String): Firm?

    suspend fun saveFirm(firm: Firm)

    suspend fun archiveFirm(id: String, at: Instant)

    /**
     * Physically deletes the firm and every row that belongs to it, audit log included, atomically.
     * Returns the ids of the erased vouchers and parties, so the caller can delete their attachment files.
     *
     * While this device is synced with a server, the erasure would stay local and leave it out of step with
     * the workspace (later changes to the business would arrive for rows that no longer exist), so it is
     * refused with [SyncActiveException] unless [whileSynced] says the caller has dealt with that.
     * Disconnect first (`SyncManager.leave`).
     */
    suspend fun eraseFirm(id: String, whileSynced: Boolean = false): List<String>

    fun observeSettings(firmId: String): Flow<FirmSettings?>

    suspend fun findSettings(firmId: String): FirmSettings?

    suspend fun saveSettings(settings: FirmSettings)

    /**
     * The number the next sales invoice dated [date] gets once [invoicePrefix] is saved; takes no number.
     * Null where the counters are not known.
     */
    suspend fun nextInvoiceNumber(firmId: String, invoicePrefix: String, date: LocalDate): String? = null

    fun observeFinancialYears(firmId: String): Flow<List<FinancialYear>>

    suspend fun findFinancialYear(id: String): FinancialYear?

    suspend fun saveFinancialYear(financialYear: FinancialYear)
}
