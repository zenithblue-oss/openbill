package app.openbill.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import app.openbill.core.database.VoucherChargeEntity
import app.openbill.core.database.VoucherChargePortionEntity
import app.openbill.core.database.VoucherEntity
import app.openbill.core.database.VoucherLineEntity
import kotlinx.coroutines.flow.Flow

data class VoucherStatRow(val status: String, val count: Int, val total: Long)

data class DatedRate(val date: String, val rate: Long)

@Dao
interface VoucherDao {
    @Insert
    suspend fun insert(voucher: VoucherEntity)

    @Update
    suspend fun update(voucher: VoucherEntity)

    @Insert
    suspend fun insertLines(lines: List<VoucherLineEntity>)

    @Insert
    suspend fun insertCharges(charges: List<VoucherChargeEntity>)

    @Insert
    suspend fun insertChargePortions(portions: List<VoucherChargePortionEntity>)

    @Query("SELECT * FROM vouchers WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): VoucherEntity?

    /**
     * One list page, newest first. `+v.type` keeps the planner on the (firmId, date) index so
     * the scan stops after [limit] rows instead of sorting every voucher of the types.
     */
    @Query(
        "SELECT v.* FROM vouchers v LEFT JOIN parties p ON p.id = v.partyId " +
            "WHERE v.firmId = :firmId AND v.deletedAt IS NULL AND +v.type IN (:types) " +
            "AND (:status IS NULL OR v.status = :status) " +
            "AND (:query = '' OR v.number LIKE '%' || :query || '%' " +
            "OR v.referenceNumber LIKE '%' || :query || '%' OR p.name LIKE '%' || :query || '%') " +
            "ORDER BY v.date DESC, v.createdAt DESC, v.id LIMIT :limit",
    )
    fun observePage(
        firmId: String,
        types: List<String>,
        status: String?,
        query: String,
        limit: Int,
    ): Flow<List<VoucherEntity>>

    /** The register's vouchers; `+` keeps the planner on the (firmId, date) index, as in [observePage]. */
    @Query(
        "SELECT * FROM vouchers WHERE firmId = :firmId AND deletedAt IS NULL " +
            "AND date >= :fromDate AND date <= :toDate AND +type IN (:types) AND +status = :status " +
            "AND (:partyId IS NULL OR partyId = :partyId) " +
            "ORDER BY date DESC, createdAt DESC, id",
    )
    fun observeRegister(
        firmId: String,
        types: List<String>,
        status: String,
        partyId: String?,
        fromDate: String,
        toDate: String,
    ): Flow<List<VoucherEntity>>

    @Query(
        "SELECT status, COUNT(*) AS count, COALESCE(SUM(total), 0) AS total FROM vouchers " +
            "WHERE firmId = :firmId AND deletedAt IS NULL AND type IN (:types) " +
            "AND date >= :fromDate AND date <= :toDate GROUP BY status",
    )
    fun observeStats(
        firmId: String,
        types: List<String>,
        fromDate: String,
        toDate: String,
    ): Flow<List<VoucherStatRow>>

    @Query("SELECT * FROM voucher_lines WHERE voucherId IN (:voucherIds) ORDER BY voucherId, lineNumber")
    suspend fun linesForAll(voucherIds: List<String>): List<VoucherLineEntity>

    @Query("SELECT * FROM voucher_charges WHERE voucherId IN (:voucherIds) ORDER BY voucherId, sortOrder")
    suspend fun chargesForAll(voucherIds: List<String>): List<VoucherChargeEntity>

    @Query("SELECT * FROM voucher_charge_portions WHERE voucherId IN (:voucherIds) ORDER BY voucherId, chargeId, portionIndex")
    suspend fun portionsForAll(voucherIds: List<String>): List<VoucherChargePortionEntity>

    @Query("SELECT * FROM vouchers WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<VoucherEntity?>

    @Query(
        "SELECT * FROM vouchers WHERE firmId = :firmId AND deletedAt IS NULL " +
            "AND date >= :fromDate AND date <= :toDate " +
            "ORDER BY date DESC, createdAt DESC, id",
    )
    fun observeByFirmAndDateRange(
        firmId: String,
        fromDate: String,
        toDate: String,
    ): Flow<List<VoucherEntity>>

    @Query(
        "SELECT * FROM vouchers WHERE firmId = :firmId AND status = 'draft' AND heldAt IS NOT NULL " +
            "AND deletedAt IS NULL ORDER BY heldAt, id",
    )
    fun observeHeld(firmId: String): Flow<List<VoucherEntity>>

    @Query("SELECT * FROM vouchers WHERE referenceVoucherId = :sourceId AND deletedAt IS NULL ORDER BY createdAt, id")
    fun observeByReference(sourceId: String): Flow<List<VoucherEntity>>

    @Query("SELECT * FROM vouchers WHERE referenceVoucherId = :sourceId AND deletedAt IS NULL")
    suspend fun byReference(sourceId: String): List<VoucherEntity>

    @Query("UPDATE vouchers SET fulfilment = :fulfilment WHERE id = :id")
    suspend fun setFulfilment(id: String, fulfilment: String?): Int

    // A draft's lines, charges and payment details stay on the device (docs/10-server.md section 18).
    // Posting touches them once the voucher is posted, so the post op group carries the whole document.
    @Query("UPDATE voucher_lines SET id = id WHERE voucherId = :voucherId")
    suspend fun touchLines(voucherId: String)

    @Query("UPDATE voucher_charges SET id = id WHERE voucherId = :voucherId")
    suspend fun touchCharges(voucherId: String)

    @Query("UPDATE voucher_charge_portions SET id = id WHERE voucherId = :voucherId")
    suspend fun touchPortions(voucherId: String)

    @Query("UPDATE payment_details SET voucherId = voucherId WHERE voucherId = :voucherId")
    suspend fun touchPaymentDetails(voucherId: String)

    /** Rupee rates of [itemId] on the party's posted sales, newest first (the invoice line's price history). */
    @Query(
        "SELECT v.date AS date, l.rate AS rate FROM voucher_lines l JOIN vouchers v ON v.id = l.voucherId " +
            "WHERE v.partyId = :partyId AND l.itemId = :itemId AND v.type = 'sale' AND v.status = 'posted' " +
            "AND v.deletedAt IS NULL ORDER BY v.date DESC, v.createdAt DESC, l.lineNumber LIMIT :limit",
    )
    suspend fun lastSaleRates(partyId: String, itemId: String, limit: Int): List<DatedRate>

    /** v17: short-close an open order once; 0 rows when it already was. */
    @Query("UPDATE vouchers SET shortClosedAt = :at, shortCloseNote = :note, updatedAt = :at, revision = revision + 1 WHERE id = :id AND shortClosedAt IS NULL")
    suspend fun shortClose(id: String, at: Long, note: String?): Int

    @Query(
        "SELECT * FROM vouchers WHERE firmId = :firmId AND partyId = :partyId " +
            "AND type = :type AND status = 'posted' AND deletedAt IS NULL " +
            "ORDER BY date, createdAt, id",
    )
    suspend fun postedForPartyAndType(
        firmId: String,
        partyId: String,
        type: String,
    ): List<VoucherEntity>

    @Query(
        "SELECT * FROM vouchers WHERE firmId = :firmId AND partyId = :partyId " +
            "AND type = :type AND status = 'posted' AND deletedAt IS NULL " +
            "ORDER BY date, createdAt, id",
    )
    fun observePostedForPartyAndType(
        firmId: String,
        partyId: String,
        type: String,
    ): Flow<List<VoucherEntity>>

    @Query("SELECT * FROM voucher_lines WHERE voucherId = :voucherId ORDER BY lineNumber")
    suspend fun linesFor(voucherId: String): List<VoucherLineEntity>

    @Query("SELECT * FROM voucher_charges WHERE voucherId = :voucherId ORDER BY sortOrder")
    suspend fun chargesFor(voucherId: String): List<VoucherChargeEntity>

    @Query("SELECT * FROM voucher_charge_portions WHERE voucherId = :voucherId ORDER BY chargeId, portionIndex")
    suspend fun portionsFor(voucherId: String): List<VoucherChargePortionEntity>

    @Query("SELECT number FROM vouchers WHERE firmId = :firmId AND type = :type AND financialYearId = :financialYearId AND number IS NOT NULL")
    suspend fun numbersIn(firmId: String, type: String, financialYearId: String): List<String>

    @Query("SELECT COUNT(*) FROM voucher_lines WHERE voucherId = :voucherId")
    suspend fun lineCount(voucherId: String): Int

    @Query("DELETE FROM voucher_lines WHERE voucherId = :voucherId")
    suspend fun deleteLinesFor(voucherId: String): Int

    @Query("DELETE FROM voucher_charges WHERE voucherId = :voucherId")
    suspend fun deleteChargesFor(voucherId: String): Int

    @Query("DELETE FROM vouchers WHERE id = :id")
    suspend fun deleteById(id: String): Int

    @Query(
        "SELECT * FROM vouchers WHERE firmId = :firmId AND status = 'draft' " +
            "AND deletedAt IS NOT NULL ORDER BY deletedAt DESC, id",
    )
    fun observeRecycleBin(firmId: String): Flow<List<VoucherEntity>>

    @Query(
        "UPDATE vouchers SET deletedAt = :at, updatedAt = :at, revision = revision + 1 " +
            "WHERE id = :id AND status = 'draft' AND deletedAt IS NULL",
    )
    suspend fun softDeleteDraft(id: String, at: Long): Int

    @Query(
        "UPDATE vouchers SET deletedAt = NULL, updatedAt = :at, revision = revision + 1 " +
            "WHERE id = :id AND status = 'draft' AND deletedAt IS NOT NULL",
    )
    suspend fun restoreDraft(id: String, at: Long): Int

    @Query(
        "DELETE FROM vouchers WHERE id = :id AND status = 'draft' AND deletedAt IS NOT NULL",
    )
    suspend fun purgeSoftDeletedDraft(id: String): Int

    @Query("UPDATE vouchers SET status = :status, updatedAt = :updatedAt WHERE id = :voucherId")
    suspend fun updateStatus(voucherId: String, status: String, updatedAt: Long): Int

    @Query("UPDATE vouchers SET number = :number, updatedAt = :updatedAt WHERE id = :voucherId")
    suspend fun assignNumber(voucherId: String, number: String, updatedAt: Long): Int

    @Transaction
    suspend fun insertWithLines(
        voucher: VoucherEntity,
        lines: List<VoucherLineEntity> = emptyList(),
        charges: List<VoucherChargeEntity> = emptyList(),
        chargePortions: List<VoucherChargePortionEntity> = emptyList(),
    ) {
        insert(voucher)
        insertLines(lines)
        insertCharges(charges)
        insertChargePortions(chargePortions)
    }
}
