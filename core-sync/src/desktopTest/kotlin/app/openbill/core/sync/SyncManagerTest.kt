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
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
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
        private val platform = JvmSyncPlatform(name, "linux", file, File(dir, "kept"), { db.close() }, { restarts++ }, media = LogosMediaFiles(File(dir, "logos"), File(dir, "media.json")))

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
        assertEquals("http://127.8.9.255", PairingLink.checkServerUrl("http://127.8.9.255", false))
        for (host in listOf("127.evil.com", "127.0.0.1.evil.com", "127.0.0.256", "localhost.evil.com")) {
            assertFailsWith<IllegalArgumentException>(host) { PairingLink.checkServerUrl("http://$host:8090", false) }
        }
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
        assertEquals(SyncStatus.SignedOut.REMOVED, refused.signedOut, "the screen can say it is a sign-out, not a fault")
        assertTrue(SyncOutbox(b.db).size() > 0, "the unsent invoice waits on the device")
        assertEquals(listOf("INV-A-0001", "INV-A-0002", "INV-B-0001", "INV-B-0002"), b.numbers())

        // Re-pair B: disconnect (unsent change stays only here), connect again with a new code. The series is kept, and so is
        // numbering: INV-B-0002 was never sent, so the fresh snapshot lacks it and the next number is INV-B-0002 again; what
        // the server did get (INV-B-0001) is never reissued.
        val unsent = b.manager.disconnect(keepChanges = false)
        assertTrue(unsent > 0)
        assertNull(b.manager.status.value.left, "nothing is kept for the workspace")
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
    fun recurringInvoicesWaitForTheServerAndFollowTheChosenDevice(): Unit = runBlocking {
        val (a, b, _) = pair()
        suspend fun Dev.id() = db.syncDao().state()!!.deviceId
        /** Asks while syncs go on, as the background loop does. */
        suspend fun Dev.mine(): Boolean {
            val turn = async { manager.makesRecurring() }
            while (!turn.isCompleted) {
                manager.syncNow()
                delay(20)
            }
            return turn.await()
        }
        assertEquals(a.id(), SyncOutbox(a.db).recurringDevice(), "the device that uploaded the books")
        assertNull(withTimeoutOrNull(300) { a.manager.makesRecurring() }, "not before it has reached the server")
        assertTrue(a.mine())
        assertEquals(false, b.mine())
        assertEquals(a.id(), b.manager.recurringDevice(b.manager.devices())?.id)

        assertTrue(b.manager.makeRecurringHere())
        assertEquals(false, a.mine(), "a learns of the move before it makes anything")
        assertTrue(b.mine())

        // The chosen device disconnects: nobody makes them until one is chosen, or b forgets the workspace.
        b.manager.disconnect()
        assertEquals(false, b.manager.makesRecurring())
        assertNull(a.manager.recurringDevice(a.manager.devices()))
        assertEquals(false, a.mine())
        b.manager.leave()
        assertTrue(b.manager.makesRecurring(), "on its own again")
        assertTrue(a.manager.makeRecurringHere())
        assertEquals(a.id(), a.manager.recurringDevice(a.manager.devices())?.id)
    }

    /** A joined (A seeds, B joins, both caught up) pair on a TLS server. */
    private suspend fun pair(): Triple<Dev, Dev, Pair<RunningServer, app.openbill.server.Instance.User>> {
        val (s, _, owner) = startTlsServer()
        val a = Dev("Desktop A", File(root, "a"))
        a.open()
        seedFirm(a.repos)
        a.manager.connect(s.link(owner), replaceLocal = true)
        assertEquals("INV-A-0001", a.sale("s-a1"))
        a.manager.syncNow()
        val b = Dev("Phone B", File(root, "b"))
        b.open()
        assertEquals(ConnectResult.JOINED, b.manager.connect(a.manager.invite()))
        b.close()
        b.open()
        return Triple(a, b, s to owner)
    }

    @Test
    fun reconnectingToTheSameWorkspaceSendsTheKeptChangesAndKeepsTheSeries(): Unit = runBlocking {
        val (a, b, server) = pair()
        val s = server.first
        assertEquals("INV-B-0001", b.sale("s-b1"))
        b.manager.syncNow()
        a.manager.syncNow()
        val safetyCopies = b.dir.resolve("kept").listFiles()!!.size
        val deviceB = b.db.syncDao().state()!!.deviceId

        // B leaves, keeping its changes, and carries on offline: invoices continue in its own series.
        b.manager.disconnect()
        assertNotNull(b.manager.status.value.left, "the workspace is remembered")
        assertEquals(true, b.db.syncDao().state()!!.enabled, "recording goes on")
        assertTrue(b.manager.isLinked())
        assertEquals("INV-B-0002", b.sale("s-b2"))
        assertEquals("INV-B-0003", b.sale("s-b3"))
        b.repos.vouchers.cancel("s-a1", "Entered twice", BASE)
        // The same invoice is cancelled on A meanwhile, and A goes on selling.
        a.repos.vouchers.cancel("s-a1", "Wrong rate", BASE)
        assertEquals("INV-A-0002", a.sale("s-a2"))
        a.manager.syncNow()
        assertEquals(1, s.app.instance.devices(WS).count { it.revokedAt != null }, "B is off the server's list while away")

        // Same workspace again: nothing is replaced and the app does not restart.
        val restarts = b.restarts
        assertEquals(ConnectResult.RESUMED, b.manager.connect(a.manager.invite()))
        assertEquals(restarts, b.restarts)
        assertEquals(safetyCopies, b.dir.resolve("kept").listFiles()!!.size, "no snapshot was taken, so no safety copy")
        assertNull(b.manager.status.value.left)
        assertEquals(deviceB, b.db.syncDao().state()!!.deviceId)
        assertEquals("B", b.db.syncDao().state()!!.series)
        b.manager.syncNow()
        assertEquals(SyncStatus.Phase.IDLE, b.manager.status.value.phase, b.manager.status.value.message)
        assertEquals(0L, b.manager.status.value.pending)
        // B's cancel lost to A's: it is in the review list, and B's replica shows the server's version.
        val refused = b.manager.status.value.rejected
        assertTrue(refused.any { it.entity == "vouchers" && it.entityId == "s-a1" }, refused.toString())
        assertEquals(listOf("cancelled"), b.db.ids("SELECT status FROM vouchers WHERE id = 's-a1'"))
        assertEquals("INV-B-0004", b.sale("s-b4"), "numbering continues in the series")
        b.manager.syncNow()
        a.manager.syncNow()
        b.manager.syncNow()
        assertEquals(
            listOf("INV-A-0001", "INV-A-0002", "INV-B-0001", "INV-B-0002", "INV-B-0003", "INV-B-0004"),
            a.numbers(), "everything B did offline reached A",
        )
        assertEquals(a.db.canonicalDump(BlobRefs.None), b.db.canonicalDump(BlobRefs.None), dumpDiff(a.db.canonicalDump(BlobRefs.None), b.db.canonicalDump(BlobRefs.None)))
        assertEquals(s.app.sync.database(WS).canonicalDump(BlobRefs.None), b.db.canonicalDump(BlobRefs.None))
        val listed = a.manager.devices().first { it.id == deviceB }
        assertEquals("B", listed.series)
        assertNull(listed.revokedAt, "the same device entry is active again")
        assertEquals(2, a.manager.devices().size, "re-pairing never made a third device")
    }

    @Test
    fun anotherWorkspaceStillJoinsFromItsSnapshotWithASafetyCopy(): Unit = runBlocking {
        val (a, b, server) = pair()
        val (s, owner) = server
        assertEquals("INV-B-0001", b.sale("s-b1"))
        b.manager.disconnect()
        assertEquals("INV-B-0002", b.sale("s-b2"))

        // A second workspace with its own data, seeded by another install.
        s.app.instance.createWorkspace("Other Traders", owner, id = "ws-2")
        val c = Dev("Laptop C", File(root, "c"))
        c.open()
        seedFirm(c.repos)
        val toOther = { PairingLink(s.baseUrl, s.app.instance.createPairing("ws-2", owner, null).first, "ws-2", s.tls!!.fingerprint) }
        assertEquals(ConnectResult.SEEDED, c.manager.connect(toOther(), replaceLocal = true))
        assertEquals("INV-A-0001", c.sale("s-c1"))
        c.manager.syncNow()

        // Not the workspace B left: it asks first, and then replaces B's data after keeping a safety copy.
        assertFailsWith<ReplaceNeededException> { b.manager.connect(toOther()) }
        assertNotNull(b.manager.status.value.left, "a refused connect forgets nothing")
        val copies = b.dir.resolve("kept").listFiles()!!.size
        assertEquals(ConnectResult.JOINED, b.manager.connect(toOther(), replaceLocal = true))
        assertNull(b.manager.status.value.left)
        assertEquals(copies + 1, b.dir.resolve("kept").listFiles()!!.size)
        b.close()
        b.open()
        assertEquals(listOf("INV-A-0001"), b.numbers(), "B now holds the other workspace's data; its offline invoices live in the safety copy")
        assertEquals(listOf("INV-A-0001"), a.numbers())
    }

    @Test
    fun aCopiedSignInIsCaughtAndTheDeviceKeepsItsChangesAcrossTheRepair(): Unit = runBlocking {
        val (a, b, server) = pair()
        val s = server.first
        val first = b.manager.status.value.connection!!.refreshToken
        // Two renewals later (each app start renews once), the first token is spent.
        b.manager.syncNow()
        b.close()
        b.open()
        b.manager.syncNow()
        assertEquals(SyncStatus.Phase.IDLE, b.manager.status.value.phase, b.manager.status.value.message)
        assertTrue(b.manager.status.value.connection!!.refreshToken != first, "the token rotated")
        assertEquals("INV-B-0001", b.sale("s-b1"))

        // Someone replays the old one.
        val thief = syncHttpClient(s.tls!!.fingerprint)
        val replay = assertFailsWith<SyncSignedOutException> { HttpSyncTransport(s.baseUrl, first, thief).pull(WS, 0, 1) }
        thief.close()
        assertTrue(replay.reused)
        assertTrue(s.app.instance.auditTail(20).any { it[2] == "token.reuse" }, "the owner can see it in the audit log")

        // The real device is told, in words, and keeps everything.
        b.manager.syncNow()
        val status = b.manager.status.value
        assertEquals(SyncStatus.Phase.ATTENTION, status.phase)
        assertEquals(SyncStatus.SignedOut.REUSED, status.signedOut)
        assertTrue(status.message!!.contains("signed out", ignoreCase = true), status.message)
        assertTrue(SyncOutbox(b.db).size() > 0, "the unsent invoice waits on the device")
        b.manager.syncNow()
        assertEquals(SyncStatus.SignedOut.REUSED, b.manager.status.value.signedOut, "it stays signed out, no retry storm")

        // Disconnect (keeping the changes) and connect again with a new code: the invoice is sent, the series is kept.
        b.manager.disconnect()
        assertEquals(ConnectResult.RESUMED, b.manager.connect(a.manager.invite()))
        assertNull(b.manager.status.value.signedOut)
        b.manager.syncNow()
        a.manager.syncNow()
        assertEquals(SyncStatus.Phase.IDLE, b.manager.status.value.phase, b.manager.status.value.message)
        assertEquals(listOf("INV-A-0001", "INV-B-0001"), a.numbers())
        assertEquals("INV-B-0002", b.sale("s-b2"))
    }

    @Test
    fun leavingSyncDropsEverythingAndUnblocksRestoreAndDelete(): Unit = runBlocking {
        val (_, b, server) = pair()
        val s = server.first
        // Connected, or disconnected with changes kept: the business cannot be erased under sync.
        assertFailsWith<app.openbill.core.domain.repository.SyncActiveException> { b.repos.firms.eraseFirm(FIRM) }
        b.manager.disconnect()
        assertFailsWith<app.openbill.core.domain.repository.SyncActiveException> { b.repos.firms.eraseFirm(FIRM) }
        assertEquals("INV-B-0001", b.sale("s-b1"))

        val dropped = b.manager.leave()
        assertTrue(dropped > 0, "the unsent invoice is dropped from the outbox")
        assertNull(b.manager.status.value.left)
        assertEquals(false, b.manager.isLinked())
        assertEquals(false, b.db.syncDao().state()!!.enabled)
        assertEquals("B", b.db.syncDao().state()!!.series, "numbering still never goes back to a bare INV-0001")
        assertEquals("INV-B-0002", b.sale("s-b2"))
        assertEquals(1, s.app.instance.devices(WS).count { it.revokedAt != null })
        b.repos.firms.eraseFirm(FIRM)
        assertNull(b.repos.firms.findFirm(FIRM))

        // Connected devices leave in one step too, revoking themselves on the server.
        val a = devices.first { it.name == "Desktop A" }
        assertTrue(a.manager.isLinked())
        a.manager.leave()
        assertEquals(2, s.app.instance.devices(WS).count { it.revokedAt != null })
        assertEquals(SyncStatus.Phase.OFF, a.manager.status.value.phase)
    }

    private val png = { seed: Int, n: Int -> byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47) + ByteArray(n) { (it * seed).toByte() } }

    @Test
    fun picturesTravelByHashAndAMissingOneShowsNothingUntilItArrives(): Unit = runBlocking {
        val (a, b, server) = pair()
        val s = server.first
        fun logos(d: Dev, name: String) = File(d.dir, "logos/$name.png")
        val logo = png(3, 400)
        val photo = png(5, 900)
        val signature = png(7, 200)
        File(a.dir, "logos").mkdirs()
        logos(a, FIRM).writeBytes(logo)
        logos(a, "item-item-widget").writeBytes(photo)
        File(a.dir, "logos/$FIRM-signature.png").writeBytes(signature)
        logos(a, "item-nobody").writeBytes(png(9, 50)) // a photo of an item this device does not have: left alone, never sent

        a.manager.syncNow()
        assertEquals(SyncStatus.Phase.IDLE, a.manager.status.value.phase, a.manager.status.value.message)
        assertEquals(listOf("img:$FIRM", "img:$FIRM:sig", "img:item-item-widget"), a.db.ids("SELECT id FROM attachments WHERE id LIKE 'img:%' ORDER BY id"))
        val stored = File(s.app.config.dataDir, "workspaces/$WS/attachments").listFiles()!!.map { it.name }.sorted()
        assertEquals(listOf(sha256Hex(logo), sha256Hex(photo), sha256Hex(signature)).sorted(), stored, "stored under their own hashes")
        assertEquals(listOf("blob:sha256:${sha256Hex(logo)}"), a.db.ids("SELECT storagePath FROM attachments WHERE id = 'img:$FIRM'"), "rows carry references, never this device's paths")

        // B has no pictures yet: they arrive on its next sync, and the screens are told to redraw.
        assertEquals(false, logos(b, FIRM).exists())
        val tick = b.manager.mediaVersion.value
        b.manager.syncNow()
        assertContentEquals(logo, logos(b, FIRM).readBytes())
        assertContentEquals(photo, logos(b, "item-item-widget").readBytes())
        assertContentEquals(signature, File(b.dir, "logos/$FIRM-signature.png").readBytes())
        assertTrue(b.manager.mediaVersion.value > tick)
        assertEquals(0, b.manager.status.value.mediaWaiting)
        assertEquals(false, logos(b, "item-nobody").exists())

        // A replaced picture goes the other way, and a removed one is removed everywhere.
        val newer = png(11, 700)
        logos(b, FIRM).writeBytes(newer)
        b.manager.syncNow()
        a.manager.syncNow()
        assertContentEquals(newer, logos(a, FIRM).readBytes())
        logos(a, "item-item-widget").delete()
        a.manager.syncNow()
        b.manager.syncNow()
        assertEquals(false, logos(b, "item-item-widget").exists())
        assertEquals(emptyList(), b.db.ids("SELECT id FROM attachments WHERE id = 'img:item-item-widget'"))
        assertEquals(a.db.canonicalDump(BlobRefs.None), b.db.canonicalDump(BlobRefs.None), dumpDiff(a.db.canonicalDump(BlobRefs.None), b.db.canonicalDump(BlobRefs.None)))

        // The workspace loses a blob: B waits with a placeholder (no file), nothing else stops, and the next upload fills it.
        val fresh = png(13, 500)
        logos(a, "item-item-bolt").writeBytes(fresh)
        a.manager.syncNow()
        File(s.app.config.dataDir, "workspaces/$WS/attachments/${sha256Hex(fresh)}").delete()
        b.manager.syncNow()
        assertEquals(false, logos(b, "item-item-bolt").exists())
        assertEquals(1, b.manager.status.value.mediaWaiting, "the screen can say a picture is on its way")
        assertEquals(SyncStatus.Phase.IDLE, b.manager.status.value.phase)
        a.close()
        a.open()
        a.manager.syncNow() // a fresh start asks the server what it lacks and sends it again
        b.manager.syncNow()
        assertContentEquals(fresh, logos(b, "item-item-bolt").readBytes())
        assertEquals(0, b.manager.status.value.mediaWaiting)
    }

    @Test
    fun aDeviceWhoseDataWasReplacedDoesNotDeleteThePicturesForEveryone(): Unit = runBlocking {
        val (a, b, server) = pair()
        val s = server.first
        val logo = png(3, 400)
        File(a.dir, "logos").mkdirs()
        File(a.dir, "logos/$FIRM.png").writeBytes(logo)
        a.manager.syncNow()
        b.manager.syncNow()
        assertContentEquals(logo, File(b.dir, "logos/$FIRM.png").readBytes())

        // B restores a backup (it must leave sync first); the backup has no pictures, so the folder is empty.
        b.manager.leave()
        File(b.dir, "logos").deleteRecursively()
        assertEquals(ConnectResult.JOINED, b.manager.connect(a.manager.invite(), replaceLocal = true))
        b.close()
        b.open()
        b.manager.syncNow()
        a.manager.syncNow()

        assertEquals(listOf("img:$FIRM"), s.app.sync.database(WS).ids("SELECT id FROM attachments WHERE id LIKE 'img:%'"), "the row is still there")
        assertContentEquals(logo, File(a.dir, "logos/$FIRM.png").readBytes(), "A keeps its picture")
        assertContentEquals(logo, File(b.dir, "logos/$FIRM.png").readBytes(), "B gets it back from the workspace")
    }

    @Test
    fun aDamagedOrOversizedPictureIsNeverUsedAndNeverBlocksSync(): Unit = runBlocking {
        val (a, b, server) = pair()
        val s = server.first
        val good = png(3, 400)
        File(a.dir, "logos").mkdirs()
        File(a.dir, "logos/$FIRM.png").writeBytes(good)
        a.manager.syncNow()
        // The server's copy is damaged behind its back: B refuses it, says so, and still syncs the rest.
        File(s.app.config.dataDir, "workspaces/$WS/attachments/${sha256Hex(good)}").writeBytes(png(1, 10))
        assertEquals("INV-B-0001", b.sale("s-b1"))
        b.manager.syncNow()
        assertEquals(false, File(b.dir, "logos/$FIRM.png").exists(), "bytes that do not match the hash are not used")
        assertNotNull(b.manager.status.value.mediaProblem)
        assertEquals(SyncStatus.Phase.IDLE, b.manager.status.value.phase, b.manager.status.value.message)
        assertEquals(0L, b.manager.status.value.pending, "the invoice went through")

        // A hostile row cannot name a file outside the picture folder.
        assertEquals(null, MediaKey.parse("img:../../etc/passwd"))
        assertEquals(null, MediaKey.parse("img:a/b"))
        assertEquals(MediaKey("firm-1", true), MediaKey.parse("img:firm-1:sig"))
        a.manager.syncNow()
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
        // The number follows the phase in a second status update, so wait for both.
        while (waited < 300 && (b.manager.status.value.phase != SyncStatus.Phase.ATTENTION || b.manager.status.value.pending == 0L)) {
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
