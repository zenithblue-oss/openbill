package app.openbill.server

import java.io.File
import java.time.Instant

/** `openbill-server backup ...` (docs/server-setup.md): offline admin work on the data directory; the server may keep running except for `restore`. */
internal const val BACKUP_USAGE = """       openbill-server backup now              take, verify and prune a backup now (settings: [backup] in server.toml)
       openbill-server backup list             archives in the backup folder, newest first
       openbill-server backup verify [archive] check an archive (default: the newest): checksums, databases, logs
       openbill-server backup restore <archive> [--workspace <id>] [--confirm] [--accept-lost-changes]
                                               restore the whole instance, or one workspace; the server must be stopped
       openbill-server backup export --workspace <id> --out <file.openbill.zip> [--from <archive>] [--encrypt]
                                               an OpenBill app backup of one workspace (what Restore from backup in the app takes)
       openbill-server backup gc               remove pictures no row refers to (older than backup.blob_grace_hours)"""

private class BackupArgs(args: List<String>, flags: Set<String>, valued: Set<String>) {
    val positional = ArrayList<String>()
    val flags = HashSet<String>()
    val values = HashMap<String, String>()

    init {
        var i = 0
        while (i < args.size) {
            val a = args[i]
            when {
                a in flags -> this.flags += a
                a in valued -> values[a] = args.getOrNull(++i) ?: throw IllegalArgumentException("$a needs a value\n$BACKUP_USAGE")
                a.startsWith("--") -> throw IllegalArgumentException("Unknown option $a\n$BACKUP_USAGE")
                else -> positional += a
            }
            i++
        }
    }
}

/** Runs one backup command; returns the exit code (0 done, 3 nothing changed because a confirmation or a choice is missing). */
internal fun backupCommand(config: ServerConfig, version: String, args: List<String>): Int {
    privateDir(config.dataDir)
    val backups = ServerBackups(config, version)
    val sub = args.firstOrNull() ?: throw IllegalArgumentException(BACKUP_USAGE)
    val rest = args.drop(1)
    fun <T> inst(block: (Instance) -> T): T = Instance(File(config.dataDir, "instance.sqlite")).use(block)
    when (sub) {
        "now" -> {
            BackupArgs(rest, emptySet(), emptySet())
            val info = inst { backups.create(it, null, "cli") }
            println("Backup ${info.file.name}: ${info.size} bytes, ${info.manifest?.workspaces?.size ?: 0} workspace(s), ${if (info.encrypted) "encrypted" else "not encrypted"}, verified")
            return 0
        }
        "list" -> {
            BackupArgs(rest, emptySet(), emptySet())
            val all = backups.list()
            if (all.isEmpty()) println("No backups in ${config.backupsDir}")
            all.forEach { b ->
                val m = b.manifest
                val what = m?.let { "${it.workspaces.size} workspace(s) at ${it.workspaces.joinToString { w -> "${w.id}:${w.head}" }}" } ?: "contents need the passphrase (backup verify)"
                println("${b.file.name}  ${b.size} bytes  ${Instant.ofEpochMilli(m?.createdAt ?: b.file.lastModified())}  ${if (b.encrypted) "encrypted" else "plain"}  $what")
            }
            return 0
        }
        "verify" -> {
            val a = BackupArgs(rest, emptySet(), emptySet())
            val file = a.positional.firstOrNull()?.let(backups::resolve) ?: backups.list().firstOrNull()?.file ?: throw IllegalArgumentException("No backups to verify")
            val pass = config.backupPassphrase()
            try {
                val v = backups.verify(file, pass)
                println("${file.name}: intact. ${v.manifest.workspaces.size} workspace(s), ${v.manifest.files.size} files, made ${Instant.ofEpochMilli(v.manifest.createdAt)}")
                v.warnings.forEach { println("warning: $it") }
                inst { it.audit(null, "backup.verify", file.name, "cli", if (v.warnings.isEmpty()) "ok" else v.warnings.joinToString("; ")) }
            } catch (e: IllegalStateException) {
                runCatching { inst { it.audit(null, "backup.verify.failed", file.name, "cli", e.message?.take(300)) } }
                throw e
            } finally {
                pass?.fill(' ')
            }
            return 0
        }
        "restore" -> {
            val a = BackupArgs(rest, setOf("--confirm", "--accept-lost-changes"), setOf("--workspace"))
            val file = backups.resolve(a.positional.singleOrNull() ?: throw IllegalArgumentException("Which archive?\n$BACKUP_USAGE"))
            val pass = config.backupPassphrase()
            try {
                // The instance database is not opened first: a restore replaces that very file.
                val report = backups.restore(file, pass, a.values["--workspace"], "--confirm" in a.flags, "--accept-lost-changes" in a.flags)
                report.lines.forEach(::println)
                if (report.applied) inst { it.audit(null, "backup.restore", file.name, "cli", a.values["--workspace"]?.let { w -> "workspace $w" } ?: "instance") }
                return if (report.applied) 0 else 3
            } finally {
                pass?.fill(' ')
            }
        }
        "export" -> {
            val a = BackupArgs(rest, setOf("--encrypt"), setOf("--workspace", "--out", "--from"))
            val ws = a.values["--workspace"] ?: throw IllegalArgumentException("--workspace is required\n$BACKUP_USAGE")
            val out = File(a.values["--out"] ?: throw IllegalArgumentException("--out is required\n$BACKUP_USAGE"))
            require(!out.exists()) { "$out exists; choose a new file" }
            val pass = config.backupPassphrase()
            try {
                require("--encrypt" !in a.flags || pass != null) { "--encrypt needs backup.passphrase_file (or OPENBILL_BACKUP_PASSPHRASE_FILE)" }
                val sealWith = if ("--encrypt" in a.flags) pass else null
                val from = a.values["--from"]
                val manifest = if (from != null) backups.exportFromArchive(backups.resolve(from), pass, ws, out, sealWith) else {
                    require(inst { it.workspace(ws) } != null) { "No such workspace" }
                    backups.exportWorkspace(ws, null, out, sealWith)
                }
                privateFile(out)
                inst { it.audit(null, "workspace.export", ws, "cli", "${out.length()} bytes" + if (from != null) " from $from" else "") }
                println("Wrote ${out.name}: ${manifest.firms.joinToString { it.name }}, ${manifest.recordCounts["vouchers"] ?: 0} vouchers, ${manifest.recordCounts["parties"] ?: 0} parties, ${manifest.recordCounts["items"] ?: 0} items")
                println("Restore it in the app: Settings > Backup > Restore from backup" + if (sealWith != null) " (enter the backup passphrase)" else "")
                return 0
            } finally {
                pass?.fill(' ')
            }
        }
        "gc" -> {
            BackupArgs(rest, emptySet(), emptySet())
            println("Removed ${inst { backups.sweepBlobs(it) }} unreferenced pictures")
            return 0
        }
        else -> throw IllegalArgumentException(BACKUP_USAGE)
    }
}
