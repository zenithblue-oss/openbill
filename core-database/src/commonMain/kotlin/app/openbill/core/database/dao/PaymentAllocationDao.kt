package app.openbill.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import app.openbill.core.database.PaymentAllocationEntity
import kotlinx.coroutines.flow.Flow

data class OutstandingInvoiceRow(
    val voucherId: String,
    val number: String?,
    val date: String,
    val dueDate: String?,
    val partyId: String,
    val type: String,
    val total: Long,
    /** Settled by posted payments and by posted returns of the invoice. */
    val allocated: Long,
)

@Dao
interface PaymentAllocationDao {
    @Insert
    suspend fun insertAll(allocations: List<PaymentAllocationEntity>)

    @Query(
        "SELECT * FROM payment_allocations WHERE paymentVoucherId = :paymentVoucherId " +
            "ORDER BY createdAt, id",
    )
    suspend fun allocationsForPayment(paymentVoucherId: String): List<PaymentAllocationEntity>

    @Query(
        "SELECT * FROM payment_allocations WHERE paymentVoucherId = :paymentVoucherId " +
            "ORDER BY createdAt, id",
    )
    fun observeForPayment(paymentVoucherId: String): Flow<List<PaymentAllocationEntity>>

    @Query(
        "SELECT * FROM payment_allocations WHERE invoiceVoucherId = :invoiceVoucherId " +
            "ORDER BY createdAt, id",
    )
    suspend fun allocationsForInvoice(invoiceVoucherId: String): List<PaymentAllocationEntity>

    @Query(
        "SELECT * FROM payment_allocations WHERE invoiceVoucherId = :invoiceVoucherId " +
            "ORDER BY createdAt, id",
    )
    fun observeForInvoice(invoiceVoucherId: String): Flow<List<PaymentAllocationEntity>>

    @Query(
        "SELECT COALESCE(SUM(amount), 0) FROM payment_allocations " +
            "WHERE invoiceVoucherId = :invoiceVoucherId",
    )
    suspend fun totalAllocatedForInvoice(invoiceVoucherId: String): Long

    /** Payments only: goods can come back after the invoice was paid, so with returns this may pass the invoice total. */
    @Query(
        "SELECT COALESCE(SUM(pa.amount), 0) FROM payment_allocations pa " +
            "INNER JOIN vouchers payment ON payment.id = pa.paymentVoucherId " +
            "WHERE pa.invoiceVoucherId = :invoiceVoucherId " +
            "AND payment.status = 'posted' AND payment.deletedAt IS NULL",
    )
    suspend fun effectiveTotalAllocatedForInvoice(invoiceVoucherId: String): Long

    /** What no longer has to be paid on the invoice: posted payments and posted returns of it. */
    @Query(
        "SELECT COALESCE((" +
            "SELECT SUM(pa.amount) FROM payment_allocations pa " +
            "INNER JOIN vouchers payment ON payment.id = pa.paymentVoucherId " +
            "WHERE pa.invoiceVoucherId = :invoiceVoucherId " +
            "AND payment.status = 'posted' AND payment.deletedAt IS NULL" +
            "), 0) + COALESCE((" +
            "SELECT SUM(note.total) FROM vouchers note " +
            "WHERE note.referenceVoucherId = :invoiceVoucherId AND note.type IN ('credit_note', 'debit_note') " +
            "AND note.status = 'posted' AND note.deletedAt IS NULL" +
            "), 0)",
    )
    suspend fun settledForInvoice(invoiceVoucherId: String): Long

    @Query(
        "SELECT COALESCE((" +
            "SELECT SUM(pa.amount) FROM payment_allocations pa " +
            "INNER JOIN vouchers payment ON payment.id = pa.paymentVoucherId " +
            "WHERE pa.invoiceVoucherId = :invoiceVoucherId " +
            "AND payment.status = 'posted' AND payment.deletedAt IS NULL" +
            "), 0) + COALESCE((" +
            "SELECT SUM(note.total) FROM vouchers note " +
            "WHERE note.referenceVoucherId = :invoiceVoucherId AND note.type IN ('credit_note', 'debit_note') " +
            "AND note.status = 'posted' AND note.deletedAt IS NULL" +
            "), 0)",
    )
    fun observeSettledForInvoice(invoiceVoucherId: String): Flow<Long>

    /** What the payment has settled; an allocation to an invoice cancelled since is free to use again. */
    @Query(
        "SELECT COALESCE(SUM(pa.amount), 0) FROM payment_allocations pa " +
            "INNER JOIN vouchers invoice ON invoice.id = pa.invoiceVoucherId " +
            "WHERE pa.paymentVoucherId = :paymentVoucherId " +
            "AND invoice.status = 'posted' AND invoice.deletedAt IS NULL",
    )
    suspend fun totalAllocatedForPayment(paymentVoucherId: String): Long

    @Query(
        "SELECT COALESCE(SUM(pa.amount), 0) FROM payment_allocations pa " +
            "INNER JOIN vouchers invoice ON invoice.id = pa.invoiceVoucherId " +
            "WHERE pa.paymentVoucherId = :paymentVoucherId " +
            "AND invoice.status = 'posted' AND invoice.deletedAt IS NULL",
    )
    fun observeTotalAllocatedForPayment(paymentVoucherId: String): Flow<Long>

    @Query(
        "SELECT * FROM (" +
            "SELECT v.id AS voucherId, v.number AS number, v.date AS date, " +
            "v.dueDate AS dueDate, v.partyId AS partyId, v.type AS type, " +
            "v.total AS total, " +
            "COALESCE((" +
            "SELECT SUM(pa.amount) FROM payment_allocations pa " +
            "INNER JOIN vouchers payment ON payment.id = pa.paymentVoucherId " +
            "WHERE pa.invoiceVoucherId = v.id " +
            "AND payment.status = 'posted' AND payment.deletedAt IS NULL" +
            "), 0) + COALESCE((" +
            "SELECT SUM(note.total) FROM vouchers note " +
            "WHERE note.referenceVoucherId = v.id AND note.type IN ('credit_note', 'debit_note') " +
            "AND note.status = 'posted' AND note.deletedAt IS NULL" +
            "), 0) AS allocated " +
            "FROM vouchers v " +
            "WHERE v.firmId = :firmId AND v.partyId = :partyId AND v.type = :type " +
            "AND v.status = 'posted' AND v.deletedAt IS NULL" +
            ") WHERE total > allocated " +
            "ORDER BY date, voucherId",
    )
    suspend fun outstandingInvoices(
        firmId: String,
        partyId: String,
        type: String,
    ): List<OutstandingInvoiceRow>
}
