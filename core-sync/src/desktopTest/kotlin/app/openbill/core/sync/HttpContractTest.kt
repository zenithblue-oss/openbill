package app.openbill.core.sync

import app.openbill.server.Passwords
import app.openbill.server.ServerConfig
import app.openbill.server.startServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.runBlocking

/**
 * Contract test (docs/10-server.md 16): the multi-device simulation with every push and pull going
 * through [HttpSyncTransport] to the real server (Ktor, accounts, tokens, SQLite op log) on a
 * random local port. Joins still copy the server's database in process (snapshot download is S1c).
 * More seeds: `-Popenbill.sim.seeds=<n>` also applies here.
 */
class HttpContractTest {
    @Test
    fun simulationOverHttpConverges(): Unit = runBlocking {
        val seeds = (System.getProperty("openbill.sim.seeds")?.toInt() ?: 3).coerceAtMost(50)
        val steps = System.getProperty("openbill.sim.steps")?.toInt() ?: 120
        for (seed in 1..seeds) {
            val root = Files.createTempDirectory("openbill-http-$seed").toFile()
            val server = startServer(ServerConfig(File(root, "data"), port = 0))
            val client = HttpClient(OkHttp)
            try {
                val owner = server.app.instance.createUser("owner", Passwords.hash("correct horse battery"), admin = true)
                server.app.instance.createWorkspace("Sim Traders", owner, id = WS)
                val refresh = HttpSyncTransport.login(client, server.baseUrl, "owner", "correct horse battery")
                val http = HttpSyncTransport(server.baseUrl, refresh, client)
                val result = Simulation(seed.toLong(), root, steps, faults = 0.12, server = server.app.sync, link = http, seedWith = { http.seed(WS, it) }, pageSize = if (seed == 1) 500 else 50).run()
                println("http simulation seed $seed: ${result.serverOps} server ops, ${result.rejectedGroups} rejected groups")
                assertEquals(emptyList(), result.failures.take(10), "seed $seed")
                // Seeding twice and unknown workspaces are refusals, not retries; the snapshot is the server's database at its head.
                assertFailsWith<SyncRefusedException> { http.seed(WS, ByteArray(1)) }
                val snapshot = http.snapshot(WS)
                assertEquals(server.app.sync.head(WS), snapshot.seq)
                assertEquals(true, snapshot.database.size > 1000 && snapshot.epoch.isNotEmpty())
                assertFailsWith<SyncRefusedException> { http.pull("nope", 0, 10) }
                assertFailsWith<SyncRefusedException> { HttpSyncTransport(server.baseUrl, "obrt_forged", client).pull(WS, 0, 10) }
            } finally {
                client.close()
                server.close()
                root.deleteRecursively()
            }
        }
    }

    /** At the app's page size and the server's limits: one group over 500 ops, then a refill of groups that do not add up to 500. */
    @Test
    fun largeGroupsAndARefillFitTheServerLimits(): Unit = runBlocking {
        val root = Files.createTempDirectory("openbill-http-large").toFile()
        val server = startServer(ServerConfig(File(root, "data"), port = 0))
        val client = HttpClient(OkHttp)
        val devices = mutableListOf<SimDevice>()
        try {
            val sync = server.app.sync
            val owner = server.app.instance.createUser("owner", Passwords.hash("correct horse battery"), admin = true)
            server.app.instance.createWorkspace("Sim Traders", owner, id = WS)
            val http = HttpSyncTransport(server.baseUrl, HttpSyncTransport.login(client, server.baseUrl, "owner", "correct horse battery"), client)
            val a = SimDevice("A", File(root, "a"), "A", sync, 1, http, pageSize = 500).also { devices += it }
            a.open()
            seedFirm(a.repos)
            val seed = File(root, "seed.db")
            SyncSnapshots.vacuumInto(a.file, seed)
            http.seed(WS, seed.readBytes())
            SyncOutbox(a.db).enable("A")
            val b = SimDevice("B", File(root, "b"), "B", sync, 2, http, pageSize = 500).also { devices += it }
            b.join()
            sync.backup(WS)
            a.importParties("one", 700)
            a.importParties("two", 200)
            a.importParties("three", 200) // 400 ops: each party is a row and an audit event
            val many = SyncOutbox(a.db).pending(501).mapIndexed { i, op -> op.copy(groupId = "g$i") }
            assertFailsWith<SyncRefusedException>("many groups over the limit") { http.push(WS, many) }
            a.sync()
            b.sync()
            val bulk = "SELECT id FROM parties WHERE id LIKE 'bulk-%'"
            assertEquals(1_100, b.db.ids(bulk).size)
            sync.restore(WS)
            assertEquals(0, sync.database(WS).ids(bulk).size)
            b.sync()
            assertEquals(1_100, sync.database(WS).ids(bulk).size, "b puts everything back")
            a.sync()
            val expected = sync.database(WS).canonicalDump(BlobRefs.None)
            devices.forEach { assertEquals("", dumpDiff(expected, it.db.canonicalDump(it.blobs)), it.name) }
        } finally {
            devices.forEach { runCatching { it.close() } }
            client.close()
            server.close()
            root.deleteRecursively()
        }
    }

    @Test
    fun aStoppedServerIsARetryableFailure(): Unit = runBlocking {
        val client = HttpClient(OkHttp)
        try {
            // Nothing listens on port 1: the client must back off and retry, never treat it as a refusal.
            assertFailsWith<SyncTransportException> { HttpSyncTransport("http://127.0.0.1:1", "obrt_x", client).pull(WS, 0, 1) }
        } finally {
            client.close()
        }
    }
}
