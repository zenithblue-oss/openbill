package app.openbill.core.sync

import androidx.room.Room
import app.openbill.core.data.roomRepositories
import app.openbill.core.database.OpenBillDatabase
import app.openbill.core.database.openBillDatabase
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.domain.repository.Repositories
import app.openbill.server.Passwords
import app.openbill.server.RunningServer
import app.openbill.server.ServerConfig
import app.openbill.server.startServer
import io.ktor.client.request.get
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate

/**
 * Pairing, seeding, joining from a snapshot, background sync, revocation and disconnect through
 * the real server (self-signed TLS, pinned) and real SQLite files (docs/10-server.md 7.2, 6.6).
 */
class SyncManagerTest {
    private val root: File = Files.createTempDirectory("openbill-manager").toFile()
    private val devices = mutableListOf<Dev>()
    private var server: RunningServer? = null

    @AfterTest
    fun tearDown() {
        devices.forEach { runCatching { it.close() } }
        runCatching { server?.close() }
        root.deleteRecursively()
    }

    private val date = LocalDate(2026, 6, 1)

    private inner class Dev(val name: String, val dir: File) {
        val file = File(dir, "openbill.db")
        var scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var restarts = 0
        lateinit var db: OpenBillDatabase
        lateinit var repos: Repositories
        lateinit var manager: SyncManager
        private val platform = JvmSyncPlatform(name, "linux", file, File(dir, "kept"), { db.close() }, { restarts++ })

        /** Looks at the manager at the moment the database is swapped. */
        var duringJoin: (() -> Unit)? = null
        private val probed = object : SyncPlatform by platform {
            override suspend fun joinWithSnapshot(snapshot: ByteArray, deviceId: String, series: String, cursor: Long, epoch: String, deviceSeq: Long): String {
                duringJoin?.invoke()
                return platform.joinWithSnapshot(snapshot, deviceId, series, cursor, epoch, deviceSeq)
            }
        }

        init {
            devices += this
        }

        fun open(pollMs: Long = 60_000) {
            dir.mkdirs()
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            db = openBillDatabase(Room.databaseBuilder<OpenBillDatabase>(name = file.path))
            repos = db.roomRepositories()
            manager = SyncManager(db, FileSyncStore(File(dir, "sync.json")), probed, scope, pollMs = pollMs, idleMs = pollMs * 3)
        }

        fun close() {
            scope.cancel()
            db.close()
        }

        /** Posts a sale; returns its number. */
        suspend fun sale(id: String): String {
            repos.vouchers.saveDraft(bill(id, VoucherType.SALE, "cust-1", date, BASE, listOf(Triple("item-widget", 2L, 1_000L))))
            return repos.vouchers.post(id, BASE).number!!
        }

        suspend fun numbers() = db.ids("SELECT number FROM vouchers WHERE number IS NOT NULL ORDER BY number")
    }

    private fun startTlsServer(): Triple<RunningServer, String, app.openbill.server.Instance.User> {
        val s = startServer(ServerConfig(File(root, "server"), port = 0, tls = ServerConfig.TlsMode.SELF_SIGNED)).also { server = it }
        val owner = s.app.instance.createUser("owner", Passwords.hash("correct horse battery"), admin = true)
        val ws = s.app.instance.createWorkspace("Sim Traders", owner, id = WS)
        return Triple(s, ws.id, owner)
    }

    private fun RunningServer.link(owner: app.openbill.server.Instance.User): PairingLink =
        PairingLink(baseUrl, app.instance.createPairing(WS, owner, null).first, WS, tls!!.fingerprint)

    @Test
    fun pairingLinksParseAndServerAddressesAreChecked() {
        val link = PairingLink("https://192.168.1.10:8090", "ABCD-EFGH-JKMN", "01WS", "AB".repeat(32))
        val text = link.toLink()
        assertTrue(text.startsWith("openbill://pair?u=https%3A%2F%2F192.168.1.10%3A8090&c=ABCD-EFGH-JKMN"), text)
        assertEquals(PairingLink("https://192.168.1.10:8090", "ABCD-EFGH-JKMN", "01WS", "ab".repeat(32)), PairingLink.parse("  $text  "))
        assertEquals("ab".repeat(32), PairingLink.normalizeFingerprint("AB:".repeat(31) + "AB"))
        assertNull(PairingLink.parse("openbill://pair?u=https://x&c="), "a code is required")
        assertNull(PairingLink.parse("openbill://invoice/1"))
        assertNull(PairingLink.parse("openbill://pair?u=https%3A%2F%2Fx&c=ABC&fp=nothex"), "a damaged fingerprint is refused, not ignored")
        assertEquals("https://nas.local", PairingLink.checkServerUrl("https://nas.local/ ", false))
        assertEquals("http://localhost:8090", PairingLink.checkServerUrl("http://localhost:8090", false))
        assertEquals("http://127.0.0.1:8090", PairingLink.checkServerUrl("http://127.0.0.1:8090", false))
        val plain = assertFailsWith<IllegalArgumentException> { PairingLink.checkServerUrl("http://192.168.1.10:8090", false) }
        assertTrue("unencrypted" in plain.message!!)
        assertEquals("http://192.168.1.10:8090", PairingLink.checkServerUrl("http://192.168.1.10:8090", true), "explicit LAN opt-in")
        assertFailsWith<IllegalArgumentException> { PairingLink.checkServerUrl("ftp://x", true) }
        assertFailsWith<IllegalArgumentException> { PairingLink.checkServerUrl("not a url", true) }
    }

    @Test
    fun pinnedConnectionAcceptsOnlyThePairedCertificate(): Unit = runBlocking {
        val (s, _, _) = startTlsServer()
        val fingerprint = s.tls!!.fingerprint
        val pinned = syncHttpClient(fingerprint)
        val ok = pinned.get(s.baseUrl + "/healthz")
        assertEquals(200, ok.status.value)
        pinned.close()
        // Another certificate fingerprint and no pin (system CAs do not know a self-signed certificate) both fail.
        val wrong = syncHttpClient("00".repeat(32))
        assertFailsWith<Exception> { wrong.get(s.baseUrl + "/healthz") }
        wrong.close()
        val unpinned = syncHttpClient(null)
        assertFailsWith<Exception> { unpinned.get(s.baseUrl + "/healthz") }
        unpinned.close()
    }

    @Test
    fun seedJoinSyncRevokeRepairAndDisconnect(): Unit = runBlocking {
        val (s, _, owner) = startTlsServer()
        val a = Dev("Desktop A", File(root, "a"))
        a.open()
        seedFirm(a.repos)

        // A holds business data: connecting asks first. An empty workspace is then seeded from it.
        assertFailsWith<ReplaceNeededException> { a.manager.connect(s.link(owner)) }
        assertEquals(ConnectResult.SEEDED, a.manager.connect(s.link(owner), replaceLocal = true))
        assertEquals("A", a.db.syncDao().state()?.series)
        assertTrue(s.app.sync.exists(WS))
        assertEquals("A", a.manager.status.value.connection?.series)
        assertEquals("INV-A-0001", a.sale("s-a1"))
        a.manager.syncNow()
        assertEquals(SyncStatus.Phase.IDLE, a.manager.status.value.phase, a.manager.status.value.message)
        assertEquals(0L, a.manager.status.value.pending)
        assertNotNull(a.manager.status.value.lastSyncAt)

        // Already connected: a second connect is refused.
        assertFailsWith<IllegalStateException> { a.manager.connect(s.link(owner), replaceLocal = true) }

        // B, a fresh install, joins from the server's snapshot and keeps its own device id.
        val b = Dev("Phone B", File(root, "b"))
        b.open()
        val deviceB = b.db.syncDao().state()!!.deviceId
        val invite = a.manager.invite()
        assertEquals(s.tls!!.fingerprint.replace(":", "").lowercase(), invite.fingerprint, "the invite carries the certificate to pin")
        // The connection is on disk before the swap (the restarted app finds it) but not yet shown: the connect form must
        // stay on screen until the join is done, or the screen that asked for it would be gone halfway.
        var savedBeforeSwap = false
        var shownBeforeSwap = true
        b.duringJoin = {
            savedBeforeSwap = "\"workspaceId\"" in b.dir.resolve("sync.json").readText()
            shownBeforeSwap = b.manager.status.value.connection != null
        }
        assertEquals(ConnectResult.JOINED, b.manager.connect(PairingLink.parse(invite.toLink())!!))
        assertTrue(savedBeforeSwap, "connection saved before the database is swapped")
        assertEquals(false, shownBeforeSwap, "connection shown only once the join is done")
        assertEquals(WS, b.manager.status.value.connection?.workspaceId)
        b.close()
        b.open()
        assertEquals(deviceB, b.db.syncDao().state()!!.deviceId, "the server knows this install by its own id")
        assertEquals("B", b.db.syncDao().state()!!.series)
        assertEquals(true, b.db.syncDao().state()!!.enabled)
        assertEquals(listOf("INV-A-0001"), b.numbers(), "the workspace's data came with the snapshot")
        assertEquals("B", b.manager.status.value.connection?.series, "the restarted app is still connected")
        assertEquals(1, b.dir.resolve("kept").listFiles()!!.size, "the old database is kept as a safety copy")

        // Live sync both ways; numbers never collide.
        assertEquals("INV-B-0001", b.sale("s-b1"))
        b.manager.syncNow()
        a.manager.syncNow()
        assertEquals(listOf("INV-A-0001", "INV-B-0001"), a.numbers())
        a.repos.vouchers.saveDraft(bill("s-a2", VoucherType.SALE, "cust-2", date, BASE, listOf(Triple("item-bolt", 1L, 2_000L))))
        assertEquals("INV-A-0002", a.repos.vouchers.post("s-a2", BASE).number)
        a.manager.syncNow()
        b.manager.syncNow()
        assertEquals(a.db.canonicalDump(BlobRefs.None), b.db.canonicalDump(BlobRefs.None), dumpDiff(a.db.canonicalDump(BlobRefs.None), b.db.canonicalDump(BlobRefs.None)))
        assertEquals(s.app.sync.database(WS).canonicalDump(BlobRefs.None), a.db.canonicalDump(BlobRefs.None))

        // The device list shows both; the refresh token rotated and the saved one is the new one.
        val list = a.manager.devices()
        assertEquals(setOf("Desktop A" to "A", "Phone B" to "B"), list.map { it.name to it.series }.toSet())
        val saved = FileSyncStore(File(b.dir, "sync.json")).read()!!
        assertTrue(b.manager.status.value.connection!!.refreshToken in saved)

        // Revoke B from A: B is told so in words, keeps all its data, and can sync again only after pairing again.
        a.manager.revoke(deviceB)
        b.sale("s-b2").let { assertEquals("INV-B-0002", it) }
        b.manager.syncNow()
        val refused = b.manager.status.value
        assertEquals(SyncStatus.Phase.ATTENTION, refused.phase)
        assertTrue(refused.message!!.contains("removed", ignoreCase = true), refused.message)
        assertTrue(SyncOutbox(b.db).size() > 0, "the unsent invoice waits on the device")
        assertEquals(listOf("INV-A-0001", "INV-A-0002", "INV-B-0001", "INV-B-0002"), b.numbers())

        // Re-pair B: disconnect (unsent change stays only here), connect again with a new code. The series is kept, and so is
        // numbering: INV-B-0002 was never sent, so the fresh snapshot lacks it and the next number is INV-B-0002 again; what
        // the server did get (INV-B-0001) is never reissued.
        val unsent = b.manager.disconnect()
        assertTrue(unsent > 0)
        assertEquals(SyncStatus.Phase.OFF, b.manager.status.value.phase)
        assertEquals("B", b.db.syncDao().state()!!.series, "numbering carries on in the series after disconnecting")
        assertEquals(false, b.db.syncDao().state()!!.enabled)
        assertEquals("INV-B-0003", b.sale("s-b3"), "standalone again, still in series B: never a bare INV-0001")
        assertEquals(ConnectResult.JOINED, b.manager.connect(a.manager.invite(), replaceLocal = true))
        b.close()
        b.open()
        assertEquals("B", b.db.syncDao().state()!!.series, "the server gives a re-paired install its old series")
        assertEquals(listOf("INV-A-0001", "INV-A-0002", "INV-B-0001"), b.numbers())
        assertEquals("INV-B-0002", b.sale("s-b4"), "counters resume after the highest number the series issued")
        b.manager.syncNow()
        a.manager.syncNow()
        assertEquals(SyncStatus.Phase.IDLE, b.manager.status.value.phase, b.manager.status.value.message)
        assertEquals(s.app.sync.database(WS).canonicalDump(BlobRefs.None), b.db.canonicalDump(BlobRefs.None))
        assertEquals(2, b.dir.resolve("kept").listFiles()!!.size, "each replacement keeps the database it replaced")

        // Disconnecting A keeps everything; numbering continues in its series.
        a.manager.disconnect()
        assertEquals("INV-A-0003", a.sale("s-a3"))
        assertEquals(1, s.app.instance.devices(WS).count { it.revokedAt != null }, "A unpaired itself on the server")
    }

    @Test
    fun backgroundSyncSendsWritesAndPullsOthersAndRefusalStopsIt(): Unit = runBlocking {
        val (s, _, owner) = startTlsServer()
        val a = Dev("Desktop A", File(root, "a"))
        a.open(pollMs = 100)
        seedFirm(a.repos)
        a.manager.connect(s.link(owner), replaceLocal = true)
        val b = Dev("Phone B", File(root, "b"))
        b.open()
        b.manager.connect(a.manager.invite())
        b.close()
        b.open(pollMs = 100)
        a.manager.start()
        b.manager.start()
        b.manager.kick()

        // A write on B reaches A by itself, a few polls later, with nobody pressing anything.
        b.sale("s-bg")
        var waited = 0
        while (waited < 300 && "INV-B-0001" !in a.numbers()) {
            delay(100)
            waited++
        }
        assertTrue("INV-B-0001" in a.numbers(), "background sync delivered B's invoice to A: A ${a.manager.status.value.copy(connection = null)} B ${b.manager.status.value.copy(connection = null)}")
        assertEquals(0L, b.manager.status.value.pending)
        assertNotNull(b.manager.status.value.lastSyncAt)

        // Removed on the server: the loop reports it and stops retrying (the device must be paired again).
        a.manager.revoke(b.db.syncDao().state()!!.deviceId)
        b.sale("s-bg2")
        waited = 0
        while (waited < 300 && b.manager.status.value.phase != SyncStatus.Phase.ATTENTION) {
            delay(100)
            waited++
        }
        assertEquals(SyncStatus.Phase.ATTENTION, b.manager.status.value.phase, b.manager.status.value.message)
        assertTrue(b.manager.status.value.pending > 0, "the unsent invoice waits on the device")

        // A stopped server is a retryable failure: offline, data kept.
        a.manager.stop()
        b.manager.stop()
        s.close()
        a.manager.syncNow()
        assertEquals(SyncStatus.Phase.OFFLINE, a.manager.status.value.phase)
        assertTrue(a.manager.status.value.message!!.contains("cannot be reached"), a.manager.status.value.message)
        a.sale("s-offline")
        assertTrue(a.numbers().contains("INV-A-0001"))
        assertTrue(SyncOutbox(a.db).size() > 0, "the offline invoice waits in the outbox")
    }
}
