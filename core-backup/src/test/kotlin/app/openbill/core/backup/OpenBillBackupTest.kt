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
