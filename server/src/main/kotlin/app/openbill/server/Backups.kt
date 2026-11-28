package app.openbill.server

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import app.openbill.core.backup.BackupCrypto
import app.openbill.core.backup.BackupException
import app.openbill.core.backup.DataLocation
import app.openbill.core.backup.OpenBillBackup
import app.openbill.core.database.OPENBILL_DATABASE_VERSION
import app.openbill.core.sync.MediaKey
import app.openbill.core.sync.SyncServer
import app.openbill.core.sync.SyncSnapshots
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory

/** A workspace as an archive holds it: [head] is the last op in its log copy, [epoch] the sync epoch it was taken in. */
class ArchivedWorkspace(val id: String, val name: String, val head: Long, val epoch: String)

/** `server-manifest.json` of a server archive: what it holds and the SHA-256 of every other entry. */
class ArchiveManifest(val serverVersion: String, val createdAt: Long, val workspaces: List<ArchivedWorkspace>, val files: Map<String, String>) {
    fun toJson(): String = JsonObject(
        mapOf(
            "formatVersion" to JsonPrimitive(ServerBackups.FORMAT),
            "serverVersion" to JsonPrimitive(serverVersion),
            "createdAt" to JsonPrimitive(createdAt),
            "workspaces" to JsonArray(
                workspaces.map { w -> buildJsonObject { put("id", w.id); put("name", w.name); put("head", w.head); put("epoch", w.epoch) } },
            ),
            "sha256" to JsonObject(files.mapValues { JsonPrimitive(it.value) }),
        ),
    ).toString()

    companion object {
        fun parse(text: String): ArchiveManifest {
            val o = Json.parseToJsonElement(text).jsonObject
            val format = o.getValue("formatVersion").jsonPrimitive.long
            check(format <= ServerBackups.FORMAT) { "This archive is from a newer OpenBill Server (format $format); update the server first" }
            return ArchiveManifest(
                o.getValue("serverVersion").jsonPrimitive.content,
                o.getValue("createdAt").jsonPrimitive.long,
                o.getValue("workspaces").jsonArray.map {
                    val w = it.jsonObject
                    ArchivedWorkspace(w.getValue("id").jsonPrimitive.content, w.getValue("name").jsonPrimitive.content, w.getValue("head").jsonPrimitive.long, w.getValue("epoch").jsonPrimitive.content)
                },
                o.getValue("sha256").jsonObject.mapValues { it.value.jsonPrimitive.content },
            )
        }
    }
}

/** An archive in the backup folder; [manifest] is known for plain archives (an encrypted one is opened with `backup verify`). */
class BackupInfo(val file: File, val size: Long, val encrypted: Boolean, val manifest: ArchiveManifest?)

class Verified(val manifest: ArchiveManifest, val warnings: List<String>)

/** What `restore` did, or (when [applied] is false) would do. */
class RestoreReport(val applied: Boolean, val lines: List<String>, val safety: File?)

/**
 * Holds the data directory while a server runs or an offline admin step rewrites it: a restore can only start when
 * nobody else holds it. An OS file lock, so a crashed server never leaves it stuck.
 */
class DataLock private constructor(private val channel: FileChannel, private val lock: FileLock) : AutoCloseable {
    override fun close() {
        runCatching { lock.release() }
        runCatching { channel.close() }
    }

    companion object {
        fun tryAcquire(dataDir: File): DataLock? {
            dataDir.mkdirs()
            val channel = FileChannel.open(File(dataDir, ".server.lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            val lock = try {
                channel.tryLock()
            } catch (e: OverlappingFileLockException) {
                null
            }
            if (lock == null) {
                channel.close()
                return null
            }
            return DataLock(channel, lock)
        }
    }
}

/**
 * Server backups, restore and the standalone export (docs/10-server.md section 9, S1d).
 *
 * An archive is one zip per run: `instance/instance.sqlite` (accounts, devices, workspaces, the hash-chained audit
 * log), `config/server.toml`, and per workspace `projection.sqlite`, `oplog.sqlite` and the picture blobs
 * `attachments/<sha256>`, plus `server-manifest.json` with every entry's SHA-256. SQLite files are made with
 * `VACUUM INTO` (a consistent copy while the server runs; inside the server the workspace is held still while its
 * database and log are copied, so both stand at one seq). With a passphrase file the zip is sealed with the apps'
 * password envelope (AES-256-GCM, PBKDF2). Every archive is verified (checksums, integrity_check, schema, log against
 * database) before it counts: an older one is pruned and devices are told the changes are durable only after that.
 * TLS keys are not archived (ponytail: they are secrets of the host; copy `keys/` with your own tools).
 */
class ServerBackups(private val config: ServerConfig, private val version: String, private val now: () -> Long = System::currentTimeMillis) {
    private val log = LoggerFactory.getLogger("openbill.backup")
    private val dataDir = config.dataDir
    private val workspacesDir = File(dataDir, "workspaces")
    private val blobs = BlobStore(workspacesDir)

    /** One backup at a time within this process (the schedule and an admin trigger). */
    private val running = Any()

    // ---- create ----

    /**
     * Takes, writes, verifies and prunes. With [sync] (inside the running server) each workspace is copied while held
     * still and its changes are marked durable once the archive verified; without it (admin command) the database is
     * copied first and the log second, so the log copy is never behind the database copy and opening it replays the tail.
     */
    fun create(instance: Instance, sync: SyncServer?, by: String): BackupInfo = synchronized(running) {
        val dir = ensureDir()
        val started = now()
        val passphrase = try {
            config.backupPassphrase()
        } catch (e: IllegalArgumentException) {
            runCatching { instance.audit(null, "backup.failed", null, by, e.message?.take(300)) }
            throw e
        }
        val work = Files.createTempDirectory(dir.toPath(), ".work-").toFile()
        try {
            val workspaces = instance.allWorkspaces().filter { File(workspacesDir, "${it.id}/${SyncServer.PROJECTION}").isFile }
            val entries = LinkedHashMap<String, File>()
            val archived = ArrayList<ArchivedWorkspace>()
            for (w in workspaces) {
                val projection = File(work, "${w.id}.projection.sqlite")
                val oplog = File(work, "${w.id}.oplog.sqlite")
                if (sync != null) {
                    runBlocking { sync.checkpoint(w.id, projection, oplog) }
                } else {
                    SyncSnapshots.vacuumInto(File(workspacesDir, "${w.id}/${SyncServer.PROJECTION}"), projection)
                    SyncSnapshots.vacuumInto(File(workspacesDir, "${w.id}/${SyncServer.OPLOG}"), oplog)
                }
                val head = query(oplog, "SELECT COALESCE(MAX(seq), 0) FROM ops") { it.getLong(0) } ?: 0L
                val epoch = query(oplog, "SELECT value FROM meta WHERE key = 'epoch'") { it.getText(0) }.orEmpty()
                archived += ArchivedWorkspace(w.id, w.name, head, epoch)
                entries["workspaces/${w.id}/projection.sqlite"] = projection
                entries["workspaces/${w.id}/oplog.sqlite"] = oplog
                File(workspacesDir, "${w.id}/attachments").listFiles { f -> f.isFile && BlobStore.SHA.matches(f.name) }.orEmpty().sortedBy { it.name }
                    .forEach { entries["workspaces/${w.id}/attachments/${it.name}"] = it }
            }
            val inst = File(work, "instance.sqlite")
            SyncSnapshots.vacuumInto(File(dataDir, "instance.sqlite"), inst)
            entries["instance/instance.sqlite"] = inst
            config.configFile?.takeIf { it.isFile }?.let { entries["config/server.toml"] = it }

            val sums = LinkedHashMap<String, String>()
            val zip = File(work, "archive.zip")
            ZipOutputStream(zip.outputStream().buffered()).use { out ->
                for ((name, file) in entries) {
                    out.putNextEntry(ZipEntry(name))
                    sums[name] = file.inputStream().use { copyHashing(it, out) }
                    out.closeEntry()
                }
                out.putNextEntry(ZipEntry(MANIFEST))
                out.write(ArchiveManifest(version, started, archived, sums).toJson().toByteArray())
                out.closeEntry()
            }
            val sealed = if (passphrase == null) zip else File(work, "archive.enc").also { enc ->
                zip.inputStream().buffered().use { i -> enc.outputStream().buffered().use { BackupCrypto.encrypt(i, it, passphrase) } }
            }
            val verified = verify(sealed, passphrase)
            val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(started))
            val target = generateSequence(0) { it + 1 }.map { File(dir, "openbill-server-$stamp" + (if (it == 0) "" else "-$it") + ".zip") }.first { !it.exists() }
            Files.move(sealed.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            privateFile(target)
            target.setLastModified(started)
            if (sync != null) runBlocking { archived.forEach { sync.markDurable(it.id, it.head) } }
            val pruned = prune(dir)
            val detail = "${archived.size} workspaces, ${target.length()} bytes, ${if (passphrase != null) "encrypted" else "not encrypted"}" +
                (if (pruned > 0) ", pruned $pruned" else "") + verified.warnings.joinToString("") { "; $it" }
            instance.audit(null, "backup.create", target.name, by, detail)
            log.info("Backup {} written ({})", target.name, detail)
            // Pictures are swept only after a backup that verified, never because of one that failed.
            runCatching { sweepBlobs(instance) }.onFailure { log.warn("Picture sweep failed: {}", it.toString()) }
            BackupInfo(target, target.length(), passphrase != null, verified.manifest)
        } catch (e: Throwable) {
            runCatching { instance.audit(null, "backup.failed", null, by, e.message?.take(300)) }
            log.error("Backup failed: {}", e.toString())
            throw e
        } finally {
            passphrase?.fill(' ')
            work.deleteRecursively()
        }
    }

    /** Waits for a backup that is running now. */
    fun quiesce() = synchronized(running) {}

    /** Removes the half-made files a crash left in the backup folder. */
    fun cleanScratch() {
        config.backupsDir.listFiles { f -> SCRATCH.any { f.name.startsWith(it) } }?.forEach { it.deleteRecursively() }
    }

    /** Runs [create] when the newest archive is older than the configured interval (0 hours: never). Null when nothing was due. */
    fun createIfDue(instance: Instance, sync: SyncServer?): BackupInfo? {
        if (config.backupIntervalHours <= 0) return null
        val newest = archives().firstOrNull()?.lastModified() ?: 0L
        if (now() - newest < config.backupIntervalHours * 3_600_000L) return null
        return create(instance, sync, "schedule")
    }

    /** Keeps the newest [ServerConfig.backupKeep] archives; returns how many went. */
    private fun prune(dir: File): Int = archives(dir).drop(config.backupKeep).onEach { it.delete() }.size

    private fun archives(dir: File = config.backupsDir): List<File> =
        dir.listFiles { f -> f.isFile && f.name.startsWith("openbill-server-") && f.name.endsWith(".zip") }.orEmpty().sortedByDescending { it.name }

    /** Archives in the backup folder, newest first. */
    fun list(): List<BackupInfo> = archives().map { f ->
        val encrypted = BackupCrypto.isEncrypted(f)
        BackupInfo(f, f.length(), encrypted, if (encrypted) null else runCatching { ZipFile(f).use { manifestOf(it) } }.getOrNull())
    }

    /** Resolves an archive given by path or by name in the backup folder. */
    fun resolve(name: String): File = File(name).takeIf { it.isFile } ?: File(config.backupsDir, name).takeIf { it.isFile } ?: throw IllegalArgumentException("No archive $name")

    // ---- verify ----

    /**
     * Opens the archive (decrypting it with [passphrase]), checks every entry against the manifest, every SQLite file
     * (`integrity_check`, schema not newer than this server's) and that each workspace's database does not stand ahead of
     * its log. A damaged picture is a warning, not a failure: it does not stop the other data from being protected.
     */
    fun verify(archive: File, passphrase: CharArray?): Verified {
        val stage = Files.createTempDirectory(ensureDir().toPath(), ".verify-").toFile()
        try {
            return open(archive, passphrase, stage, withBlobs = false)
        } finally {
            stage.deleteRecursively()
        }
    }

    private fun open(archive: File, passphrase: CharArray?, stage: File, withBlobs: Boolean): Verified = withPlain(archive, passphrase) { plain ->
        try {
            ZipFile(plain).use { zip ->
                val m = manifestOf(zip)
                val seen = HashSet<String>()
                val warnings = ArrayList<String>()
                for (e in zip.entries().asSequence()) {
                    if (e.isDirectory || e.name == MANIFEST) continue
                    check(ENTRY.matches(e.name)) { "The archive holds an unexpected entry ${e.name.take(80)}" }
                    check(seen.add(e.name)) { "The archive lists ${e.name} twice" }
                    val expected = m.files[e.name] ?: error("${e.name} is not in the archive's manifest")
                    val blob = e.name.contains("/attachments/")
                    val target = if (!blob || withBlobs) File(stage, e.name).also { it.parentFile.mkdirs() } else null
                    val actual = zip.getInputStream(e).use { i -> if (target == null) copyHashing(i, null) else target.outputStream().buffered().use { copyHashing(i, it) } }
                    check(actual == expected) { "Checksum mismatch for ${e.name}: the archive is damaged" }
                    if (blob && actual != e.name.substringAfterLast('/')) warnings += "a stored picture was already damaged (${e.name.substringAfterLast('/').take(12)})"
                }
                check(seen == m.files.keys) { "The archive does not hold what its manifest lists" }
                checkDatabase(File(stage, "instance/instance.sqlite"), Instance.SCHEMA.toInt())
                for (w in m.workspaces) {
                    check(SyncServer.ID.matches(w.id)) { "Bad workspace id in the archive" }
                    val projection = File(stage, "workspaces/${w.id}/projection.sqlite")
                    val oplog = File(stage, "workspaces/${w.id}/oplog.sqlite")
                    checkDatabase(projection, OPENBILL_DATABASE_VERSION)
                    checkDatabase(oplog, null)
                    val head = query(oplog, "SELECT COALESCE(MAX(seq), 0) FROM ops") { it.getLong(0) } ?: 0L
                    val cursor = query(projection, "SELECT cursor FROM sync_state WHERE id = 1") { it.getLong(0) } ?: error("Workspace ${w.id} has no sync state")
                    check(head == w.head && cursor <= head) { "Workspace ${w.id}: its database and its log do not match" }
                }
                Verified(m, warnings)
            }
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: BackupException) {
            throw IllegalStateException(e.message, e)
        } catch (e: Exception) {
            // A damaged zip, a database that will not open, a manifest that does not parse: all the same answer.
            throw IllegalStateException("The archive is damaged or not a server archive: ${e.message}", e)
        }
    }

    private fun manifestOf(zip: ZipFile): ArchiveManifest {
        val entry = zip.getEntry(MANIFEST) ?: error("Not a server archive: no $MANIFEST")
        return ArchiveManifest.parse(zip.getInputStream(entry).use { it.readNBytes(MAX_MANIFEST) }.decodeToString())
    }

    private fun <T> withPlain(archive: File, passphrase: CharArray?, block: (File) -> T): T {
        check(archive.isFile) { "No such archive: $archive" }
        if (!BackupCrypto.isEncrypted(archive)) return block(archive)
        check(passphrase != null) { "${archive.name} is encrypted: set backup.passphrase_file (or OPENBILL_BACKUP_PASSPHRASE_FILE) to the passphrase file" }
        val plain = File.createTempFile(".plain-", ".zip", ensureDir())
        try {
            try {
                archive.inputStream().buffered().use { i -> plain.outputStream().buffered().use { BackupCrypto.decrypt(i, it, passphrase) } }
            } catch (e: BackupException) {
                throw IllegalStateException(e.message, e)
            }
            return block(plain)
        } finally {
            plain.delete()
        }
    }

    private fun checkDatabase(file: File, maxVersion: Int?) {
        check(file.isFile) { "The archive lacks ${file.name}" }
        val integrity = query(file, "PRAGMA integrity_check") { it.getText(0) }
        check(integrity == "ok") { "${file.name} is damaged: $integrity" }
        val v = query(file, "PRAGMA user_version") { it.getLong(0) } ?: 0L
        if (maxVersion != null) check(v in 1..maxVersion) { "${file.name} is schema $v; this server handles up to $maxVersion (downgrade refused)" }
    }

    // ---- restore ----

    /**
     * Restores [archive] into the data directory while the server is stopped: the whole instance ([workspace] null) or one
     * workspace (accounts stay as they are). Nothing changes without [confirm]; the current files are moved to
     * `restore-safety-<time>/` first and put back if anything fails. An archive older than what devices were told is
     * safe ([SyncServer.durableOf]) loses changes for good, so that needs [acceptLoss]. Devices that are ahead of the
     * restored log re-send what they hold, or are told plainly (see `SyncClient.refill`); the new epoch starts here.
     */
    fun restore(archive: File, passphrase: CharArray?, workspace: String?, confirm: Boolean, acceptLoss: Boolean): RestoreReport {
        val lock = DataLock.tryAcquire(dataDir) ?: throw IllegalStateException("The server is running (or another admin command is): stop it first, then restore")
        lock.use {
            val started = now()
            val stage = File(dataDir, ".restore-$started").also { Files.createDirectories(it.toPath()) }
            try {
                val verified = open(archive, passphrase, stage, withBlobs = true)
                val m = verified.manifest
                val chosen = if (workspace == null) m.workspaces else m.workspaces.filter { it.id == workspace }.ifEmpty { throw IllegalArgumentException("The archive has no workspace $workspace") }
                val lines = ArrayList<String>()
                lines += "Archive ${archive.name}: made ${Instant.ofEpochMilli(m.createdAt)} by server ${m.serverVersion}"
                lines += if (workspace == null) "Restores the accounts and devices (instance.sqlite) and ${chosen.size} workspace(s): ${chosen.joinToString { "${it.name} (${it.id}) at change ${it.head}" }}"
                else "Restores workspace ${chosen.single().name} (${workspace}) at change ${chosen.single().head}; accounts and devices stay as they are"
                var lost = false
                for (w in chosen) {
                    val oplog = File(workspacesDir, "${w.id}/${SyncServer.OPLOG}")
                    val durable = if (oplog.isFile) runCatching { SyncServer.durableOf(oplog) }.getOrDefault(0L) else 0L
                    if (w.head < durable) {
                        lost = true
                        lines += "WARNING ${w.name}: devices were told changes up to $durable are safe, this archive stops at ${w.head}. Changes ${w.head + 1}..$durable would be lost for good."
                    }
                }
                if (lost && !acceptLoss) {
                    lines += "Refused: use a newer archive, or add --accept-lost-changes if you accept losing those changes."
                    return RestoreReport(false, lines, null)
                }
                lines += if (workspace == null) "The current instance.sqlite and these workspace folders are kept in restore-safety-<time>/ first." else "The current workspace folder is kept in restore-safety-<time>/ first."
                lines += "Pictures the server holds but the archive lacks are kept. Devices start a new sync epoch and re-send changes this archive lacks."
                if (workspace == null) lines += "Accounts come from the archive: devices that signed in again since it was made must be connected again with a new code."
                if (!confirm) {
                    lines += "Nothing was changed. Add --confirm to restore."
                    return RestoreReport(false, lines, null)
                }
                val safety = File(dataDir, "restore-safety-" + DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(started))).let { base ->
                    generateSequence(0) { it + 1 }.map { if (it == 0) base else File("${base.path}-$it") }.first { !it.exists() }
                }.also { Files.createDirectories(it.toPath()) }
                swap(stage, safety, chosen, workspace == null)
                lines += "Restored. The previous files are in ${safety.name}."
                return RestoreReport(true, lines, safety)
            } finally {
                stage.deleteRecursively()
            }
        }
    }

    private fun swap(stage: File, safety: File, chosen: List<ArchivedWorkspace>, withInstance: Boolean) {
        val done = ArrayList<Pair<File, File>>()
        val created = ArrayList<File>()
        fun move(from: File, to: File) {
            to.parentFile.mkdirs()
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
            done += from to to
        }
        try {
            if (withInstance) {
                listOf("", "-wal", "-shm").map { File(dataDir, "instance.sqlite$it") }.filter { it.exists() }.forEach { move(it, File(safety, it.name)) }
                move(File(stage, "instance/instance.sqlite"), File(dataDir, "instance.sqlite"))
                privateFile(File(dataDir, "instance.sqlite"))
                val config = File(stage, "config/server.toml")
                if (config.isFile) {
                    val current = this.config.configFile ?: File(dataDir, "server.toml")
                    // Settings of the old host are not forced on this one: kept beside the current file to compare.
                    val target = if (current.exists()) File(dataDir, "server.toml.from-backup") else current
                    move(config, target)
                }
            }
            for (w in chosen) {
                val live = File(workspacesDir, w.id)
                if (live.exists()) move(live, File(safety, "workspaces/${w.id}"))
                workspacesDir.mkdirs()
                move(File(stage, "workspaces/${w.id}"), live)
                created += live
                privateDir(live)
                listOf(SyncServer.PROJECTION, SyncServer.OPLOG).forEach { privateFile(File(live, it)) }
                // Pictures added after the archive was made stay (their rows come back from the devices).
                val kept = File(safety, "workspaces/${w.id}/attachments")
                File(live, "attachments").mkdirs()
                kept.listFiles { f -> f.isFile && BlobStore.SHA.matches(f.name) }.orEmpty().forEach { f ->
                    val to = File(live, "attachments/${f.name}")
                    if (!to.exists()) runCatching { Files.createLink(to.toPath(), f.toPath()) }.getOrElse { Files.copy(f.toPath(), to.toPath(), StandardCopyOption.COPY_ATTRIBUTES) }
                }
                SyncServer.startRestoredEpoch(File(live, SyncServer.OPLOG))
            }
        } catch (e: Throwable) {
            created.forEach { it.deleteRecursively() }
            done.asReversed().forEach { (from, to) -> if (to.exists() && !from.exists()) runCatching { Files.move(to.toPath(), from.toPath(), StandardCopyOption.ATOMIC_MOVE) } }
            throw IllegalStateException("Restore failed and was rolled back: ${e.message}", e)
        }
    }

    // ---- standalone export ----

    /**
     * An OpenBill app backup (`*.openbill.zip`, what Restore from backup in the apps takes) of one workspace, with its
     * pictures: [projection] is a private consistent copy of its database (changed here), [blob] finds a picture by hash.
     * The result is a standalone business: no sync identity, number counters that go on after the highest number issued.
     */
    fun exportStandalone(projection: File, blob: (String) -> File?, out: File, passphrase: CharArray?): app.openbill.core.backup.BackupManifest {
        val work = Files.createTempDirectory(out.absoluteFile.parentFile.apply { mkdirs() }.toPath(), ".export-").toFile()
        try {
            val pictures = queryAll(projection, "SELECT id, sha256 FROM attachments WHERE id LIKE 'img:%' AND deletedAt IS NULL AND sha256 IS NOT NULL") { it.getText(0) to it.getText(1) }
            SyncSnapshots.toStandalone(projection)
            val logos = File(work, "logos").apply { mkdirs() }
            File(work, "attachments").mkdirs()
            for ((id, sha) in pictures) {
                val key = MediaKey.parse(id) ?: continue
                val source = blob(sha)?.takeIf { it.isFile && sha256(it) == sha } ?: continue
                Files.copy(source.toPath(), File(logos, key.name + (if (key.signature) "-signature" else "") + ".png").toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            return OpenBillBackup.create(
                DataLocation(projection, mapOf("logos" to logos, "attachments" to File(work, "attachments"))), out, version, password = passphrase,
            )
        } finally {
            work.deleteRecursively()
        }
    }

    /** A workspace of the running server (or of the stopped data directory) exported to [out]; the picture bytes come from its store. */
    fun exportWorkspace(workspace: String, sync: SyncServer?, out: File, passphrase: CharArray?): app.openbill.core.backup.BackupManifest {
        val copy = File.createTempFile(".export-", ".sqlite", ensureDir())
        try {
            copy.delete()
            if (sync != null) runBlocking { sync.copyProjection(workspace, copy) } else SyncSnapshots.vacuumInto(File(workspacesDir, "$workspace/${SyncServer.PROJECTION}"), copy)
            return exportStandalone(copy, { sha -> blobs.file(workspace, sha) }, out, passphrase)
        } finally {
            copy.delete()
            File(copy.path + "-wal").delete()
            File(copy.path + "-shm").delete()
        }
    }

    /** The same export of a workspace inside an archive, without restoring it (the server may be gone). */
    fun exportFromArchive(archive: File, passphrase: CharArray?, workspace: String, out: File, outPassphrase: CharArray?): app.openbill.core.backup.BackupManifest {
        val stage = Files.createTempDirectory(ensureDir().toPath(), ".export-from-").toFile()
        try {
            val m = open(archive, passphrase, stage, withBlobs = true).manifest
            require(m.workspaces.any { it.id == workspace }) { "The archive has no workspace $workspace" }
            val projection = File(stage, "workspaces/$workspace/projection.sqlite")
            return exportStandalone(projection, { sha -> File(stage, "workspaces/$workspace/attachments/$sha") }, out, outPassphrase)
        } finally {
            stage.deleteRecursively()
        }
    }

    // ---- picture garbage collection ----

    /**
     * Mark and sweep: a picture file no row of its workspace refers to (`attachments.sha256` and `storagePath`, a firm's
     * logo and signature path) and older than the grace period goes. A workspace whose database cannot be read is skipped,
     * never swept. Returns how many files went.
     * ponytail: a device that uploaded a picture and stayed offline past the grace period before sending its row finds the
     * picture gone (it is sent again after that app restarts); raise backup.blob_grace_hours for devices that stay away long.
     */
    fun sweepBlobs(instance: Instance): Int {
        val cutoff = now() - config.blobGraceHours * 3_600_000L
        var removed = 0
        for (w in instance.allWorkspaces()) {
            val projection = File(workspacesDir, "${w.id}/${SyncServer.PROJECTION}")
            if (!projection.isFile) continue
            val referenced = runCatching {
                val hash = Regex("[0-9a-f]{64}")
                buildSet {
                    for (sql in listOf("SELECT sha256 FROM attachments", "SELECT storagePath FROM attachments", "SELECT logoPath FROM firms", "SELECT signaturePath FROM firms")) {
                        queryAll(projection, sql) { s -> if (s.isNull(0)) null else s.getText(0) }.filterNotNull().forEach { text -> hash.findAll(text).forEach { add(it.value) } }
                    }
                }
            }.getOrNull()
            if (referenced == null) {
                log.warn("Pictures of {} not swept: its database could not be read", w.id)
                continue
            }
            File(workspacesDir, "${w.id}/attachments").listFiles().orEmpty().filter { it.isFile }.forEach { f ->
                val stale = f.lastModified() < cutoff
                if ((BlobStore.SHA.matches(f.name) && f.name !in referenced && stale) || (f.name.endsWith(".tmp") && f.lastModified() < now() - 86_400_000L)) {
                    if (f.delete()) removed++
                }
            }
        }
        if (removed > 0) {
            instance.audit(null, "blob.sweep", null, "backup", "$removed unreferenced pictures removed")
            log.info("Removed {} unreferenced pictures", removed)
        }
        return removed
    }

    // ---- small helpers ----

    /** The backup folder (created private on first use); scratch files of exports and checks live here too. */
    fun workDir(): File = ensureDir()

    private fun ensureDir(): File = config.backupsDir.also { if (!it.isDirectory) privateDir(it) }

    private fun <T> queryAll(file: File, sql: String, read: (androidx.sqlite.SQLiteStatement) -> T): List<T> {
        val c: SQLiteConnection = BundledSQLiteDriver().open(file.path, SQLITE_OPEN_READONLY)
        try {
            return c.prepare(sql).use { s -> buildList { while (s.step()) add(read(s)) } }
        } finally {
            c.close()
        }
    }

    private fun <T> query(file: File, sql: String, read: (androidx.sqlite.SQLiteStatement) -> T): T? = queryAll(file, sql, read).firstOrNull()

    private fun copyHashing(input: InputStream, out: OutputStream?): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
            out?.write(buf, 0, n)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sha256(file: File): String = file.inputStream().use { copyHashing(it, null) }

    companion object {
        const val FORMAT = 1
        const val MANIFEST = "server-manifest.json"
        private const val MAX_MANIFEST = 4 shl 20
        private val SCRATCH = listOf(".work-", ".verify-", ".plain-", ".download-", ".export-")

        /** The only entry names an archive may hold: nothing can leave the staging folder. */
        private val ENTRY = Regex("instance/instance\\.sqlite|config/server\\.toml|workspaces/[A-Za-z0-9_-]{1,64}/(projection|oplog)\\.sqlite|workspaces/[A-Za-z0-9_-]{1,64}/attachments/[0-9a-f]{64}")
    }
}
