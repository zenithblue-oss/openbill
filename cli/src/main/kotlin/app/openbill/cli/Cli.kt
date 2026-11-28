package app.openbill.cli

import app.openbill.core.backup.BackupException
import app.openbill.core.backup.BackupFailure
import app.openbill.core.backup.DataLocation
import app.openbill.core.backup.OpenBillBackup
import app.openbill.core.data.roomRepositories
import app.openbill.core.database.OPENBILL_DATABASE_VERSION
import app.openbill.core.database.OpenBillDatabase
import app.openbill.core.database.openBillDatabase
import app.openbill.core.domain.model.Firm
import app.openbill.core.domain.model.Permission
import app.openbill.core.domain.repository.Repositories
import app.openbill.core.model.OnProgress
import app.openbill.core.model.Ulid
import java.io.File
import java.io.PrintStream
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/** Exit codes, a public contract (docs/11-cli.md section 4). */
object Exit {
    const val OK = 0
    const val INTERNAL = 1
    const val USAGE = 2
    const val VALIDATION = 3
    const val NOT_FOUND = 4
    const val CONFLICT = 5
    const val LOCKED = 6
    const val INTEGRITY = 7
    const val DENIED = 8
    const val SCHEMA = 10
}

class CliFailure(val code: Int, message: String) : Exception(message)

fun fail(code: Int, message: String): Nothing = throw CliFailure(code, message)

/** Process environment, injected so tests get a fixed clock and deterministic ids. */
class CliEnv(
    val out: PrintStream = System.out,
    val err: PrintStream = System.err,
    val clock: Clock = Clock.System,
    val newId: () -> String = { Ulid.create(Clock.System.now().toEpochMilliseconds()).toString() },
    val interactive: Boolean = System.console() != null,
    val readLine: () -> String? = { readlnOrNull() },
    val appVersion: String = CliEnv::class.java.`package`?.implementationVersion ?: "dev",
    val defaultDataDir: () -> File = ::desktopDataDirectory,
    /** OPENBILL_BACKUP_PASSWORD: encrypts `backup create` and opens encrypted archives (kept out of argv). */
    val backupPassword: CharArray? = System.getenv("OPENBILL_BACKUP_PASSWORD")?.takeIf { it.isNotEmpty() }?.toCharArray(),
    /** Hidden terminal input (passwords, PINs); null when there is no console. Never echoed. */
    val readSecret: (prompt: String) -> CharArray? = { prompt -> System.console()?.readPassword("%s", prompt) },
    /** OPENBILL_USER / OPENBILL_PIN sign in without flags; OPENBILL_NEW_PIN is a new user's PIN (`users add`). */
    val user: String? = System.getenv("OPENBILL_USER")?.takeIf { it.isNotBlank() },
    val pin: String? = System.getenv("OPENBILL_PIN")?.takeIf { it.isNotEmpty() },
    val newPin: String? = System.getenv("OPENBILL_NEW_PIN")?.takeIf { it.isNotEmpty() },
    /** The desktop app's preferences: owner (app-lock) PIN hash and the shared wrong-PIN back-off. */
    val lockStore: LockStore = LockStore.desktop(),
)

/** Global options, filled by the root command before a subcommand runs. */
class CliState(val env: CliEnv) {
    var dataDir: File? = null
    var backup: File? = null
    var json = false
    var quiet = false
    var yes = false
    var firm: String? = null
    var user: String? = null
    var pinStdin = false
    var signedInWithPin = false

    val out get() = env.out

    fun info(msg: String) {
        if (!quiet) env.err.println(msg)
    }

    private var lastProgress = 0L

    /**
     * Progress line on stderr, only on a terminal and not with `--quiet`: "stage 42% (420 of 1000)",
     * redrawn in place at most every 200 ms. Call [progressDone] after the operation.
     */
    val progress: OnProgress = { p ->
        val now = System.currentTimeMillis()
        if (env.interactive && !quiet && (now - lastProgress >= 200 || p.done == p.total)) {
            lastProgress = now
            val f = p.fraction
            val text = if (f == null) p.stage else "${p.stage} ${(f * 100).toInt()}% (${p.done} of ${p.total})"
            env.err.print("\r\u001b[K$text")
            env.err.flush()
        }
    }

    /** [progress] for [app.openbill.core.backup.OpenBillBackup] byte counts. */
    val backupProgress: app.openbill.core.backup.BackupProgress = { stage, done, total -> progress(app.openbill.core.model.Progress(stage, done, total)) }

    fun progressDone() {
        if (env.interactive && !quiet && lastProgress != 0L) env.err.print("\r\u001b[K")
        lastProgress = 0L
    }

    /** Confirmation for destructive operations: `--yes`, else a terminal prompt, else exit 2. */
    fun confirm(question: String) {
        if (yes) return
        if (!env.interactive) fail(Exit.USAGE, "$question Refusing without --yes (not a terminal)")
        env.err.print("$question [y/N] ")
        env.err.flush()
        if (env.readLine()?.trim()?.lowercase() !in setOf("y", "yes")) fail(Exit.USAGE, "Cancelled")
    }

    /** OPENBILL_BACKUP_PASSWORD, else a hidden prompt on a terminal when [archive] is encrypted. */
    fun backupPassword(archive: File): CharArray? {
        if (env.backupPassword != null || !app.openbill.core.backup.BackupCrypto.isEncrypted(archive)) return env.backupPassword
        val typed = if (env.interactive) env.readSecret("Backup password: ") else null
        return typed?.takeIf { it.isNotEmpty() } ?: fail(Exit.DENIED, "${archive.name} is encrypted; set OPENBILL_BACKUP_PASSWORD or run on a terminal to type it")
    }

    fun location(): DataLocation {
        val dir = dataDir ?: env.defaultDataDir()
        return DataLocation(File(dir, "openbill.db"), mapOf("logos" to File(dir, "logos"), "attachments" to File(dir, "attachments")))
    }

    /**
     * Runs [block] against the data source. Direct mode takes the desktop app's lock for writes
     * (exit 6 when the app runs); reads while the app runs use a `VACUUM INTO` snapshot. Backup
     * mode verifies and extracts the archive to a temporary directory and rejects writes.
     */
    fun <T> withData(write: Boolean, need: Permission? = null, block: suspend Data.() -> T): T {
        backup?.let { archive ->
            if (write) fail(Exit.DENIED, "A backup file is read-only; writes are rejected")
            val tmp = Files.createTempDirectory("openbill-cli").toFile()
            try {
                val prepared = OpenBillBackup.extract(archive, tmp, OPENBILL_DATABASE_VERSION, backupPassword(archive))
                return open(prepared.databaseFile, File(tmp, "attachments"), need, block)
            } finally {
                tmp.deleteRecursively()
            }
        }
        val loc = location()
        val dataDir = loc.databaseFile.parentFile
        if (!loc.databaseFile.isFile) fail(Exit.NOT_FOUND, "No OpenBill database in $dataDir")
        checkSchema(loc.databaseFile)
        val lock = InstanceLock.tryAcquire(dataDir)
        try {
            if (lock != null) return open(loc.databaseFile, dataDir, need, block)
            if (write) fail(Exit.LOCKED, "OpenBill is running for $dataDir (lock ${InstanceLock.file(dataDir)}); close it first")
            val tmp = Files.createTempDirectory("openbill-cli").toFile()
            try {
                val copy = File(tmp, "openbill.db")
                OpenBillBackup.snapshot(loc.databaseFile, copy)
                return open(copy, dataDir, need, block)
            } finally {
                tmp.deleteRecursively()
            }
        } finally {
            lock?.release()
        }
    }

    /** Exclusive access for schema changes and restore; no Room connection is opened. */
    fun <T> exclusive(block: (DataLocation) -> T): T {
        if (backup != null) fail(Exit.DENIED, "A backup file is read-only; writes are rejected")
        val loc = location()
        val dataDir = loc.databaseFile.parentFile.apply { mkdirs() }
        val lock = InstanceLock.tryAcquire(dataDir)
            ?: fail(Exit.LOCKED, "OpenBill is running for $dataDir (lock ${InstanceLock.file(dataDir)}); close it first")
        try {
            signInOwnerRaw(loc.databaseFile)
            return block(loc)
        } finally {
            lock.release()
        }
    }

    private fun <T> open(db: File, dataDir: File, need: Permission?, block: suspend Data.() -> T): T {
        val database = openBillDatabase(db.absolutePath)
        try {
            val repos = database.roomRepositories()
            return runBlocking {
                signIn(repos.users.observeUsers().first())
                // Screens the app gates by role (reports, exports, activity log, backups); writes are checked by the repositories.
                need?.let(app.openbill.core.domain.model.Access::require)
                Data(this@CliState, database, repos, dataDir).block()
            }
        } finally {
            database.close()
        }
    }
}

fun checkSchema(db: File) {
    val v = OpenBillBackup.schemaVersion(db)
    if (v > OPENBILL_DATABASE_VERSION) fail(Exit.SCHEMA, "Database schema $v is newer than this openbill ($OPENBILL_DATABASE_VERSION); update openbill")
    if (v in 1 until OPENBILL_DATABASE_VERSION) fail(Exit.SCHEMA, "Database schema $v needs migration to $OPENBILL_DATABASE_VERSION; run `openbill db migrate`")
}

class Data(val cli: CliState, val database: OpenBillDatabase, val repos: Repositories, val dataDir: File) {
    fun now(): Instant = cli.env.clock.now()

    /** `--firm id|gstin|name`, or the only firm. */
    private suspend fun pickFirm(): Firm {
        val firms = repos.firms.observeFirms().first().filter { it.deletedAt == null }
        val sel = cli.firm
        if (sel == null) {
            return when (firms.size) {
                0 -> fail(Exit.NOT_FOUND, "No firm in this database")
                1 -> firms.single()
                else -> fail(Exit.USAGE, "Several firms; choose one with --firm <id|gstin|name>")
            }
        }
        val matches = firms.filter { it.id == sel || it.gstin.equals(sel, true) || it.name.equals(sel, true) }
        return when (matches.size) {
            0 -> fail(Exit.NOT_FOUND, "No firm matches '$sel'")
            1 -> matches.single()
            else -> fail(Exit.USAGE, "Firm '$sel' is ambiguous")
        }
    }

    /** The firm, with its "managers can change settings" switch loaded as the app does when a business opens. */
    suspend fun firm(): Firm = pickFirm().also {
        app.openbill.core.domain.model.Access.loadManagersChangeSettings(repos.firms.findSettings(it.id)?.managersChangeSettings == true)
    }
}

/** The desktop app's single-instance lock (desktopApp Main.kt): the CLI honours the same file. */
object InstanceLock {
    fun file(dataDir: File) = File(dataDir, "openbill.instance.lock")

    class Held(private val channel: FileChannel, private val lock: FileLock) {
        fun release() {
            runCatching { lock.release() }
            channel.close()
        }
    }

    fun tryAcquire(dataDir: File): Held? {
        val channel = FileChannel.open(file(dataDir).toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
        val lock = try {
            channel.tryLock()
        } catch (_: OverlappingFileLockException) {
            null
        }
        if (lock == null) channel.close()
        return lock?.let { Held(channel, it) }
    }
}

/** Same rules as the desktop app (docs/07-desktop.md section 5). */
fun desktopDataDirectory(): File {
    System.getenv("OPENBILL_DATA_DIR")?.takeIf { it.isNotBlank() }?.let { return File(it) }
    val os = System.getProperty("os.name").lowercase()
    val home = System.getProperty("user.home")
    return when {
        "win" in os -> System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }?.let { File(it, "OpenBill") }
            ?: File(home, "AppData/Local/OpenBill")
        else -> File(System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.local/share", "openbill")
    }
}

fun backupExitCode(e: BackupException): Int = when (e.kind) {
    BackupFailure.INTEGRITY -> Exit.INTEGRITY
    BackupFailure.SCHEMA_TOO_NEW -> Exit.SCHEMA
    BackupFailure.INVALID -> Exit.INTEGRITY
    BackupFailure.NO_SPACE -> Exit.INTERNAL
    BackupFailure.SYNC_ACTIVE -> Exit.CONFLICT
}
