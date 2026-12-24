package app.openbill.server

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.security.KeyStore
import java.util.Base64
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class ServerTest {
    private val root: File = Files.createTempDirectory("openbill-server").toFile()
    private val started = mutableListOf<RunningServer>()

    @AfterTest
    fun tearDown() {
        started.forEach { runCatching { it.close() } }
        root.deleteRecursively()
    }

    private fun start(config: ServerConfig = ServerConfig(File(root, "data"), port = 0)) = startServer(config).also { started += it }

    private class Reply(val status: Int, val body: String, val headers: Map<String, List<String>>) {
        val json: JsonObject get() = Json.parseToJsonElement(body).jsonObject
        fun str(key: String) = json.getValue(key).jsonPrimitive.content
    }

    private val http = HttpClient.newHttpClient()

    private fun call(s: RunningServer, method: String, path: String, body: String? = null, token: String? = null, client: HttpClient = http): Reply {
        val b = HttpRequest.newBuilder(URI(s.baseUrl + path)).method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody())
        if (body != null) b.header("Content-Type", "application/json")
        token?.let { b.header("Authorization", "Bearer $it") }
        val r = client.send(b.build(), HttpResponse.BodyHandlers.ofString())
        return Reply(r.statusCode(), r.body(), r.headers().map())
    }

    private fun setupAdmin(s: RunningServer, password: String = "correct horse battery"): String {
        val token = s.app.instance.newSetupToken()
        assertEquals(201, call(s, "POST", "/api/v1/setup", """{"setupToken":"$token","username":"owner","password":"$password"}""").status)
        return password
    }

    private fun login(s: RunningServer, user: String = "owner", password: String = "correct horse battery") =
        call(s, "POST", "/api/v1/auth/login", """{"username":"$user","password":"$password"}""")

    @Test
    fun tomlEnvironmentAndInsecureHttpRules() {
        val parsed = Toml.parse(
            """
            # comment
            [server]
            bind = "0.0.0.0" # LAN
            port = 9000
            allow_insecure_http = true
            [tls]
            hosts = "a.local, \"q\""
            """.trimIndent(),
        )
        assertEquals(mapOf("server.bind" to "0.0.0.0", "server.port" to "9000", "server.allow_insecure_http" to "true", "tls.hosts" to "a.local, \"q\""), parsed)
        assertFailsWith<IllegalArgumentException> { Toml.parse("port = [1]") }
        assertFailsWith<IllegalArgumentException> { Toml.parse("a = 1\na = 2") }

        val dir = File(root, "cfg").apply { mkdirs() }
        File(dir, "server.toml").writeText("[server]\nbind = \"0.0.0.0\"\nport = 9000\n")
        val env = mapOf("OPENBILL_DATA_DIR" to dir.path, "OPENBILL_SERVER_PORT" to "9100", "OPENBILL_TLS_MODE" to "self_signed")
        val config = ServerConfig.load(env)
        assertEquals(9100, config.port, "environment wins over the file")
        assertEquals(ServerConfig.TlsMode.SELF_SIGNED, config.tls)
        config.validate()

        // Devices send 500 changes at a time: a lower limit from an older setup is raised, not obeyed.
        assertEquals(500, ServerConfig.load(env + ("OPENBILL_LIMITS_MAX_PUSH_OPS" to "100")).maxPushOps)
        assertEquals(2000, ServerConfig.load(env + ("OPENBILL_LIMITS_MAX_PUSH_OPS" to "2000")).maxPushOps)
        assertFailsWith<IllegalArgumentException> { config.copy(maxPushOps = 499).validate() }

        val plain = ServerConfig.load(env - "OPENBILL_TLS_MODE")
        assertTrue(assertFailsWith<IllegalArgumentException> { plain.validate() }.message!!.contains("Refusing plain HTTP"))
        plain.copy(allowInsecureHttp = true).validate()
        plain.copy(bind = "127.0.0.1").validate()
        File(dir, "server.toml").writeText("[server]\nbindd = \"x\"\n")
        assertFailsWith<IllegalArgumentException> { ServerConfig.load(env) }
    }

    @Test
    fun backupSettingsComeFromTomlAndEnvironmentAndAreChecked() {
        val dir = File(root, "cfgb").apply { mkdirs() }
        File(dir, "server.toml").writeText("[backup]\ninterval_hours = 6\nkeep = 3\ndir = \"/mnt/backups\"\npassphrase_file = \"/nonexistent/pass\"\nblob_grace_hours = 48\n")
        val c = ServerConfig.load(mapOf("OPENBILL_DATA_DIR" to dir.path, "OPENBILL_BACKUP_KEEP" to "5"))
        assertEquals(6, c.backupIntervalHours)
        assertEquals(5, c.backupKeep, "environment wins over the file")
        assertEquals(48, c.blobGraceHours)
        assertEquals(File("/mnt/backups"), c.backupsDir)
        assertEquals(File(dir, "backups"), ServerConfig(dir).backupsDir, "default: inside the data directory")
        // A passphrase file that is missing or too short fails when the server starts, not at the first backup.
        assertTrue(assertFailsWith<IllegalArgumentException> { c.validate() }.message!!.contains("passphrase_file"))
        val short = File(root, "short.txt").apply { writeText("abc\n") }
        assertFailsWith<IllegalArgumentException> { c.copy(backupPassphraseFile = short).validate() }
        val good = File(root, "good.txt").apply { writeText("a long enough passphrase\n") }
        c.copy(backupPassphraseFile = good).validate()
        assertFailsWith<IllegalArgumentException> { c.copy(backupPassphraseFile = good, backupKeep = 0).validate() }
        assertFailsWith<IllegalArgumentException> { ServerConfig.load(mapOf("OPENBILL_DATA_DIR" to dir.path, "OPENBILL_BACKUP_KEEP" to "many")) }
    }

    @Test
    fun aSecondServerOnTheSameDataDirectoryIsRefused() {
        val first = start()
        val e = assertFailsWith<IllegalStateException> { startServer(ServerConfig(File(root, "data"), port = 0)) }
        assertTrue(e.message!!.contains("is using"), e.message)
        first.close()
        start().close() // free again once the first one stopped
    }

    @Test
    fun passwordsAndThrottle() {
        val hash = Passwords.hash("correct horse battery")
        assertTrue(Passwords.verify("correct horse battery", hash))
        assertFalse(Passwords.verify("correct horse batterz", hash))
        assertFalse(Passwords.verify("x", "garbage"))
        assertFailsWith<IllegalArgumentException> { Passwords.requireStrong("short") }
        var now = 1_000_000L
        val file = File(root, "throttle.sqlite")
        var instance = Instance(file) { now }
        var limiter = LoginLimiter(instance, 5)
        repeat(4) { limiter.failed("ip:1.2.3.4") }
        assertEquals(0, limiter.blockedFor("ip:1.2.3.4"))
        limiter.failed("ip:1.2.3.4")
        assertEquals(60, limiter.blockedFor("ip:1.2.3.4"))

        // A restart does not clear it (section 11).
        instance.close()
        instance = Instance(file) { now }
        limiter = LoginLimiter(instance, 5)
        assertEquals(60, limiter.blockedFor("ip:1.2.3.4"), "survives a restart")
        now += 61_000
        assertEquals(0, limiter.blockedFor("ip:1.2.3.4"))
        repeat(5) { limiter.failed("ip:1.2.3.4") }
        assertEquals(120, limiter.blockedFor("ip:1.2.3.4"), "address lockouts double")
        limiter.succeeded("ip:1.2.3.4")
        assertEquals(0, limiter.blockedFor("ip:1.2.3.4"))

        // An account waits at most two minutes however often it is attacked: no lasting denial of service.
        repeat(12) {
            repeat(5) { limiter.failed("user:owner") }
            now += limiter.blockedFor("user:owner") * 1000 + 1
        }
        repeat(5) { limiter.failed("user:owner") }
        assertEquals(120, limiter.blockedFor("user:owner"))
        instance.close()
    }

    private data class Paired(val access: String, val workspace: String, val owner: String)

    /** Admin signed in with a password, owning a workspace. */
    private fun adminWithWorkspace(s: RunningServer): Paired {
        setupAdmin(s)
        val access = login(s).str("accessToken")
        val ws = call(s, "POST", "/api/v1/workspaces", """{"name":"Sharma Traders"}""", access).str("id")
        return Paired(access, ws, access)
    }

    private fun invite(s: RunningServer, p: Paired, token: String = p.owner, series: String? = null): Reply =
        call(s, "POST", "/api/v1/workspaces/${p.workspace}/pairing-invitations", series?.let { """{"series":"$it"}""" } ?: "{}", token)

    private fun redeem(s: RunningServer, code: String, deviceId: String, name: String = "Counter tablet") =
        call(s, "POST", "/api/v1/pairing/redeem", """{"code":"$code","deviceId":"$deviceId","name":"$name","platform":"android"}""")

    @Test
    fun pairingRotationRevocationAndDuplicateDevices() {
        val s = start(ServerConfig(File(root, "data"), port = 0, loginAttemptsPerMinute = 100))
        val p = adminWithWorkspace(s)
        val inv = invite(s, p)
        assertEquals(201, inv.status)
        val code = inv.str("code")
        assertTrue(Regex("[0-9A-Z]{4}-[0-9A-Z]{4}-[0-9A-Z]{4}").matches(code))
        assertEquals(p.workspace, inv.str("workspaceId"))

        // Typing slips are forgiven; a wrong code is refused.
        assertEquals(403, redeem(s, "AAAA-AAAA-AAAA", "deviceaaaa1111").status)
        val device = redeem(s, code.lowercase().replace("-", " "), "deviceaaaa1111")
        assertEquals(201, device.status, device.body)
        assertEquals("A", device.str("series"))
        assertEquals("Sharma Traders", device.str("workspaceName"))
        assertEquals("false", device.str("seeded"))
        assertEquals(403, redeem(s, code, "devicebbbb2222").status, "a code works once")

        // The device's token reaches its workspace only and cannot make new ones.
        val refresh0 = device.str("refreshToken")
        val access0 = device.str("accessToken")
        assertEquals(200, call(s, "GET", "/api/v1/workspaces/${p.workspace}/devices", token = access0).status)
        assertEquals(403, call(s, "POST", "/api/v1/workspaces", """{"name":"Other"}""", access0).status)
        val other = call(s, "POST", "/api/v1/workspaces", """{"name":"Second"}""", p.access).str("id")
        assertEquals(404, call(s, "GET", "/api/v1/workspaces/$other/devices", token = access0).status)
        assertEquals(listOf(p.workspace), call(s, "GET", "/api/v1/workspaces", token = access0).json.getValue("workspaces").jsonArray.map { it.jsonObject.getValue("id").jsonPrimitive.content })

        // The paired device may itself add another one; a second install gets the next series.
        val second = redeem(s, invite(s, p, access0).str("code"), "devicebbbb2222", "Phone")
        assertEquals("B", second.str("series"))
        // A device id already active here is refused (copied data folder, docs 6.2.2 e), and the code is kept for the right device.
        val dupCode = invite(s, p).str("code")
        val dup = redeem(s, dupCode, "deviceaaaa1111")
        assertEquals(409, dup.status)
        assertEquals("device_exists", dup.str("code"))
        assertEquals(201, redeem(s, dupCode, "devicecccc3333", "Laptop").status)
        // A chosen series must be free.
        assertEquals(400, invite(s, p, series = "A").status)
        assertEquals(201, invite(s, p, series = "Q").status)

        // Rotation: each renewal returns a new refresh token; the old one still renews once when the answer was lost.
        val r1 = call(s, "POST", "/api/v1/auth/token", """{"refreshToken":"$refresh0"}""")
        assertEquals(200, r1.status)
        val refresh1 = r1.str("refreshToken")
        assertTrue(refresh1 != refresh0 && refresh1.startsWith("obrt_"))
        assertEquals(200, call(s, "GET", "/api/v1/workspaces/${p.workspace}/devices", token = r1.str("accessToken")).status)
        val r2 = call(s, "POST", "/api/v1/auth/token", """{"refreshToken":"$refresh1"}""")
        assertEquals(200, r2.status)
        val lost = call(s, "POST", "/api/v1/auth/token", """{"refreshToken":"$refresh1"}""")
        assertEquals(200, lost.status, "lost response: the replaced token renews once more")
        assertEquals(401, call(s, "POST", "/api/v1/auth/token", """{"refreshToken":"${r2.str("refreshToken")}"}""").status, "its unused successor is dropped")
        val refresh2 = lost.str("refreshToken")
        assertEquals(401, call(s, "POST", "/api/v1/auth/token", """{"refreshToken":"obrt_nonsense"}""").status)

        // Only the owner lists and removes other devices; the owner revokes at once, tokens included.
        val list = call(s, "GET", "/api/v1/workspaces/${p.workspace}/devices", token = p.access).json.getValue("devices").jsonArray
        assertEquals(listOf("A", "B", "C"), list.map { it.jsonObject.getValue("series").jsonPrimitive.content })
        val live = call(s, "POST", "/api/v1/auth/token", """{"refreshToken":"$refresh2"}""")
        assertEquals(204, call(s, "DELETE", "/api/v1/workspaces/${p.workspace}/devices/deviceaaaa1111", token = p.access).status)
        assertEquals(401, call(s, "GET", "/api/v1/workspaces/${p.workspace}/devices", token = live.str("accessToken")).status, "access token dies with the device")
        val gone = call(s, "POST", "/api/v1/auth/token", """{"refreshToken":"${live.str("refreshToken")}"}""")
        assertEquals(401, gone.status)
        assertEquals("device_revoked", gone.str("code"), "the device is told why")
        val after = call(s, "GET", "/api/v1/workspaces/${p.workspace}/devices", token = p.access).json.getValue("devices").jsonArray
        assertNotNull(after.first { it.jsonObject.getValue("id").jsonPrimitive.content == "deviceaaaa1111" }.jsonObject["revokedAt"])

        // Re-pairing the same install keeps its series; the revoked token stays dead.
        val back = redeem(s, invite(s, p).str("code"), "deviceaaaa1111")
        assertEquals(201, back.status)
        assertEquals("A", back.str("series"))
        assertEquals(401, call(s, "POST", "/api/v1/auth/token", """{"refreshToken":"${live.str("refreshToken")}"}""").status)

        // Devices belong to the owner's account, so any of them may remove another (the app shows the list to owners only) or unpair itself.
        assertEquals(204, call(s, "DELETE", "/api/v1/workspaces/${p.workspace}/devices/devicebbbb2222", token = back.str("accessToken")).status)
        assertEquals(404, call(s, "DELETE", "/api/v1/workspaces/${p.workspace}/devices/nosuchdevice", token = back.str("accessToken")).status)
        assertEquals(204, call(s, "DELETE", "/api/v1/workspaces/${p.workspace}/devices/deviceaaaa1111", token = back.str("accessToken")).status)

        val actions = s.app.instance.auditTail(60).map { it[2] }
        assertTrue(listOf("pairing.create", "device.pair", "pairing.failed", "device.revoke").all { it in actions }, actions.toString())
        assertNull(s.app.instance.verifyAudit())
    }

    @Test
    fun pairingCodesExpireAndAreStoredHashed() {
        var now = 5_000_000L
        val instance = Instance(File(root, "inst.sqlite")) { now }
        val admin = instance.createUser("owner", Passwords.hash("correct horse battery"), admin = true)
        val ws = instance.createWorkspace("W", admin)
        val (code, expires) = instance.createPairing(ws.id, admin, null)
        assertEquals(now + 600_000, expires)
        assertFalse(File(root, "inst.sqlite").readBytes().decodeToString().contains(code.replace("-", "")), "the code is never stored in clear")
        now += 601_000
        assertNull(instance.redeem(code, "deviceexpire11", "x", "linux", 15, 90), "expired")
        val (fresh, _) = instance.createPairing(ws.id, admin, null)
        assertNotNull(instance.redeem(fresh, "deviceexpire11", "x", "linux", 15, 90))
        // Ending an account's tokens leaves its devices without a session.
        val deviceRefresh = instance.redeem(instance.createPairing(ws.id, admin, null).first, "deviceexpire22", "y", "linux", 15, 90)!!.refresh
        assertTrue(instance.revokeTokens("owner") >= 1)
        assertEquals(Instance.Renewal.Invalid, instance.renew(deviceRefresh, 15, 90))
        instance.close()
    }

    @Test
    fun repeatedBadPairingCodesAreThrottledPerAddress() {
        val s = start()
        val p = adminWithWorkspace(s)
        repeat(5) { assertEquals(403, redeem(s, "ZZZZ-ZZZZ-ZZ$it", "devicethrottle1").status) }
        val blocked = redeem(s, invite(s, p).str("code"), "devicethrottle1")
        assertEquals(429, blocked.status, "the address waits, even with a good code")
    }

    @Test
    fun setupLoginTokensWorkspacesAndAudit() {
        val s = start()
        assertEquals("ok", call(s, "GET", "/healthz").body)
        assertEquals(200, call(s, "GET", "/readyz").status)
        assertEquals("true", call(s, "GET", "/api/v1/version").str("setupRequired"))
        val noCors = call(s, "GET", "/api/v1/version").headers.keys.none { it.lowercase().startsWith("access-control") }
        assertTrue(noCors, "no CORS headers")

        assertEquals(403, call(s, "POST", "/api/v1/setup", """{"setupToken":"obst_wrong","username":"owner","password":"correct horse battery"}""").status)
        val token = s.app.instance.newSetupToken()
        assertEquals(400, call(s, "POST", "/api/v1/setup", """{"setupToken":"$token","username":"owner","password":"short"}""").status)
        assertEquals(201, call(s, "POST", "/api/v1/setup", """{"setupToken":"$token","username":"owner","password":"correct horse battery"}""").status)
        assertEquals(403, call(s, "POST", "/api/v1/setup", """{"setupToken":"$token","username":"second","password":"correct horse battery"}""").status, "single use")

        assertEquals(401, call(s, "GET", "/api/v1/me").status, "deny by default")
        assertEquals(401, login(s, password = "wrong password!").status)
        val ok = login(s)
        assertEquals(200, ok.status)
        val access = ok.str("accessToken")
        val refresh = ok.str("refreshToken")
        assertTrue(access.startsWith("obat_") && refresh.startsWith("obrt_"))
        assertEquals("owner", call(s, "GET", "/api/v1/me", token = access).str("username"))
        assertEquals(401, call(s, "GET", "/api/v1/me", token = access + "x").status)

        // Tokens are stored only as hashes.
        val db = File(s.app.config.dataDir, "instance.sqlite")
        val stored = BundledSQLiteDriver().open(db.path).let { c ->
            try {
                c.prepare("SELECT hash FROM tokens").use { st -> buildList { while (st.step()) add(st.getText(0)) } }
            } finally {
                c.close()
            }
        }
        assertTrue(stored.isNotEmpty() && stored.none { it == access || it == refresh } && Tokens.hash(access) in stored)
        assertFalse(db.readBytes().decodeToString().contains(access.removePrefix("obat_")), "raw token never on disk")

        val renewed = call(s, "POST", "/api/v1/auth/token", """{"refreshToken":"$refresh"}""").str("accessToken")
        assertEquals(200, call(s, "GET", "/api/v1/me", token = renewed).status)

        val ws = call(s, "POST", "/api/v1/workspaces", """{"name":"Sharma Traders"}""", access)
        assertEquals(201, ws.status)
        val wsId = ws.str("id")
        assertEquals(listOf(wsId), call(s, "GET", "/api/v1/workspaces", token = access).json.getValue("workspaces").jsonArray.map { it.jsonObject.getValue("id").jsonPrimitive.content })

        // Another account sees neither the workspace nor may create one.
        s.app.instance.createUser("clerk", Passwords.hash("clerk password 1"), admin = false)
        val clerk = login(s, "clerk", "clerk password 1").str("accessToken")
        assertEquals(403, call(s, "POST", "/api/v1/workspaces", """{"name":"X"}""", clerk).status)
        assertEquals(404, call(s, "GET", "/api/v1/sync/workspaces/$wsId/ops?after=0", token = clerk).status)
        assertEquals(404, call(s, "GET", "/api/v1/sync/workspaces/..%2F..%2Fetc/ops?after=0", token = access).status)

        // Sync routes before seeding, snapshot placeholder, bad seed.
        assertEquals(409, call(s, "GET", "/api/v1/sync/workspaces/$wsId/ops?after=0", token = access).status)
        assertEquals(400, call(s, "POST", "/api/v1/sync/workspaces/$wsId/seed", "not a database", access).status)
        assertFalse(s.app.sync.exists(wsId))

        // Sign-out ends the session: access and refresh.
        assertEquals(204, call(s, "POST", "/api/v1/auth/logout", token = access).status)
        assertEquals(401, call(s, "GET", "/api/v1/me", token = access).status)
        assertEquals(401, call(s, "GET", "/api/v1/me", token = renewed).status)
        assertEquals(401, call(s, "POST", "/api/v1/auth/token", """{"refreshToken":"$refresh"}""").status)

        // Admin actions are audited in an intact hash chain; an edit breaks it.
        val actions = s.app.instance.auditTail(20).map { it[2] }
        assertTrue(listOf("admin.setup", "login.failed", "login", "workspace.create", "logout").all { it in actions }, actions.toString())
        assertNull(s.app.instance.verifyAudit())
        BundledSQLiteDriver().open(db.path).let { c ->
            try {
                c.execSQL("UPDATE audit SET target = 'someone else' WHERE action = 'workspace.create'")
            } finally {
                c.close()
            }
        }
        assertNotNull(s.app.instance.verifyAudit())
    }

    @Test
    fun loginIsThrottledPerAccount() {
        val s = start()
        setupAdmin(s)
        repeat(5) { assertEquals(401, login(s, password = "wrong password $it").status) }
        val blocked = login(s)
        assertEquals(429, blocked.status, "even the right password waits out the lockout")
        assertEquals("too_many_attempts", blocked.str("code"))
        assertTrue(blocked.headers.keys.any { it.equals("retry-after", true) })
    }

    @Test
    fun oversizedRequestsAreRefused() {
        val s = start(ServerConfig(File(root, "data"), port = 0, maxRequestBytes = 1L shl 20, maxSeedBytes = 1L shl 20))
        setupAdmin(s)
        val access = login(s).str("accessToken")
        val wsId = call(s, "POST", "/api/v1/workspaces", """{"name":"W"}""", access).str("id")
        val big = "x".repeat((1 shl 20) + 10)
        assertEquals(413, call(s, "POST", "/api/v1/sync/workspaces/$wsId/seed", big, access).status)
        assertEquals(413, call(s, "POST", "/api/v1/auth/login", "{\"username\":\"${"a".repeat(70_000)}\"}").status)
    }

    @Test
    fun selfSignedTlsIsStableAndPemFilesWork() {
        val data = File(root, "tls")
        val first = start(ServerConfig(data, port = 0, tls = ServerConfig.TlsMode.SELF_SIGNED))
        val fingerprint = first.tls!!.fingerprint
        val trusting = clientTrusting(first.tls!!)
        assertEquals("ok", call(first, "GET", "/healthz", client = trusting).body)
        assertFailsWith<javax.net.ssl.SSLHandshakeException> { call(first, "GET", "/healthz") }
        first.close()
        started.remove(first)
        val again = start(ServerConfig(data, port = 0, tls = ServerConfig.TlsMode.SELF_SIGNED))
        assertEquals(fingerprint, again.tls!!.fingerprint, "same certificate after a restart: pinning keeps working")
        assertEquals("rwx------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(File(data, "keys").toPath())))
        assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(File(data, "keys/self-signed.p12").toPath())))

        // The same key and certificate as PEM files ("files" mode, as from Let's Encrypt).
        val material = again.tls!!
        val certPem = File(root, "cert.pem").apply {
            writeText("-----BEGIN CERTIFICATE-----\n" + Base64.getMimeEncoder().encodeToString(material.certificate.encoded) + "\n-----END CERTIFICATE-----\n")
        }
        val key = material.keyStore.getKey(TlsMaterial.ALIAS, material.password)
        val keyPem = File(root, "key.pem").apply {
            writeText("-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder().encodeToString(key.encoded) + "\n-----END PRIVATE KEY-----\n")
        }
        val fromFiles = start(ServerConfig(File(root, "files"), port = 0, tls = ServerConfig.TlsMode.FILES, certFile = certPem, keyFile = keyPem))
        assertEquals(fingerprint, fromFiles.tls!!.fingerprint)
        assertEquals("ok", call(fromFiles, "GET", "/healthz", client = trusting).body)
    }

    @Test
    fun replayedRefreshTokenSignsTheDeviceOutAndIsAudited() {
        val s = start(ServerConfig(File(root, "data"), port = 0, loginAttemptsPerMinute = 100))
        val p = adminWithWorkspace(s)
        val device = redeem(s, invite(s, p).str("code"), "devicereuse0001")
        val other = redeem(s, invite(s, p).str("code"), "devicereuse0002", "Phone")
        val t0 = device.str("refreshToken")
        val t1 = call(s, "POST", "/api/v1/auth/token", """{"refreshToken":"$t0"}""").str("refreshToken")
        // A lost answer is not an attack: the replaced token still works once while its successor is unused.
        val retry = call(s, "POST", "/api/v1/auth/token", """{"refreshToken":"$t0"}""")
        assertEquals(200, retry.status)
        val t2 = retry.str("refreshToken")
        val t3 = call(s, "POST", "/api/v1/auth/token", """{"refreshToken":"$t2"}""")
        assertEquals(200, t3.status)

        // t0 is two renewals old now: showing it again means someone copied it.
        val replay = call(s, "POST", "/api/v1/auth/token", """{"refreshToken":"$t0"}""")
        assertEquals(401, replay.status)
        assertEquals("token_reused", replay.str("code"))
        val devices = call(s, "GET", "/api/v1/workspaces/${p.workspace}/devices", token = p.access).json.getValue("devices").jsonArray.associateBy { it.jsonObject.getValue("id").jsonPrimitive.content }
        assertNotNull(devices.getValue("devicereuse0001").jsonObject["revokedAt"], "the device is signed out")
        assertNull(devices.getValue("devicereuse0002").jsonObject["revokedAt"], "other devices are not touched")
        assertEquals(200, call(s, "POST", "/api/v1/auth/token", """{"refreshToken":"${other.str("refreshToken")}"}""").status)

        // The real device is told why when it comes back with its current token; so is the access token's end.
        val owner = call(s, "POST", "/api/v1/auth/token", """{"refreshToken":"${t3.str("refreshToken")}"}""")
        assertEquals(401, owner.status)
        assertEquals("token_reused", owner.str("code"))
        assertEquals(401, call(s, "GET", "/api/v1/workspaces/${p.workspace}/devices", token = t3.str("accessToken")).status)
        assertEquals(401, call(s, "POST", "/api/v1/auth/token", """{"refreshToken":"$t1"}""").status)

        val audit = s.app.instance.auditTail(10).firstOrNull { it[2] == "token.reuse" }
        assertNotNull(audit, "an audit entry names the device")
        assertEquals("${p.workspace}/devicereuse0001", audit[3])
        assertNull(s.app.instance.verifyAudit())

        // Pairing again re-admits the install with a clean slate.
        val back = redeem(s, invite(s, p).str("code"), "devicereuse0001")
        assertEquals(201, back.status)
        assertEquals(200, call(s, "POST", "/api/v1/auth/token", """{"refreshToken":"${back.str("refreshToken")}"}""").status)
        assertEquals(401, call(s, "POST", "/api/v1/auth/token", """{"refreshToken":"$t0"}""").status)
    }

    @Test
    fun housekeepingRemovesOnlyExpiredRowsAtStartAndOnDemand() {
        var now = 10_000_000_000L
        val file = File(root, "sweep.sqlite")
        val instance = Instance(file) { now }
        val user = instance.createUser("sweeper", Passwords.hash("correct horse battery"), admin = true)
        val ws = instance.createWorkspace("W", user)
        val (access, refresh) = instance.signIn(user, 15, 90)
        instance.createPairing(ws.id, user, null, minutes = 10)
        val limiter = LoginLimiter(instance, 5)
        repeat(5) { limiter.failed("ip:9.9.9.9") }
        assertEquals(0, instance.sweep(), "nothing has expired yet")
        val before = instance.counts()
        assertTrue(before.getValue("tokens") >= 2 && before.getValue("pairings") == 1L && before.getValue("throttle") == 1L, before.toString())

        now += 20 * 60_000L // pairing code and access token are over; the throttle row too is only swept after a quiet day
        assertEquals(2, instance.sweep())
        assertNull(instance.userForAccess(access), "the expired access token is gone")
        assertEquals(1L, instance.counts().getValue("throttle"))
        now += 2 * 86_400_000L
        assertEquals(1, instance.sweep(), "a throttle row quiet for a day starts over")
        assertEquals(0L, instance.counts().getValue("throttle"))
        assertTrue(instance.workspace(ws.id) != null && instance.findUser("sweeper") != null, "accounts and workspaces are never swept")
        now += 100 * 86_400_000L
        assertEquals(1, instance.sweep(), "the refresh token goes when it expires")
        assertEquals(0, instance.sweep())
        assertEquals(Instance.Renewal.Invalid, instance.renew(refresh, 15, 90))
        assertNull(instance.verifyAudit())
        instance.close()

        // A server start sweeps too.
        val data = File(root, "data-sweep")
        start(ServerConfig(data, port = 0)).close()
        val raw = Instance(File(data, "instance.sqlite"))
        val u = raw.createUser("owner", Passwords.hash("correct horse battery"), admin = true)
        val w = raw.createWorkspace("W", u)
        raw.createPairing(w.id, u, null, minutes = -5)
        assertEquals(1L, raw.counts().getValue("pairings"))
        raw.close()
        start(ServerConfig(data, port = 0)).use { running -> assertEquals(0L, running.app.instance.counts().getValue("pairings")) }
    }

    private fun send(s: RunningServer, method: String, path: String, body: ByteArray?, token: String?): Reply {
        val b = HttpRequest.newBuilder(URI(s.baseUrl + path)).method(method, body?.let { HttpRequest.BodyPublishers.ofByteArray(it) } ?: HttpRequest.BodyPublishers.noBody())
        token?.let { b.header("Authorization", "Bearer $it") }
        val r = http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray())
        return Reply(r.statusCode(), String(r.body(), Charsets.ISO_8859_1), r.headers().map())
    }

    private fun sha(bytes: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun blobsAreStoredByTheirHashPerWorkspaceWithLimitsAndAuth() {
        val s = start(ServerConfig(File(root, "data"), port = 0, maxBlobBytes = 1L shl 20, maxWorkspaceBlobBytes = 3L shl 20, loginAttemptsPerMinute = 100))
        val p = adminWithWorkspace(s)
        val device = redeem(s, invite(s, p).str("code"), "deviceblob00001")
        val access = device.str("accessToken")
        val png = ByteArray(5000) { (it * 7).toByte() }
        val hash = sha(png)
        val path = "/api/v1/sync/workspaces/${p.workspace}/blobs/$hash"

        assertEquals(401, send(s, "PUT", path, png, null).status, "sign in first")
        assertEquals(404, send(s, "GET", path, null, access).status)
        assertEquals(listOf(hash), call(s, "POST", "/api/v1/sync/workspaces/${p.workspace}/blobs/missing", """{"shas":["$hash"]}""", access).json.getValue("missing").jsonArray.map { it.jsonPrimitive.content })
        assertEquals(201, send(s, "PUT", path, png, access).status)
        assertEquals(200, send(s, "PUT", path, png, access).status, "uploading again is harmless")
        val got = http.send(HttpRequest.newBuilder(URI(s.baseUrl + path)).header("Authorization", "Bearer $access").build(), HttpResponse.BodyHandlers.ofByteArray())
        assertTrue(got.body().contentEquals(png), "the same bytes come back")
        assertEquals(0, call(s, "POST", "/api/v1/sync/workspaces/${p.workspace}/blobs/missing", """{"shas":["$hash"]}""", access).json.getValue("missing").jsonArray.size)

        // Bytes that do not hash to the name are refused and leave nothing behind.
        val wrong = sha("other".toByteArray())
        assertEquals("hash_mismatch", send(s, "PUT", "/api/v1/sync/workspaces/${p.workspace}/blobs/$wrong", png, access).str("code"))
        assertEquals(404, send(s, "GET", "/api/v1/sync/workspaces/${p.workspace}/blobs/$wrong", null, access).status)
        assertEquals(emptyList(), File(s.app.config.dataDir, "workspaces/${p.workspace}/attachments").listFiles()!!.filter { it.name.endsWith(".tmp") })

        // Names are hashes only: nothing that walks out of the folder, and capital letters are not hashes.
        assertEquals(400, send(s, "PUT", "/api/v1/sync/workspaces/${p.workspace}/blobs/..%2F..%2Finstance.sqlite", png, access).status)
        assertEquals(400, send(s, "GET", "/api/v1/sync/workspaces/${p.workspace}/blobs/${hash.uppercase()}", null, access).status)
        assertEquals(400, call(s, "POST", "/api/v1/sync/workspaces/${p.workspace}/blobs/missing", """{"shas":["../x"]}""", access).status)

        // Size limit per file and per workspace.
        val big = ByteArray((1 shl 20) + 1) { 3 }
        assertEquals(413, send(s, "PUT", "/api/v1/sync/workspaces/${p.workspace}/blobs/${sha(big)}", big, access).status)
        val chunk = ByteArray(1 shl 20) { 9 }
        val full = (0 until 3).map { i -> chunk.copyOf().also { it[0] = i.toByte() } }
        assertEquals(201, send(s, "PUT", "/api/v1/sync/workspaces/${p.workspace}/blobs/${sha(full[0])}", full[0], access).status)
        assertEquals(201, send(s, "PUT", "/api/v1/sync/workspaces/${p.workspace}/blobs/${sha(full[1])}", full[1], access).status)
        val quota = send(s, "PUT", "/api/v1/sync/workspaces/${p.workspace}/blobs/${sha(full[2])}", full[2], access)
        assertEquals(413, quota.status)
        assertEquals("quota_exceeded", quota.str("code"))

        // Another workspace and another account see nothing of it.
        val second = call(s, "POST", "/api/v1/workspaces", """{"name":"Second"}""", p.access).str("id")
        assertEquals(404, send(s, "GET", "/api/v1/sync/workspaces/$second/blobs/$hash", null, access).status, "a device reaches only its own workspace")
        assertEquals(404, send(s, "GET", "/api/v1/sync/workspaces/$second/blobs/$hash", null, p.access).status, "no copy leaks across workspaces")
        s.app.instance.createUser("clerk", Passwords.hash("clerk password 1"), admin = false)
        val clerk = login(s, "clerk", "clerk password 1").str("accessToken")
        assertEquals(404, send(s, "GET", path, null, clerk).status)
        assertEquals(404, send(s, "PUT", path, png, clerk).status)
    }

    private fun clientTrusting(material: TlsMaterial): HttpClient {
        val trust = KeyStore.getInstance("PKCS12").apply {
            load(null, null)
            setCertificateEntry("server", material.certificate)
        }
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trust) }
        val ssl = SSLContext.getInstance("TLS").apply { init(null, tmf.trustManagers, null) }
        return HttpClient.newBuilder().sslContext(ssl).build()
    }
}
