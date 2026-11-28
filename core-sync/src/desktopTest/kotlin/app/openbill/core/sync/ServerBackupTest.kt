package app.openbill.core.sync

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.openbill.core.backup.BackupCrypto
import app.openbill.core.backup.DataLocation
import app.openbill.core.backup.OpenBillBackup
import app.openbill.core.data.roomRepositories
import app.openbill.core.database.DatabaseTransactionRunner
import app.openbill.core.database.OPENBILL_DATABASE_VERSION
import app.openbill.core.database.OpenBillDatabase
import app.openbill.core.database.openBillDatabase
import app.openbill.core.domain.model.VoucherType
import app.openbill.server.DataLock
import app.openbill.server.Instance
import app.openbill.server.Passwords
import app.openbill.server.ServerBackups
import app.openbill.server.ServerConfig
import app.openbill.server.startServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

/**
 * S1d (docs/10-server.md section 9): server backups taken while devices write, encryption, corruption, retention, restore
 * (with devices ahead of the archive), the standalone export and picture sweeping, on real SQLite files and the real
 * sync engine. The server is the in-process [SyncServer] over `<data>/workspaces`, as the HTTP server runs it.
 */
class ServerBackupTest {
    private val root: File = Files.createTempDirectory("openbill-s1d").toFile()
    private val data = File(root, "data")
    private var now = 1_790_000_000_000L
    private var config = ServerConfig(data, port = 0, backupKeep = 3)
    private lateinit var instance: Instance
    private val server = SyncServer(File(data, "workspaces"))
    private val devices = mutableListOf<SimDevice>()

    private fun backups() = ServerBackups(config, "test") { now }

    @AfterTest
    fun tearDown() = runBlocking {
        devices.forEach { runCatching { it.close() } }
        runCatching { server.close() }
        runCatching { instance.close() }
        root.deleteRecursively()
        Unit
    }

    private suspend fun workspace(count: Int = 2): List<SimDevice> {
        data.mkdirs()
        instance = Instance(File(data, "instance.sqlite")) { now }
        val owner = instance.createUser("owner", Passwords.hash("correct horse battery"), admin = true)
        instance.createWorkspace("Sim Traders", owner, id = WS)
        val a = SimDevice("A", File(root, "a"), "A", server, 1).also { devices += it }
        a.open()
        seedFirm(a.repos)
        val seed = File(root, "seed.db")
        SyncSnapshots.vacuumInto(a.file, seed)
        server.createWorkspace(WS, seed.readBytes())
        SyncOutbox(a.db).enable("A")
        return listOf(a) + (1 until count).map { i -> SimDevice("D$i", File(root, "d$i"), ('A' + i).toString(), server, 10L + i).also { devices += it; it.join() } }
    }

    private suspend fun syncAll(all: List<SimDevice>) = repeat(3) { all.forEach { it.sync() } }

    private suspend fun sale(d: SimDevice, id: String, qty: Long = 1) {
        d.repos.vouchers.saveDraft(bill(id, VoucherType.SALE, "cust-1", d.today(), d.now(), listOf(Triple("item-widget", qty, 1_000L))))
        d.repos.vouchers.post(id, d.now())
        d.step++
    }

    private suspend fun assertConverged(all: List<SimDevice>) {
        val expected = server.database(WS).canonicalDump(BlobRefs.None)
        all.forEach { d -> assertEquals("", dumpDiff(expected, d.db.canonicalDump(d.blobs)), "device ${d.name} matches the server") }
    }

    private fun sha(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    private fun entry(archive: File, name: String): File = File.createTempFile("entry", ".bin", root).also { out ->
        ZipFile(archive).use { z -> z.getInputStream(z.getEntry(name)).use { i -> out.outputStream().use { i.copyTo(it) } } }
    }

    private fun scalar(file: File, sql: String): Long = BundledSQLiteDriver().open(file.path).let { c -> c.prepare(sql).use { it.step(); it.getLong(0) }.also { c.close() } }

    private fun treeHashes(dir: File) = dir.walkTopDown().filter { it.isFile && !it.name.startsWith(".") && !it.name.endsWith("-shm") && !it.name.endsWith("-wal") }.associate { it.relativeTo(dir).path to sha(it) }

    private fun passphraseFile(text: String = "correct horse battery staple") = File(root, "pass.txt").also { it.writeText("$text\n") }

    @Test
    fun backupTakenDuringWritesIsConsistentAndARestoreIsByteEqualAndDevicesRefill(): Unit = runBlocking {
        val (a, b) = workspace()
        sale(a, "s-0")
        syncAll(listOf(a, b))
        val writer = launch(Dispatchers.Default) {
            repeat(25) { i ->
                sale(a, "s-w$i")
                a.sync()
                yield()
            }
        }
        val during = (1..3).map {
            now += 1_000
            withContext(Dispatchers.IO) { backups().create(instance, server, "test") }
        }
        writer.join()
        for (info in during) {
            val w = info.manifest!!.workspaces.single()
            // Database and log stand at the same op: the pair was copied with the workspace held still.
            assertEquals(w.head, scalar(entry(info.file, "workspaces/$WS/projection.sqlite"), "SELECT cursor FROM sync_state WHERE id = 1"), info.file.name)
            assertEquals(w.head, scalar(entry(info.file, "workspaces/$WS/oplog.sqlite"), "SELECT MAX(seq) FROM ops"))
        }
        assertEquals(during.map { it.manifest!!.workspaces.single().head }.sorted(), during.map { it.manifest!!.workspaces.single().head })

        syncAll(listOf(a, b))
        now += 1_000
        val kept = backups().create(instance, server, "test")
        val m = kept.manifest!!.workspaces.single()
        assertEquals(m.head, server.pull(WS, 0, 1).durable, "marked durable only after the archive verified")
        val archivedBytes = sha(entry(kept.file, "workspaces/$WS/projection.sqlite"))
        // More work after the backup, on both devices and the server.
        sale(a, "s-after-a", 2)
        sale(b, "s-after-b", 3)
        syncAll(listOf(a, b))
        assertTrue(server.head(WS) > m.head)
        val postedBefore = a.db.ids("SELECT id FROM vouchers WHERE status = 'posted' ORDER BY id")

        server.close()
        instance.close()
        val report = backups().restore(kept.file, null, null, confirm = true, acceptLoss = false)
        assertTrue(report.applied, report.lines.toString())
        assertEquals(archivedBytes, sha(File(data, "workspaces/$WS/projection.sqlite")), "the restored database is the archived one, byte for byte")
        assertTrue(File(report.safety!!, "workspaces/$WS/projection.sqlite").isFile, "the current data is kept aside first")
        instance = Instance(File(data, "instance.sqlite")) { now }

        val page = server.pull(WS, 0, 1)
        assertEquals(m.head, page.head)
        assertEquals(m.head, page.epochStart)
        assertEquals(m.head, page.durable)
        assertNotEquals(m.epoch, page.epoch, "a new sync epoch")
        // Both devices are ahead of the restored server: they send back what it lost, and nothing is lost.
        syncAll(listOf(a, b))
        assertConverged(listOf(a, b))
        assertEquals(postedBefore, server.database(WS).ids("SELECT id FROM vouchers WHERE status = 'posted' ORDER BY id"))
        assertEquals(postedBefore, a.db.ids("SELECT id FROM vouchers WHERE status = 'posted' ORDER BY id"))
    }

    @Test
    fun wrongPassphraseFailsCleanlyAndCorruptArchivesAreDetected(): Unit = runBlocking {
        val (a, b) = workspace()
        sale(a, "s-1")
        syncAll(listOf(a, b))

        // Encrypted: right passphrase opens it, a wrong or missing one is a clear refusal, damage is caught by the cipher.
        config = config.copy(backupPassphraseFile = passphraseFile())
        val sealed = backups().create(instance, server, "test")
        assertTrue(sealed.encrypted && BackupCrypto.isEncrypted(sealed.file))
        assertTrue(backups().verify(sealed.file, "correct horse battery staple".toCharArray()).manifest.workspaces.isNotEmpty())
        val wrong = assertFailsWith<IllegalStateException> { backups().verify(sealed.file, "not the passphrase".toCharArray()) }
        assertTrue(wrong.message!!.contains("Wrong password"), wrong.message)
        val none = assertFailsWith<IllegalStateException> { backups().verify(sealed.file, null) }
        assertTrue(none.message!!.contains("encrypted"), none.message)
        val flipped = File(root, "flipped.zip").also { sealed.file.copyTo(it) }
        flipped.flip(flipped.length() / 2)
        assertFailsWith<IllegalStateException> { backups().verify(flipped, "correct horse battery staple".toCharArray()) }
        assertFailsWith<IllegalArgumentException>("a short passphrase file is refused up front") { config.copy(backupPassphraseFile = passphraseFile("short")).validate() }
        assertEquals(1, ServerBackups(config.copy(backupPassphraseFile = null), "test").list().count { it.encrypted }, "encrypted archives are listed without opening them")

        // Plain: a flipped byte anywhere, a tampered entry with the manifest kept, and a truncated file all fail.
        config = config.copy(backupPassphraseFile = null)
        now += 1_000
        val plain = backups().create(instance, server, "test")
        for (at in listOf(plain.file.length() / 3, plain.file.length() / 2, plain.file.length() - 40)) {
            val bad = File(root, "bad-$at.zip").also { plain.file.copyTo(it, overwrite = true) }
            bad.flip(at)
            assertFailsWith<IllegalStateException>("byte $at") { backups().verify(bad, null) }
        }
        val tampered = File(root, "tampered.zip")
        ZipOutputStream(tampered.outputStream()).use { out ->
            ZipFile(plain.file).use { z ->
                z.entries().asSequence().forEach { e ->
                    out.putNextEntry(ZipEntry(e.name))
                    val bytes = z.getInputStream(e).readBytes()
                    out.write(if (e.name.endsWith("oplog.sqlite")) bytes.also { it[bytes.size - 5] = (it[bytes.size - 5] + 1).toByte() } else bytes)
                    out.closeEntry()
                }
            }
        }
        val e = assertFailsWith<IllegalStateException> { backups().verify(tampered, null) }
        assertTrue(e.message!!.contains("Checksum mismatch"), e.message)
        val cut = File(root, "cut.zip").also { it.writeBytes(plain.file.readBytes().copyOf(plain.file.length().toInt() / 2)) }
        assertFailsWith<IllegalStateException> { backups().verify(cut, null) }
        assertFailsWith<IllegalStateException> { backups().verify(File(root, "empty.zip").also { it.writeBytes(ByteArray(0)) }, null) }
    }

    private fun File.flip(at: Long) {
        val bytes = readBytes()
        bytes[at.toInt()] = (bytes[at.toInt()].toInt() xor 0x55).toByte()
        writeBytes(bytes)
    }

    @Test
    fun retentionKeepsTheNewestAndAFailedBackupPrunesNothing(): Unit = runBlocking {
        val (a, b) = workspace()
        sale(a, "s-1")
        syncAll(listOf(a, b))
        config = config.copy(backupKeep = 2, backupIntervalHours = 24)
        val made = (1..4).map {
            now += 60_000
            backups().create(instance, server, "test").file.name
        }
        assertEquals(made.takeLast(2).reversed(), backups().list().map { it.file.name }, "only the newest two remain, newest first")
        assertTrue(instance.auditTail(50).any { it[2] == "backup.create" })

        // Due only after the interval.
        now += 23 * 3_600_000L
        assertEquals(null, backups().createIfDue(instance, server))
        now += 2 * 3_600_000L
        assertTrue(backups().createIfDue(instance, server) != null)
        assertEquals(2, backups().list().size)

        // A backup that cannot finish (its passphrase file is gone) fails loudly, removes nothing and leaves no scratch files.
        val before = backups().list().map { it.file.name }
        config = config.copy(backupPassphraseFile = File(root, "gone.txt"))
        assertFailsWith<IllegalArgumentException> { backups().create(instance, server, "test") }
        config = config.copy(backupPassphraseFile = null)
        assertEquals(before, backups().list().map { it.file.name })
        assertTrue(config.backupsDir.listFiles()!!.none { it.name.startsWith(".") })
        assertTrue(instance.auditTail(5).any { it[2] == "backup.failed" })
        assertEquals(null, instance.verifyAudit(), "the audit chain stays intact")
    }

    @Test
    fun restoreNeedsConfirmationAStoppedServerAndRefusesLosingChangesSilently(): Unit = runBlocking {
        val (a, b) = workspace()
        sale(a, "s-1")
        syncAll(listOf(a, b))
        val first = backups().create(instance, server, "test")
        sale(a, "s-2")
        sale(b, "s-3")
        syncAll(listOf(a, b))
        now += 1_000
        val second = backups().create(instance, server, "test")
        syncAll(listOf(a, b)) // devices see the newer durable point and drop their copies up to it
        val firstHead = first.manifest!!.workspaces.single().head
        val secondHead = second.manifest!!.workspaces.single().head
        assertTrue(secondHead > firstHead)

        server.close()
        instance.close()
        val untouched = treeHashes(data)
        // No confirmation: a plan only.
        val plan = backups().restore(second.file, null, null, confirm = false, acceptLoss = false)
        assertFalse(plan.applied)
        assertTrue(plan.lines.any { it.contains("--confirm") })
        assertEquals(untouched, treeHashes(data), "nothing changed")
        // An archive older than what devices were told is safe loses changes: refused unless accepted.
        val older = backups().restore(first.file, null, null, confirm = true, acceptLoss = false)
        assertFalse(older.applied)
        assertTrue(older.lines.any { it.contains("WARNING") && it.contains("lost") }, older.lines.toString())
        assertEquals(untouched, treeHashes(data), "still nothing changed")
        // A holder of the data directory (a running server) blocks it too.
        DataLock.tryAcquire(data)!!.use {
            assertFailsWith<IllegalStateException> { backups().restore(first.file, null, null, confirm = true, acceptLoss = true) }
        }

        // Accepted: one workspace is restored, accounts untouched; a device that is ahead of it is told, never silently skipped.
        val instanceBefore = sha(File(data, "instance.sqlite"))
        val done = backups().restore(first.file, null, WS, confirm = true, acceptLoss = true)
        assertTrue(done.applied)
        assertEquals(instanceBefore, sha(File(data, "instance.sqlite")), "a workspace restore leaves the accounts alone")
        instance = Instance(File(data, "instance.sqlite")) { now }
        val refused = assertFailsWith<SyncRefusedException> { a.sync() }
        assertTrue(refused.message!!.contains("older backup"), refused.message)
        // Nothing on the device was touched.
        assertEquals(listOf("posted"), a.db.ids("SELECT status FROM vouchers WHERE id = 's-2'"))
        assertEquals(listOf("posted"), b.db.ids("SELECT status FROM vouchers WHERE id = 's-3'"))
        assertFailsWith<SyncRefusedException> { a.sync() }
    }

    @Test
    fun standaloneExportOpensInTheAppRestoreWithMatchingCountsPicturesAndNumbering(): Unit = runBlocking {
        val (a, b) = workspace()
        sale(a, "s-1")
        sale(b, "s-2")
        sale(a, "s-3", 4)
        val png = ByteArray(300) { (it * 7).toByte() }
        val picture = sha256Hex(png)
        DatabaseTransactionRunner(a.db).writeWith("test.picture") { c ->
            c.usePrepared(
                "INSERT INTO attachments (id, firmId, entityType, entityId, fileName, mimeType, sizeBytes, storagePath, sha256, createdAt, updatedAt, deletedAt, revision, originDeviceId) " +
                    "VALUES ('img:item-item-widget', '$FIRM', 'item', 'item-widget', 'photo.png', 'image/png', 300, 'blob:sha256:$picture', '$picture', 1, 1, NULL, 0, 'x')",
            ) { it.step() }
        }
        File(data, "workspaces/$WS/attachments").apply { mkdirs() }.resolve(picture).writeBytes(png)
        syncAll(listOf(a, b))

        val out = File(root, "export.openbill.zip")
        val manifest = backups().exportWorkspace(WS, server, out, null)
        val verified = OpenBillBackup.verify(out, OPENBILL_DATABASE_VERSION)
        val db = server.database(WS)
        for ((table, key) in mapOf("vouchers" to "vouchers", "parties" to "parties", "items" to "items", "journal_entries" to "journal_entries", "stock_movements" to "stock_movements", "voucher_lines" to "voucher_lines")) {
            assertEquals(db.ids("SELECT COUNT(*) FROM $table").single().toLong(), verified.recordCounts[key], "count of $table")
        }
        assertEquals(manifest.recordCounts, verified.recordCounts)
        assertEquals(listOf("Sim Traders"), verified.firms.map { it.name })
        assertTrue(verified.files.keys.any { it == "attachments/logos/item-item-widget.png" })

        // Restore it as the app does: a standalone business with full data, its picture, and counters that go on.
        val r = File(root, "restored")
        OpenBillBackup.restore(out, DataLocation(File(r, "openbill.db"), mapOf("logos" to File(r, "logos"), "attachments" to File(r, "attachments"))), OPENBILL_DATABASE_VERSION)
        assertContentEquals(png, File(r, "logos/item-item-widget.png").readBytes())
        val restored = openBillDatabase(Room.databaseBuilder<OpenBillDatabase>(name = File(r, "openbill.db").path))
        try {
            assertFalse(SyncOutbox(restored).isEnabled(), "standalone: not synced")
            assertEquals(db.ids("SELECT id FROM vouchers ORDER BY id"), restored.ids("SELECT id FROM vouchers ORDER BY id"))
            assertEquals(db.ids("SELECT SUM(debit) FROM journal_entries"), restored.ids("SELECT SUM(debit) FROM journal_entries"))
            val used = restored.ids("SELECT number FROM vouchers WHERE number IS NOT NULL")
            val repos = restored.roomRepositories()
            val at = BASE
            repos.vouchers.saveDraft(bill("n-1", VoucherType.SALE, "cust-1", a.today(), at, listOf(Triple("item-widget", 1L, 1_000L))))
            repos.vouchers.post("n-1", at)
            val next = restored.ids("SELECT number FROM vouchers WHERE id = 'n-1'").single()
            assertTrue(next !in used && Regex("INV-[AB]-\\d{4}").matches(next), "a new number that repeats none: $next (used $used)")
        } finally {
            restored.close()
        }

        // The same file from an archive, without the server.
        val archive = backups().create(instance, server, "test")
        val again = File(root, "from-archive.openbill.zip")
        assertEquals(verified.recordCounts, backups().exportFromArchive(archive.file, null, WS, again, null).recordCounts)
        assertEquals(verified.recordCounts, OpenBillBackup.verify(again, OPENBILL_DATABASE_VERSION).recordCounts)
        // Sealed with a password, it needs it.
        val sealed = File(root, "sealed.openbill.zip")
        backups().exportWorkspace(WS, server, sealed, "a good password".toCharArray())
        assertTrue(BackupCrypto.isEncrypted(sealed))
        assertEquals(verified.recordCounts, OpenBillBackup.verify(sealed, OPENBILL_DATABASE_VERSION, "a good password".toCharArray()).recordCounts)
    }

    @Test
    fun theOwnerDownloadsTheStandaloneBackupOverHttpAndNobodyElseCan(): Unit = runBlocking {
        val dir = File(root, "http")
        val running = startServer(ServerConfig(File(dir, "data"), port = 0))
        val client = HttpClient(OkHttp)
        try {
            val owner = running.app.instance.createUser("owner", Passwords.hash("correct horse battery"), admin = true)
            running.app.instance.createUser("clerk", Passwords.hash("correct horse battery"), admin = false)
            running.app.instance.createWorkspace("Sim Traders", owner, id = WS)
            val http = HttpSyncTransport(running.baseUrl, HttpSyncTransport.login(client, running.baseUrl, "owner", "correct horse battery"), client)
            assertFailsWith<SyncRefusedException>("not seeded yet") { http.exportBackup(WS) }
            val a = SimDevice("A", File(dir, "a"), "A", running.app.sync, 1).also { devices += it }
            a.open()
            seedFirm(a.repos)
            sale(a, "s-1")
            val seed = File(dir, "seed.db")
            SyncSnapshots.vacuumInto(a.file, seed)
            http.seed(WS, seed.readBytes())
            val bytes = http.exportBackup(WS)
            val file = File(dir, "download.openbill.zip").also { it.writeBytes(bytes) }
            val manifest = OpenBillBackup.verify(file, OPENBILL_DATABASE_VERSION)
            assertEquals(listOf("Sim Traders"), manifest.firms.map { it.name })
            assertEquals(1L, manifest.recordCounts["vouchers"])
            assertTrue(running.app.instance.auditTail(10).any { it[2] == "workspace.export" })
            // A forged sign-in and a user who is no member of the workspace get nothing.
            assertFailsWith<SyncRefusedException> { HttpSyncTransport(running.baseUrl, "obrt_forged", client).exportBackup(WS) }
            val clerk = HttpSyncTransport(running.baseUrl, HttpSyncTransport.login(client, running.baseUrl, "clerk", "correct horse battery"), client)
            assertFailsWith<SyncRefusedException> { clerk.exportBackup(WS) }
        } finally {
            client.close()
            running.close()
        }
    }

    @Test
    fun unreferencedPicturesAreSweptAfterTheGracePeriodOnly(): Unit = runBlocking {
        val (a, b) = workspace()
        val kept = ByteArray(40) { 1 }
        val orphanOld = ByteArray(40) { 2 }
        val orphanNew = ByteArray(40) { 3 }
        val store = File(data, "workspaces/$WS/attachments").apply { mkdirs() }
        DatabaseTransactionRunner(a.db).writeWith("test.picture") { c ->
            c.usePrepared(
                "INSERT INTO attachments (id, firmId, entityType, entityId, fileName, mimeType, sizeBytes, storagePath, sha256, createdAt, updatedAt, deletedAt, revision, originDeviceId) " +
                    "VALUES ('img:$FIRM', '$FIRM', 'firm', '$FIRM', 'logo.png', 'image/png', 40, 'blob:sha256:${sha256Hex(kept)}', '${sha256Hex(kept)}', 1, 1, NULL, 0, 'x')",
            ) { it.step() }
        }
        syncAll(listOf(a, b))
        val keptFile = File(store, sha256Hex(kept)).also { it.writeBytes(kept) }
        val oldFile = File(store, sha256Hex(orphanOld)).also { it.writeBytes(orphanOld) }
        val newFile = File(store, sha256Hex(orphanNew)).also { it.writeBytes(orphanNew) }
        val grace = config.blobGraceHours * 3_600_000L
        // Both the referenced and the stale orphan are old; only the orphan goes. The fresh orphan is within the grace period.
        listOf(keptFile, oldFile).forEach { it.setLastModified(now - grace - 3_600_000L) }
        newFile.setLastModified(now - 3_600_000L)
        assertEquals(1, backups().sweepBlobs(instance))
        assertTrue(keptFile.isFile && newFile.isFile && !oldFile.isFile)
        now += grace + 2 * 3_600_000L
        assertEquals(1, backups().sweepBlobs(instance), "once the grace passes, the fresh orphan goes too")
        assertTrue(keptFile.isFile && !newFile.isFile)
        assertTrue(instance.auditTail(5).any { it[2] == "blob.sweep" })
    }
}
