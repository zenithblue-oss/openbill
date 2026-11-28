package app.openbill.core.sync

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import app.openbill.core.database.OPENBILL_DATABASE_VERSION
import java.io.File

/** Snapshot files (section 6.6): the server's copy of a seeding device, and a joining device's copy of the server. */
object SyncSnapshots {
    /**
     * Makes [file] a fresh replica: no device identity (a new one is seeded on open), no unsent or
     * retained ops, no number counters (each device numbers in its own series, section 6.5).
     * Refuses a damaged file or another schema version.
     */
    fun prepare(file: File) {
        val c = BundledSQLiteDriver().open(file.path)
        try {
            prepare(c)
        } finally {
            c.close()
        }
    }

    private fun prepare(c: SQLiteConnection) {
        val integrity = c.prepare("PRAGMA integrity_check").use { it.step(); it.getText(0) }
        require(integrity == "ok") { "Snapshot is damaged: $integrity" }
        val version = c.prepare("PRAGMA user_version").use { it.step(); it.getLong(0) }
        require(version == OPENBILL_DATABASE_VERSION.toLong()) { "Snapshot is schema $version, expected $OPENBILL_DATABASE_VERSION" }
        listOf("sync_state", "sync_outbox", "sync_inbox", "voucher_number_sequences").forEach { c.execSQL("DELETE FROM `$it`") }
    }

    /**
     * Makes a server copy [file] the database of a standalone business (the "download server backup" export):
     * [prepare], then one number counter per (business, document type, financial year) that goes on after
     * the highest number issued so far, so the app never repeats an invoice number. When several series
     * issued numbers (`INV-0006`, `INV-A-0003`, `INV-B-0002`) the plainest prefix is continued.
     */
    fun toStandalone(file: File) {
        val c = BundledSQLiteDriver().open(file.path)
        try {
            prepare(c)
            class Group(val firm: String, val year: String, val type: String, val prefix: String, var highest: Long, var digits: Int)
            val groups = HashMap<String, Group>()
            c.prepare("SELECT firmId, financialYearId, type, number FROM vouchers WHERE number IS NOT NULL").use { s ->
                while (s.step()) {
                    val number = s.getText(3)
                    val n = number.substringAfterLast('-').toLongOrNull() ?: continue
                    val g = Group(s.getText(0), s.getText(1), s.getText(2).lowercase(), number.substringBeforeLast('-', ""), n, number.substringAfterLast('-').length)
                    val key = "${g.firm}|${g.year}|${g.type}|${g.prefix}"
                    groups[key]?.let { if (n > it.highest) it.highest = n; it.digits = maxOf(it.digits, g.digits) } ?: run { groups[key] = g }
                }
            }
            val now = System.currentTimeMillis()
            for (g in groups.values.groupBy { "${it.firm}|${it.year}|${it.type}" }.values.map { list -> list.minWith(compareBy<Group> { it.prefix.length }.thenBy { it.prefix }) }) {
                c.prepare(
                    "INSERT OR IGNORE INTO voucher_number_sequences (firmId, documentType, financialYearId, nextNumber, prefix, padding, createdAt, updatedAt) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                ).use {
                    it.bindText(1, g.firm)
                    it.bindText(2, g.type)
                    it.bindText(3, g.year)
                    it.bindLong(4, g.highest + 1)
                    it.bindText(5, g.prefix)
                    it.bindLong(6, g.digits.toLong().coerceIn(1, 12))
                    it.bindLong(7, now)
                    it.bindLong(8, now)
                    it.step()
                }
            }
        } finally {
            c.close()
        }
    }

    /** A consistent copy of a live database file. */
    fun vacuumInto(source: File, out: File) {
        val c = BundledSQLiteDriver().open(source.path)
        try {
            c.prepare("VACUUM INTO ?").use { it.bindText(1, out.path); it.step() }
        } finally {
            c.close()
        }
    }

    /**
     * Turns a snapshot [file] downloaded from the server into this install's database (section 6.6):
     * [prepare], then this install's own [deviceId] (the server knows it by that id), sync recording
     * on in [series] and pulling after [cursor] in [epoch]. Counters resume after the highest number
     * this series already issued, so a device re-admitted with its old series never repeats a number.
     * Refuses a series the file's invoice prefixes cannot carry within GST's 16 characters.
     */
    fun join(file: File, deviceId: String, series: String, cursor: Long, epoch: String, deviceSeq: Long = 0) {
        val c = BundledSQLiteDriver().open(file.path)
        try {
            prepare(c)
            val prefixes = c.prepare("SELECT invoicePrefix FROM firm_settings").use { s -> buildList { while (s.step()) add(s.getText(0)) } }
            SyncOutbox.requireSeriesFits(prefixes, series)
            c.prepare("INSERT INTO sync_state (id, deviceId, enabled, hlc, series, cursor, epoch) VALUES (1, ?, 1, 0, ?, ?, ?)").use {
                it.bindText(1, deviceId)
                it.bindText(2, series)
                it.bindLong(3, cursor)
                it.bindText(4, epoch)
                it.step()
            }
            resumeCounters(c, series)
            // This install's op numbers go on after what the server already holds from it (it reuses none, section 6.2.2 e).
            if (deviceSeq > 0) {
                c.execSQL("DELETE FROM sqlite_sequence WHERE name = 'sync_outbox'")
                c.prepare("INSERT INTO sqlite_sequence (name, seq) VALUES ('sync_outbox', ?)").use { it.bindLong(1, deviceSeq); it.step() }
            }
        } finally {
            c.close()
        }
    }

    /**
     * For every (business, document type, financial year) holding numbers of [series] (`INV-B-0007`),
     * a counter whose next number follows the highest one. Counters are device-local and are not
     * in a snapshot, so without this a re-paired device would start at 0001 again.
     */
    internal fun resumeCounters(c: SQLiteConnection, series: String) {
        class Key(val firm: String, val year: String, val type: String, val prefix: String)
        val highest = HashMap<String, Triple<Key, Long, Int>>()
        c.prepare("SELECT firmId, financialYearId, type, number FROM vouchers WHERE number IS NOT NULL").use { s ->
            while (s.step()) {
                val number = s.getText(3)
                val prefix = number.substringBeforeLast('-', "")
                val digits = number.substringAfterLast('-')
                val n = digits.toLongOrNull() ?: continue
                // A prefix of this series ends with it, preceded by a separator ("INV-B", "INV/B").
                if (!prefix.endsWith(series) || prefix.length == series.length || prefix[prefix.length - series.length - 1].isLetterOrDigit()) continue
                val key = Key(s.getText(0), s.getText(1), s.getText(2).lowercase(), prefix)
                val id = "${key.firm}|${key.year}|${key.type}"
                val best = highest[id]
                if (best == null || n > best.second) highest[id] = Triple(key, n, maxOf(digits.length, best?.third ?: 0))
            }
        }
        val now = System.currentTimeMillis()
        for ((key, n, padding) in highest.values) {
            c.prepare(
                "INSERT OR IGNORE INTO voucher_number_sequences (firmId, documentType, financialYearId, nextNumber, prefix, padding, createdAt, updatedAt) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            ).use {
                it.bindText(1, key.firm)
                it.bindText(2, key.type)
                it.bindText(3, key.year)
                it.bindLong(4, n + 1)
                it.bindText(5, key.prefix)
                it.bindLong(6, padding.toLong().coerceIn(1, 12))
                it.bindLong(7, now)
                it.bindLong(8, now)
                it.step()
            }
        }
    }
}
