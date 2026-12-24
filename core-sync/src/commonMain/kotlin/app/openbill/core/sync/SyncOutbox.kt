package app.openbill.core.sync

import androidx.room.useReaderConnection
import app.openbill.core.database.AuditEventEntity
import app.openbill.core.database.DatabaseTransactionRunner
import app.openbill.core.database.OpenBillDatabase
import app.openbill.core.domain.model.Access
import app.openbill.core.domain.model.VoucherNumbering
import app.openbill.core.model.Ulid
import kotlin.time.Clock

/**
 * This device's unsent operations (docs/10-server.md section 6.2). The sync triggers fill it in
 * the same transaction as each change, but only while enabled: a standalone install records
 * nothing, so the outbox cannot grow for users who never pair. Pairing (S1) enables it in the same
 * transaction as the snapshot it uploads; history before that travels in the snapshot.
 */
class SyncOutbox(private val database: OpenBillDatabase) {
    private val dao = database.syncDao()

    suspend fun deviceId(): String = checkNotNull(dao.state()) { "Sync state is seeded when the database opens" }.deviceId

    suspend fun isEnabled(): Boolean = dao.state()?.enabled == true

    /**
     * Starts recording, numbering in [series] (section 6.5: one series per paired device, never
     * reused), pulling after [cursor], the seq of the snapshot this database starts from, in the
     * server's [epoch] (null: adopt the server's on first contact).
     */
    suspend fun enable(series: String, cursor: Long = 0, epoch: String? = null) {
        val prefixes = database.useReaderConnection { c ->
            c.usePrepared("SELECT invoicePrefix FROM firm_settings") { s -> buildList { while (s.step()) add(s.getText(0)) } }
        }
        requireSeriesFits(prefixes, series)
        DatabaseTransactionRunner(database).write("sync.enable") { dao.pair(series, cursor, epoch) }
    }

    /** True when this database holds a business: joining a workspace from a snapshot would replace it. */
    suspend fun hasBusinessData(): Boolean = database.useReaderConnection { c ->
        c.usePrepared("SELECT EXISTS (SELECT 1 FROM firms)") { s -> s.step() && s.getLong(0) == 1L }
    }

    /** Unpairing: stop recording and drop unsent and retained ops; re-pairing starts from a fresh snapshot (section 6.6). */
    suspend fun disable() = DatabaseTransactionRunner(database).write("sync.disable") {
        dao.unpair()
        dao.clear()
        dao.clearInbox()
    }

    /** Oldest first, in authoring order: the order they must be pushed in. */
    suspend fun pending(limit: Int = 500): List<SyncOperation> = dao.pending(limit).map(SyncOperation::from)

    suspend fun size(): Long = dao.pendingCount()

    /** Drops ops up to and including [seq]. */
    suspend fun acknowledge(seq: Long) {
        dao.acknowledge(seq)
    }

    /**
     * The device chosen to make the recurring invoices (docs/10-server.md 6.5), or null when none was chosen yet. Choices
     * are audit events: append-only and on every device, so the latest one is the same device everywhere. One not
     * yet accepted by the server does not count.
     */
    suspend fun recurringDevice(): String? = database.useReaderConnection { c ->
        c.usePrepared(
            "SELECT entityId FROM audit_events WHERE action = '$RECURRING_CHOSEN' " +
                "AND id NOT IN (SELECT entityId FROM sync_outbox WHERE entity = 'audit_events') ORDER BY createdAt DESC, id DESC LIMIT 1",
        ) { s -> if (s.step()) s.getText(0) else null }
    }

    /** Whether this install makes the recurring invoices: always when standalone, else only as the chosen device. */
    suspend fun makesRecurring(): Boolean {
        val state = dao.state() ?: return true
        return !state.enabled || recurringDevice()?.let { it == state.deviceId } ?: (state.series == RECURRING_DEFAULT_SERIES)
    }

    /** Chooses this device to make the recurring invoices; does nothing before a business exists. */
    suspend fun chooseForRecurring(): Unit = DatabaseTransactionRunner(database) { Access.actorId }.writeWith("sync.recurringDevice") { c ->
        val firmId = c.usePrepared("SELECT id FROM firms ORDER BY id LIMIT 1") { s -> if (s.step()) s.getText(0) else null } ?: return@writeWith
        // Later than every choice known here, even one made on a device whose clock is ahead.
        val last = c.usePrepared("SELECT COALESCE(MAX(createdAt), 0) FROM audit_events WHERE action = '$RECURRING_CHOSEN'") { s -> s.step(); s.getLong(0) }
        val at = maxOf(Clock.System.now().toEpochMilliseconds(), last + 1)
        val state = dao.state()!!
        database.auditDao().insert(
            AuditEventEntity(
                id = Ulid.create(at).toString(), firmId = firmId, entityType = "sync", entityId = state.deviceId, voucherId = null, action = RECURRING_CHOSEN,
                detailsJson = state.series?.let { """{"series":"$it"}""" }, actor = Access.actorId, createdAt = at,
            ),
        )
    }

    companion object {
        private const val RECURRING_CHOSEN = "recurring.device_chosen"

        /** Until a device is chosen: the server gives each series to one device only, and "A" to the first one connected. */
        const val RECURRING_DEFAULT_SERIES = "A"
        private val SERIES = Regex("[A-Z0-9]{1,3}")

        /** Refuses a bad [series], or one that would push an invoice number past GST's 16 characters (other document prefixes are 3 letters at most). */
        fun requireSeriesFits(invoicePrefixes: List<String>, series: String) {
            require(SERIES.matches(series)) { "A number series is 1-3 capital letters or digits, got '$series'" }
            invoicePrefixes.forEach { prefix ->
                val sample = VoucherNumbering.seriesPrefix(prefix, series)
                require(runCatching { VoucherNumbering.format(sample, 1, 4) }.isSuccess) {
                    "With series $series invoice numbers would start ${sample}-0001, over GST's ${VoucherNumbering.MAX_LENGTH} characters: use a shorter series or invoice prefix"
                }
            }
        }
    }
}
