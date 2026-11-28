package app.openbill.server

import app.openbill.core.sync.SyncServer
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.engine.sslConnector
import io.ktor.server.netty.Netty
import java.io.File
import java.util.Timer
import kotlin.concurrent.timerTask
import kotlin.system.exitProcess
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("openbill.server")

private const val SWEEP_MS = 24 * 60 * 60 * 1000L

val VERSION: String =ServerApp::class.java.`package`?.implementationVersion ?: "dev"

/** A started server: [port] is the bound one (useful with port 0). */
class RunningServer(
    val engine: EmbeddedServer<*, *>,
    val port: Int,
    val app: ServerApp,
    val tls: TlsMaterial?,
    private val housekeeping: Timer? = null,
    private val backupTimer: Timer? = null,
    private val dataLock: DataLock? = null,
) : AutoCloseable {
    val baseUrl get() = (if (tls != null) "https" else "http") + "://" + (if (app.config.bind == "0.0.0.0" || app.config.bind == "::") "localhost" else app.config.bind) + ":" + port

    override fun close() {
        housekeeping?.cancel()
        backupTimer?.cancel()
        engine.stop(500, 3_000)
        // A backup that is still running finishes before the databases it copies are closed.
        app.backups.quiesce()
        runBlocking { app.sync.close() }
        app.instance.close()
        dataLock?.close()
    }
}

private const val BACKUP_TICK_MS = 10 * 60 * 1000L

/** Opens the data directory (section 3 layout), prints the first-run setup token, and starts listening. */
fun startServer(config: ServerConfig): RunningServer {
    config.validate()
    privateDir(config.dataDir)
    // One server per data directory; also what an offline restore checks before it replaces files.
    val dataLock = DataLock.tryAcquire(config.dataDir) ?: throw IllegalStateException("Another OpenBill Server (or an admin restore) is using ${config.dataDir}")
    val instance = try {
        Instance(File(config.dataDir, "instance.sqlite"))
    } catch (e: Throwable) {
        dataLock.close()
        throw e
    }
    privateFile(File(config.dataDir, "instance.sqlite"))
    val tls = tlsMaterial(config)
    // Devices pin only a self-signed certificate; a CA-issued one renews every few months and is checked the normal way.
    val pin = tls?.fingerprint?.takeIf { config.tls == ServerConfig.TlsMode.SELF_SIGNED }
    val app = ServerApp(config, instance, SyncServer(File(config.dataDir, "workspaces")), VERSION, pin)
    // Housekeeping (S1c): expired tokens, pairing codes, spent-token records and old throttle rows go at start and once a day.
    fun sweep() = runCatching { instance.sweep() }.onSuccess { if (it > 0) log.info("Housekeeping removed {} expired rows", it) }.onFailure { log.warn("Housekeeping failed: {}", it.toString()) }
    sweep()
    val housekeeping = Timer("openbill-housekeeping", true).apply { schedule(timerTask { sweep() }, SWEEP_MS, SWEEP_MS) }
    // Scheduled backups (S1d): checked every ten minutes, taken when the newest archive is older than backup.interval_hours.
    app.backups.cleanScratch()
    val backupTimer = if (config.backupIntervalHours <= 0) null else Timer("openbill-backup", true).apply {
        schedule(
            timerTask { runCatching { app.backups.createIfDue(instance, app.sync) }.onFailure { log.warn("Scheduled backup failed: {}", it.toString()) } },
            60_000L, BACKUP_TICK_MS,
        )
    }
    if (config.backupIntervalHours <= 0) log.warn("Scheduled backups are off (backup.interval_hours = 0)")
    if (!config.secure && !ServerConfig.isLoopback(config.bind)) {
        log.warn("Plain HTTP on {} (allow_insecure_http): only safe behind a TLS reverse proxy on a private network", config.bind)
    }
    val engine = embeddedServer(Netty, configure = {
        if (tls == null) {
            connector {
                host = config.bind
                port = config.port
            }
        } else {
            // Copies: the engine wipes the arrays it is given.
            sslConnector(tls.keyStore, TlsMaterial.ALIAS, { tls.password.copyOf() }, { tls.password.copyOf() }) {
                host = config.bind
                port = config.port
                enabledProtocols = listOf("TLSv1.3", "TLSv1.2")
            }
        }
        requestReadTimeoutSeconds = 60
        responseWriteTimeoutSeconds = 60
    }) { openBillApi(app) }
    try {
        engine.start(wait = false)
    } catch (e: Throwable) {
        housekeeping.cancel()
        backupTimer?.cancel()
        instance.close()
        dataLock.close()
        throw e
    }
    val port = runBlocking { engine.engine.resolvedConnectors().first().port }
    val running = RunningServer(engine, port, app, tls, housekeeping, backupTimer, dataLock)
    log.info("OpenBill Server {} on {} (data in {})", VERSION, running.baseUrl, config.dataDir)
    tls?.let { log.info("TLS certificate SHA-256 fingerprint: {}", it.fingerprint) }
    if (!instance.hasUsers()) {
        val token = instance.newSetupToken()
        // Printed once, on purpose: the operator needs it to create the first admin. It stops working once an admin exists.
        log.warn(
            "No admin yet. Create one within this run:\n  curl{} -X POST {}/api/v1/setup -H 'Content-Type: application/json' " +
                "-d '{\"setupToken\":\"{}\",\"username\":\"admin\",\"password\":\"<at least {} characters>\"}'\n  or: openbill-server admin create <username>",
            if (tls != null && config.tls == ServerConfig.TlsMode.SELF_SIGNED) " -k" else "", running.baseUrl, token, Passwords.MIN_LENGTH,
        )
    }
    return running
}

fun main(args: Array<String>) {
    try {
        exitProcess(run(args.toList()))
    } catch (e: IllegalArgumentException) {
        System.err.println("openbill-server: ${e.message}")
        exitProcess(2)
    } catch (e: IllegalStateException) {
        System.err.println("openbill-server: ${e.message}")
        exitProcess(1)
    }
}

private fun tlsMaterial(config: ServerConfig): TlsMaterial? = when (config.tls) {
    ServerConfig.TlsMode.OFF -> null
    ServerConfig.TlsMode.FILES -> TlsMaterial.fromPem(config.certFile!!, config.keyFile!!)
    ServerConfig.TlsMode.SELF_SIGNED -> TlsMaterial.selfSigned(File(config.dataDir, "keys"), config.tlsHosts)
}

private const val USAGE = """Usage: openbill-server [serve]                 run the server (settings: OPENBILL_DATA_DIR, <data-dir>/server.toml)
       openbill-server admin create <username> create an admin (password from OPENBILL_ADMIN_PASSWORD or typed twice)
       openbill-server workspace create <name> --user <owner>   a workspace owned by that account (prints its id)
       openbill-server workspace list
       openbill-server pair create --workspace <id> [--url <server url>] [--series <A>] [--user <owner>]
                                               a one-time pairing code (10 minutes) and its openbill://pair link
       openbill-server device list [--workspace <id>]
       openbill-server device revoke <device id> [--workspace <id>]
       openbill-server token revoke <username>  end every session and device token of an account
       openbill-server audit verify            check the server audit log's hash chain
$BACKUP_USAGE
       openbill-server version"""

private fun run(args: List<String>): Int = when (args.firstOrNull()) {
    "pair", "device", "token", "workspace" -> withInstance { instance -> adminCommand(instance, args) }
    "backup" -> backupCommand(ServerConfig.load(), VERSION, args.drop(1))
    else -> runBasic(args)
}

/** `--name value` options after the first [positional] words; an unknown or valueless option is an error. */
private fun options(args: List<String>, positional: Int, allowed: Set<String>): Map<String, String> {
    val rest = args.drop(positional)
    require(rest.size % 2 == 0 && rest.chunked(2).all { it[0] in allowed }) { "Options: ${allowed.joinToString(" ")}\n$USAGE" }
    return rest.chunked(2).associate { it[0] to it[1] }
}

private fun adminCommand(instance: Instance, args: List<String>): Int {
    val config = ServerConfig.load()
    return when (args.take(2)) {
        listOf("pair", "create") -> {
            val o = options(args, 2, setOf("--workspace", "--url", "--series", "--user"))
            val ws = instance.workspace(o["--workspace"] ?: throw IllegalArgumentException("--workspace is required")) ?: throw IllegalArgumentException("No such workspace")
            val owner = o["--user"]?.let { name -> instance.findUser(name)?.first ?: throw IllegalArgumentException("No user $name") }
                ?: instance.findUserById(ws.createdBy) ?: throw IllegalStateException("The workspace owner's account is disabled; pass --user")
            require(instance.isMember(ws.id, owner)) { "${owner.username} is not a member of the workspace" }
            val (code, expires) = instance.createPairing(ws.id, owner, o["--series"]?.uppercase())
            instance.audit(null, "pairing.create", ws.id, "cli")
            val url = o["--url"] ?: config.publicUrl ?: defaultUrl(config)
            val fingerprint = tlsMaterial(config)?.fingerprint?.takeIf { config.tls == ServerConfig.TlsMode.SELF_SIGNED }
            println("Pairing code for ${ws.name}: $code (one use, until ${java.time.Instant.ofEpochMilli(expires)})")
            println("Server: $url")
            fingerprint?.let { println("Certificate SHA-256: $it") }
            println("Link: ${app.openbill.core.sync.PairingLink(url, code, ws.id, fingerprint).toLink()}")
            0
        }
        listOf("workspace", "create") -> {
            val name = args.getOrNull(2) ?: throw IllegalArgumentException(USAGE)
            val o = options(args, 3, setOf("--user"))
            val owner = instance.findUser(o["--user"] ?: throw IllegalArgumentException("--user is required"))?.first ?: throw IllegalArgumentException("No such user")
            val ws = instance.createWorkspace(name, owner)
            instance.audit(null, "workspace.create", ws.id, "cli")
            println("Workspace ${ws.name}: ${ws.id}")
            0
        }
        listOf("workspace", "list") -> {
            instance.allWorkspaces().forEach { println("${it.id}  ${it.name}") }
            0
        }
        listOf("device", "list") -> {
            val o = options(args, 2, setOf("--workspace"))
            val devices = instance.devices(o["--workspace"])
            if (devices.isEmpty()) println("No devices")
            devices.forEach { d ->
                val state = d.revokedAt?.let { "revoked ${java.time.Instant.ofEpochMilli(it)}" } ?: "active, last seen ${java.time.Instant.ofEpochMilli(d.lastSeenAt)}"
                println("${d.id}  ${d.workspaceId}  series ${d.series}  ${d.name} (${d.platform})  $state")
            }
            0
        }
        listOf("device", "revoke") -> {
            val id = args.getOrNull(2) ?: throw IllegalArgumentException(USAGE)
            val o = options(args, 3, setOf("--workspace"))
            val matches = instance.devices(o["--workspace"]).filter { it.id == id }
            require(matches.isNotEmpty()) { "No device $id" }
            matches.forEach { d ->
                if (instance.revokeDevice(d.workspaceId, d.id)) instance.audit(null, "device.revoke", "${d.workspaceId}/${d.id}", "cli")
                println("Device ${d.name} (${d.id}) revoked in ${d.workspaceId}")
            }
            0
        }
        listOf("token", "revoke") -> {
            val name = args.getOrNull(2)?.takeIf { args.size == 3 } ?: throw IllegalArgumentException(USAGE)
            val n = instance.revokeTokens(name)
            instance.audit(null, "token.revoke", name, "cli", "$n tokens")
            println("Ended $n tokens of $name; its devices must be paired again")
            0
        }
        else -> 2.also { System.err.println(USAGE) }
    }
}

/** This machine's first LAN address, for a pairing link when no public_url is set. */
private fun defaultUrl(config: ServerConfig): String {
    val host = runCatching {
        java.net.NetworkInterface.networkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }.firstOrNull { it is java.net.Inet4Address && !it.isLinkLocalAddress }?.hostAddress
    }.getOrNull() ?: "localhost"
    return (if (config.secure) "https" else "http") + "://" + (if (config.bind == "0.0.0.0" || config.bind == "::") host else config.bind) + ":" + config.port
}

private fun runBasic(args: List<String>): Int = when (args) {
    emptyList<String>(), listOf("serve") -> {
        val server = startServer(ServerConfig.load())
        Runtime.getRuntime().addShutdownHook(Thread { log.info("Stopping"); server.close() })
        Thread.currentThread().join()
        0
    }
    listOf("version"), listOf("--version") -> 0.also { println("openbill-server $VERSION") }
    listOf("audit", "verify") -> withInstance { instance ->
        val broken = instance.verifyAudit()
        if (broken == null) 0.also { println("Audit log intact") } else 1.also { println("Audit log broken at row $broken") }
    }
    else -> if (args.size == 3 && args[0] == "admin" && args[1] == "create") {
        withInstance { instance ->
            val password = System.getenv("OPENBILL_ADMIN_PASSWORD") ?: readPassword()
            Passwords.requireStrong(password)
            val user = instance.createUser(args[2], Passwords.hash(password), admin = true)
            instance.audit(null, "admin.create", user.username, "cli")
            println("Admin ${user.username} created")
            0
        }
    } else {
        2.also { System.err.println(USAGE) }
    }
}

/** Offline admin work on the data directory (the server may be stopped or running; SQLite locks keep it safe). */
private fun withInstance(block: (Instance) -> Int): Int {
    val config = ServerConfig.load()
    privateDir(config.dataDir)
    return Instance(File(config.dataDir, "instance.sqlite")).use(block)
}

private fun readPassword(): String {
    val console = System.console() ?: throw IllegalArgumentException("No console: set OPENBILL_ADMIN_PASSWORD")
    val first = String(console.readPassword("Password: "))
    val second = String(console.readPassword("Again: "))
    require(first == second) { "The passwords differ" }
    return first
}
