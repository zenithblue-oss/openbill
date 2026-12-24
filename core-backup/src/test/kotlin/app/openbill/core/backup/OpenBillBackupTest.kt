package app.openbill.core.backup

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OpenBillBackupTest {
    private val root = Files.createTempDirectory("backup-test").toFile()

    @AfterTest
    fun cleanup() {
        root.deleteRecursively()
    }

    private fun location(dir: File, firmName: String, version: Int = 5): DataLocation {
        dir.mkdirs()
        val db = File(dir, "openbill.db")
        BundledSQLiteDriver().open(db.path).apply {
            execSQL("PRAGMA journal_mode=WAL")
            execSQL("CREATE TABLE firms (id TEXT PRIMARY KEY, name TEXT, createdAt INTEGER)")
            execSQL("INSERT INTO firms VALUES ('f1', '$firmName', 1)")
            execSQL("PRAGMA user_version=$version")
            close()
        }
        File(dir, "logos").mkdirs()
        File(dir, "logos/f1.png").writeText("logo-$firmName")
        File(dir, "attachments/v1").mkdirs()
        File(dir, "attachments/v1/bill.pdf").writeText("bill-$firmName")
        return DataLocation(db, mapOf("logos" to File(dir, "logos"), "attachments" to File(dir, "attachments")))
    }

    private fun firmName(db: File): String =
        BundledSQLiteDriver().open(db.path).let { c -> c.prepare("SELECT name FROM firms").use { it.step(); it.getText(0) }.also { c.close() } }

    @Test
    fun autoBackupRunsWhenDueAndKeepsTheNewest() {
        val a = location(File(root, "a"), "Alpha")
        val dir = File(root, "auto")
        val t0 = java.time.Instant.parse("2026-01-01T00:00:00Z")
        assertTrue(OpenBillBackup.autoBackup(a, dir, "1.0", everyDays = 1, keep = 2, now = t0) != null)
        assertEquals(null, OpenBillBackup.autoBackup(a, dir, "1.0", everyDays = 1, keep = 2, now = t0.plusSeconds(3600)))
        (1L..3L).forEach { d -> OpenBillBackup.autoBackup(a, dir, "1.0", everyDays = 1, keep = 2, now = t0.plusSeconds(d * 86_400)) }
        assertEquals(listOf("auto-20260103-000000.openbill.zip", "auto-20260104-000000.openbill.zip"), dir.list()!!.sorted())

        // Backups made while the clock was wrong neither hold back the daily one nor push it out.
        val t5 = t0.plusSeconds(5 * 86_400)
        listOf("auto-20300101-000000.openbill.zip", "auto-20300102-000000.openbill.zip").forEach { name ->
            File(dir, name).apply { writeText("x") }.setLastModified(t5.plusSeconds(100 * 86_400).toEpochMilli())
        }
        assertTrue(OpenBillBackup.autoBackup(a, dir, "1.0", everyDays = 1, keep = 2, now = t5)!!.isFile)
    }

    @Test
    fun suggestedFileNameIsInLocalTime() {
        val zone = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Kolkata"))
            assertEquals("backup-openbill-20261224-001038.openbill.zip", OpenBillBackup.defaultFileName("openbill", java.time.Instant.parse("2026-12-23T18:40:38Z")))
        } finally {
            java.util.TimeZone.setDefault(zone)
        }
    }

    private fun safetyNames(dir: File) = dir.list()!!.filter { it.startsWith("restore-safety") }.sorted()

    /** The first restore may have been the wrong backup, so the copy from before it stays too. */
    @Test
    fun everyRestoreKeepsItsSafetyCopyAndTheLatestSortsLast() {
        val zip = File(root, "out/a.openbill.zip")
        OpenBillBackup.create(location(File(root, "a"), "Alpha"), zip, "1.0")
        val b = location(File(root, "b"), "Beta")
        val t = java.time.Instant.parse("2026-01-02T00:00:00Z")
        // The clock is set back a day after the first restore; the last two fall in the same second.
        val copies = listOf(t, t.minusSeconds(86_400), t.minusSeconds(86_400)).map { now ->
            OpenBillBackup.restore(zip, b, 5, now = now).also { OpenBillBackup.autoBackup(b, File(root, "auto"), "1.0") }
        }
        assertEquals(copies.map { it.name }, safetyNames(File(root, "b")))
        assertEquals("Beta", firmName(File(copies.first(), "openbill.db")))
        assertEquals("logo-Beta", File(copies.first(), "attachments/logos/f1.png").readText())
    }

    @Test
    fun snapshotOfAMissingDatabaseFailsAndCreatesNoFile() {
        assertFailsWith<Exception> { OpenBillBackup.snapshot(File(root, "openbill.db"), File(root, "copy.db")) }
        assertEquals(emptyList(), root.list()!!.toList())
    }

    @Test
    fun failedRestoreKeepsTheEarlierSafetyCopyAndLeavesNoEmptyOne() {
        val zip = File(root, "out/a.openbill.zip")
        OpenBillBackup.create(location(File(root, "a"), "Alpha"), zip, "1.0")
        val dir = File(root, "b")
        val b = location(dir, "Beta")
        val earlier = OpenBillBackup.restore(zip, b, 5)

        // A file stands where the attachments' parent directory should be, so the swap fails halfway.
        File(dir, "blocker").writeText("")
        val broken = b.copy(attachmentDirs = b.attachmentDirs + ("attachments" to File(dir, "blocker/attachments")))
        val e = assertFailsWith<BackupException> { OpenBillBackup.restore(zip, broken, 5) }
        assertTrue(dir.path in e.message.orEmpty(), "the detail is for the diagnostics")
        assertEquals(null, e.userMessage)
        assertEquals(listOf(earlier.name), safetyNames(dir))
        assertEquals("Beta", firmName(File(earlier, "openbill.db")))
        assertEquals("Alpha", firmName(b.databaseFile))
        assertEquals("logo-Alpha", File(dir, "logos/f1.png").readText())
    }

    @Test
    fun restoredDatabaseDropsTheSourceDeviceSyncIdentityAndUnsentOps() {
        val a = location(File(root, "a"), "Alpha", version = 20)
        BundledSQLiteDriver().open(a.databaseFile.path).apply {
            execSQL("CREATE TABLE sync_state (id INTEGER PRIMARY KEY, deviceId TEXT NOT NULL, enabled INTEGER NOT NULL)")
            execSQL("CREATE TABLE sync_outbox (seq INTEGER PRIMARY KEY AUTOINCREMENT, payload TEXT)")
            execSQL("CREATE TABLE sync_inbox (n INTEGER PRIMARY KEY AUTOINCREMENT, opId TEXT NOT NULL, seq INTEGER, op TEXT NOT NULL)")
            execSQL("INSERT INTO sync_state VALUES (1, 'device-a', 1)")
            execSQL("INSERT INTO sync_outbox (payload) VALUES ('{}')")
            execSQL("INSERT INTO sync_inbox (opId, seq, op) VALUES ('op-7', 7, '{}')")
            close()
        }
        val zip = File(root, "out/a.openbill.zip")
        OpenBillBackup.create(a, zip, "1.0")
        val b = location(File(root, "b"), "Beta", version = 20)
        OpenBillBackup.restore(zip, b, 20)
        assertEquals("Alpha", firmName(b.databaseFile))
        BundledSQLiteDriver().open(b.databaseFile.path).let { c ->
            assertEquals(0L, c.longQuery("SELECT COUNT(*) FROM sync_state"))
            assertEquals(0L, c.longQuery("SELECT COUNT(*) FROM sync_outbox"))
            assertEquals(0L, c.longQuery("SELECT COUNT(*) FROM sync_inbox"))
            c.close()
        }
        // Pre-sync backups have no sync tables and restore as before.
        val old = File(root, "out/old.openbill.zip")
        OpenBillBackup.create(location(File(root, "c"), "Gamma"), old, "1.0")
        OpenBillBackup.restore(old, b, 19)
        assertEquals("Gamma", firmName(b.databaseFile))
    }

    @Test
    fun restoreIsRefusedWhileTheDeviceIsSyncedAndLeavesItsDataAlone() {
        val zip = File(root, "out/a.openbill.zip")
        OpenBillBackup.create(location(File(root, "a"), "Alpha", version = 20), zip, "1.0")
        val live = location(File(root, "b"), "Beta", version = 20)
        fun setSync(enabled: Int?) = BundledSQLiteDriver().open(live.databaseFile.path).use { c ->
            c.execSQL("CREATE TABLE IF NOT EXISTS sync_state (id INTEGER PRIMARY KEY, deviceId TEXT NOT NULL, enabled INTEGER NOT NULL)")
            c.execSQL("DELETE FROM sync_state")
            if (enabled != null) c.execSQL("INSERT INTO sync_state VALUES (1, 'device-b', $enabled)")
        }
        assertEquals(false, OpenBillBackup.syncActive(live.databaseFile), "a pre-sync file is standalone")
        setSync(1)
        assertTrue(OpenBillBackup.syncActive(live.databaseFile))
        val refused = assertFailsWith<BackupException> { OpenBillBackup.restore(zip, live, 20) }
        assertEquals(BackupFailure.SYNC_ACTIVE, refused.kind)
        assertTrue("sync server" in refused.message.orEmpty(), refused.message)
        assertEquals("Beta", firmName(live.databaseFile), "nothing was touched")
        assertTrue(File(root, "b/logos/f1.png").readText().endsWith("Beta"))
        assertEquals(emptyList(), File(root, "b").listFiles()!!.filter { it.name.startsWith("restore-safety") || it.name.startsWith(".restore-") })

        // Disconnected with changes kept (the flag stays on) is still guarded; off, or explicitly allowed, it restores.
        setSync(0)
        assertEquals(false, OpenBillBackup.syncActive(live.databaseFile))
        setSync(1)
        OpenBillBackup.restore(zip, live, 20, allowSynced = true)
        assertEquals("Alpha", firmName(live.databaseFile))
        BundledSQLiteDriver().open(live.databaseFile.path).use { c -> assertEquals(0L, c.longQuery("SELECT COUNT(*) FROM firms WHERE name = 'Beta'")) }
    }

    @Test
    fun encryptedArchiveNeedsItsPasswordToVerifyAndRestore() {
        val a = location(File(root, "a"), "Alpha")
        val zip = File(root, "out/a.openbill.zip")
        OpenBillBackup.create(a, zip, "1.0", password = "s3cret".toCharArray())
        assertContentEquals("OPENBILL-ENC1".toByteArray(), zip.readBytes().copyOf(13))
        assertTrue(BackupCrypto.isEncrypted(zip))
        assertFailsWith<BackupException> { OpenBillBackup.verify(zip, 5) }
        assertFailsWith<BackupException> { OpenBillBackup.verify(zip, 5, "wrong".toCharArray()) }
        assertEquals(listOf("Alpha"), OpenBillBackup.verify(zip, 5, "s3cret".toCharArray()).firms.map { it.name })
        val b = location(File(root, "b"), "Beta")
        OpenBillBackup.restore(zip, b, 5, password = "s3cret".toCharArray())
        assertEquals("Alpha", firmName(b.databaseFile))
        assertTrue(File(root, "out").list()!!.all { it == "a.openbill.zip" }, "no decrypted copy left behind")
    }

    @Test
    fun envelopeRejectsTamperingAndTruncationAtSegmentBoundaries() {
        val plain = ByteArray(2 * 64 * 1024) { it.toByte() } // exact multiple: ends with an empty final segment
        val sealed = java.io.ByteArrayOutputStream().also { BackupCrypto.encrypt(plain.inputStream(), it, "pw".toCharArray()) }.toByteArray()
        fun open(bytes: ByteArray) = java.io.ByteArrayOutputStream().also { BackupCrypto.decrypt(bytes.inputStream(), it, "pw".toCharArray()) }.toByteArray()
        assertContentEquals(plain, open(sealed))
        assertFailsWith<BackupException> { open(sealed.copyOf(sealed.size - 16)) } // drops the empty final segment
        assertFailsWith<BackupException> { open(sealed.copyOf().also { it[100] = (it[100] + 1).toByte() }) }
    }

    @Test
    fun roundTrip() {
        val a = location(File(root, "a"), "Alpha")
        val zip = File(root, "out/a.openbill.zip")
        val m = OpenBillBackup.create(a, zip, "1.0")
        assertEquals(listOf(BackupFirm("f1", "Alpha")), m.firms)
        assertEquals(5, m.schemaVersion)
        assertEquals(1L, m.recordCounts["firms"])
        assertEquals(m.files, OpenBillBackup.verify(zip, 5).files)

        val b = location(File(root, "b"), "Beta")
        val safety = OpenBillBackup.restore(zip, b, 5)
        assertEquals("Alpha", firmName(b.databaseFile))
        assertEquals("logo-Alpha", File(root, "b/logos/f1.png").readText())
        assertEquals("bill-Alpha", File(root, "b/attachments/v1/bill.pdf").readText())
        assertEquals("Beta", firmName(File(safety, "openbill.db")))
        assertEquals("logo-Beta", File(safety, "attachments/logos/f1.png").readText())
        assertTrue(File(root, "b").listFiles()!!.none { it.name.startsWith(".restore-") })
    }

    /** The process dies inside commit once the old data is in the safety directory and before the new database arrives. */
    @Test
    fun startAfterAnInterruptedRestorePutsTheOldDataBack() {
        val b = location(File(root, "b"), "Beta")
        val dir = File(root, "b")
        val safety = File(dir, "restore-safety-20260101-000000").apply { File(this, "attachments").mkdirs() }
        File(safety, INCOMPLETE).createNewFile()
        assertTrue(b.databaseFile.renameTo(File(safety, "openbill.db")))
        assertTrue(File(dir, "logos").renameTo(File(safety, "attachments/logos")))
        File(dir, "logos").mkdirs()
        File(dir, "logos/f1.png").writeText("logo-from-archive")

        assertEquals(null, OpenBillBackup.backupBeforeMigration(b, File(root, "backups"), 5, "1.0"))
        assertEquals("Beta", firmName(b.databaseFile))
        assertEquals("logo-Beta", File(dir, "logos/f1.png").readText())
        assertEquals("bill-Beta", File(dir, "attachments/v1/bill.pdf").readText())
        assertTrue(!safety.exists(), "the emptied directory is gone")

        // A finished restore's safety copy is never brought back, even when the database is gone.
        val zip = File(root, "out/a.openbill.zip")
        OpenBillBackup.create(location(File(root, "a"), "Alpha"), zip, "1.0")
        OpenBillBackup.restore(zip, b, 5)
        assertTrue(b.databaseFile.delete())
        OpenBillBackup.recoverInterruptedRestore(b)
        assertTrue(!b.databaseFile.exists())
    }

    @Test
    fun corruptArchiveLeavesDataUntouched() {
        val zip = File(root, "a.openbill.zip")
        OpenBillBackup.create(location(File(root, "a"), "Alpha"), zip, "1.0")
        // Flip the logo's content while keeping the manifest: checksum must fail.
        val bad = File(root, "bad.openbill.zip")
        ZipOutputStream(bad.outputStream()).use { out ->
            ZipInputStream(zip.inputStream()).use { input ->
                while (true) {
                    val e = input.nextEntry ?: break
                    val bytes = input.readBytes()
                    out.putNextEntry(ZipEntry(e.name))
                    out.write(if (e.name.endsWith(".png")) "tampered".toByteArray() else bytes)
                    out.closeEntry()
                }
            }
        }
        val b = location(File(root, "b"), "Beta")
        // SQLite's empty -wal and -shm sidecars, made by merely looking at the database (the sync guard), are not data.
        fun files() = File(root, "b").walkTopDown().filter { it.isFile && !it.name.endsWith("-shm") && !(it.name.endsWith("-wal") && it.length() == 0L) }.associate { it.path to it.readBytes() }
        val before = files()
        val e = assertFailsWith<BackupException> { OpenBillBackup.restore(bad, b, 5) }
        assertEquals(BackupFailure.INTEGRITY, e.kind)
        val after = files()
        assertEquals(before.keys, after.keys)
        before.forEach { (k, v) -> assertContentEquals(v, after[k]) }
    }

    @Test
    fun damagedFilesAreToldFromAWrongPasswordAndAFullDisk() {
        val zip = File(root, "a.openbill.zip")
        OpenBillBackup.create(location(File(root, "a"), "Alpha"), zip, "1.0")
        val sealed = File(root, "sealed.openbill.zip")
        OpenBillBackup.create(location(File(root, "c"), "Alpha"), sealed, "1.0", password = "s3cret".toCharArray())
        fun damaged(bytes: ByteArray, password: String? = null) = isDamagedBackup(
            assertFailsWith<Exception> { OpenBillBackup.verify(File(root, "bad.zip").apply { writeBytes(bytes) }, 5, password?.toCharArray()) },
        )
        assertTrue(damaged(zip.readBytes().let { it.copyOf(it.size / 2) }), "cut short")
        assertTrue(damaged("not a zip".toByteArray()))
        assertTrue(damaged(sealed.readBytes().copyOf(20), "s3cret"), "cut in the encryption header")
        assertFalse(damaged(sealed.readBytes(), "wrong"))
        assertFalse(isDamagedBackup(BackupException(BackupFailure.INVALID, "x", java.io.IOException("No space left on device"))))
        assertFalse(isDamagedBackup(BackupException(BackupFailure.SCHEMA_TOO_NEW, "x")))
    }

    @Test
    fun newerSchemaRefused() {
        val zip = File(root, "a.openbill.zip")
        OpenBillBackup.create(location(File(root, "a"), "Alpha", version = 9), zip, "2.0")
        assertEquals(BackupFailure.SCHEMA_TOO_NEW, assertFailsWith<BackupException> { OpenBillBackup.verify(zip, 5) }.kind)
    }

    @Test
    fun preMigrationBackupOnlyForOlderSchema() {
        val a = location(File(root, "a"), "Alpha", version = 4)
        val out = OpenBillBackup.backupBeforeMigration(a, File(root, "backups"), 5, "1.0")
        assertTrue(out != null && out.isFile)
        assertEquals(null, OpenBillBackup.backupBeforeMigration(a, File(root, "backups"), 4, "1.0"))
    }
}
