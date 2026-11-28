package app.openbill.core.sync

import app.openbill.core.database.OPENBILL_DATABASE_VERSION
import app.openbill.core.database.OpenBillDatabase
import io.ktor.client.HttpClient
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * This device's link to a sync server, saved by [SyncManager]. [fingerprint] is the pinned
 * SHA-256 of a self-signed certificate; [refreshToken] is the device-bound session (rotated on use).
 */
data class SyncConnection(
    val url: String,
    val fingerprint: String?,
    val allowPlainHttp: Boolean,
    val workspaceId: String,
    val workspaceName: String,
    val deviceId: String,
    val series: String,
    val refreshToken: String,
)

/** What the sync screen shows. */
data class SyncStatus(
    val connection: SyncConnection? = null,
    val phase: Phase = Phase.OFF,
    val lastSyncAt: Long? = null,
    /** Local changes not yet accepted by the server. */
    val pending: Long = 0,
    /** The last problem, in words for the user; null when the last sync went through. */
    val message: String? = null,
    /** Changes of this device the server refused, for the user to review. */
    val rejected: List<RejectedOp> = emptyList(),
    val skipMetered: Boolean = false,
) {
    enum class Phase {
        /** Not connected: a standalone install. */
        OFF,
        IDLE,
        SYNCING,

        /** The server cannot be reached; changes wait on this device. */
        OFFLINE,

        /** The server refused this device (removed, or another problem only the user can fix). */
        ATTENTION,
    }
}

/** The outcome of [SyncManager.connect]. */
enum class ConnectResult {
    /** The workspace was empty: this device's data now seeds it. */
    SEEDED,

    /** The workspace's data was downloaded as this device's database: the app must restart ([SyncPlatform.restart]). */
    JOINED,
}

/** This device's data would be replaced by the server's: the user must confirm first. */
class ReplaceNeededException(message: String) : Exception(message)

/**
 * Connects one install to a sync server and keeps it in sync (docs/10-server.md 6, 7.2): pairing
 * with a code, seeding or joining, background sync, device list, disconnecting. Never blocks the
 * UI: everything is suspend and [status] is a flow. The local database stays complete and usable
 * whatever the network does.
 *
 * Background sync ([start]): about every [pollMs] it looks at the outbox and syncs when changes
 * wait (so writes are sent a few seconds after they are made), at least every [idleMs] to pull
 * what others did, at once on [kick] (app start or return to the foreground), and with growing
 * pauses while the server cannot be reached. A refusal stops it until the user acts.
 */
class SyncManager(
    private val database: OpenBillDatabase,
    private val store: SyncStore,
    private val platform: SyncPlatform,
    private val scope: CoroutineScope,
    private val pollMs: Long = 2_000,
    private val idleMs: Long = 60_000,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val outbox = SyncOutbox(database)
    private val lock = Mutex()
    private var http: HttpClient? = null
    private var transport: HttpSyncTransport? = null
    private var client: SyncClient? = null
    private var loop: Job? = null

    @Volatile
    private var kicked = false

    private val state = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> get() = state

    init {
        val saved = Saved.parse(store.read())
        state.value = SyncStatus(
            connection = saved.connection,
            phase = if (saved.connection == null) SyncStatus.Phase.OFF else SyncStatus.Phase.IDLE,
            lastSyncAt = saved.lastSyncAt,
            rejected = saved.rejected,
            skipMetered = saved.skipMetered,
        )
    }

    /** Starts the background loop (once). Call when the app opens its database. */
    fun start() {
        if (loop != null) return
        loop = scope.launch {
            var lastAttempt = 0L
            var failures = 0
            while (isActive) {
                delay(pollMs)
                if (state.value.connection == null) continue
                val pending = runCatching { outbox.size() }.getOrDefault(0)
                if (pending != state.value.pending) state.update { it.copy(pending = pending) }
                if (state.value.phase == SyncStatus.Phase.ATTENTION) continue
                val t = now()
                val due = kicked || pending > 0 || t - lastAttempt >= idleMs
                val pause = if (failures > 0) minOf(5_000L shl minOf(failures, 6), 300_000L) else pollMs
                if (!due || t - lastAttempt < pause) continue
                if (state.value.skipMetered && platform.isMetered()) continue
                kicked = false
                lastAttempt = t
                syncNow()
                failures = if (state.value.phase == SyncStatus.Phase.IDLE && state.value.pending == 0L) 0 else failures + 1
            }
        }
    }

    /** Whether the screen offers "skip background sync on mobile data". */
    val canSkipMetered: Boolean get() = platform.knowsMeteredNetworks

    /** This device's name as the server lists it. */
    val deviceName: String get() = platform.deviceName

    /** True when this device holds a business: connecting may replace it with the server's data. */
    suspend fun hasLocalData(): Boolean = outbox.hasBusinessData()

    /** After [ConnectResult.JOINED]: restarts the app (the desktop closes it) on the server's data. */
    fun restartApp() = platform.restart()

    /** Sync at the next poll: the app came to the foreground or opened. */
    fun kick() {
        kicked = true
    }

    fun stop() {
        loop?.cancel()
        loop = null
    }

    fun setSkipMetered(skip: Boolean) {
        state.update { it.copy(skipMetered = skip) }
        save()
    }

    /**
     * Pairs with the server in [link] (a code from the owner or the server's admin) and joins its
     * workspace: an empty workspace is seeded from this device, one with data replaces this
     * device's data with it (section 6.6; the old file is kept, and [replaceLocal] says the user
     * agreed). [allowPlainHttp] is the user's explicit opt-in for an unencrypted address on their own network.
     */
    suspend fun connect(link: PairingLink, allowPlainHttp: Boolean = false, replaceLocal: Boolean = false): ConnectResult = lock.withLock {
        check(state.value.connection == null) { "This device is already connected; disconnect it first" }
        val url = PairingLink.checkServerUrl(link.url, allowPlainHttp)
        val fingerprint = link.fingerprint?.let { requireNotNull(PairingLink.normalizeFingerprint(it)) { "The certificate fingerprint is not a SHA-256 value" } }
        if (outbox.hasBusinessData() && !replaceLocal) {
            throw ReplaceNeededException("This device holds business data. If the server already has data, it replaces what is here (a safety copy is kept); if not, this device's data is uploaded.")
        }
        val deviceId = outbox.deviceId()
        val client = platform.httpClient(fingerprint)
        var redeemed: Redeemed? = null
        try {
            redeemed = HttpSyncTransport.redeem(client, url, link.code.trim(), deviceId, platform.deviceName, platform.platformName, OPENBILL_DATABASE_VERSION)
            val c = SyncConnection(url, fingerprint, allowPlainHttp, redeemed.workspaceId, redeemed.workspaceName, deviceId, redeemed.series, redeemed.refreshToken)
            val t = transportFor(client, c)
            if (!redeemed.seeded) {
                outbox.enable(redeemed.series)
                try {
                    t.seed(c.workspaceId, platform.liveCopy(database))
                } catch (e: Throwable) {
                    outbox.disable()
                    throw e
                }
                adopt(c, client, t)
                ConnectResult.SEEDED
            } else {
                val snapshot = t.snapshot(c.workspaceId)
                // The swap runs to its end even when the screen that asked for it goes away: half a join would leave
                // the new data without its connection. The connection is saved before the swap (the restarted app
                // finds it and carries on) but shown only after it, so the screen does not change under the user.
                withContext(NonCancellable) {
                    http = client
                    transport = t
                    this@SyncManager.client = null
                    save(c)
                    try {
                        platform.joinWithSnapshot(snapshot.database, deviceId, redeemed.series, snapshot.seq, snapshot.epoch, redeemed.deviceSeq)
                    } catch (e: Throwable) {
                        unlink()
                        throw e
                    }
                    stop() // the database handle is closed: nothing to sync until the app restarts
                    state.update { it.copy(connection = c, phase = SyncStatus.Phase.IDLE, message = null, lastSyncAt = null, pending = 0) }
                }
                ConnectResult.JOINED
            }
        } catch (e: Throwable) {
            // The code is spent: take the device off the server's list again, best effort.
            if (redeemed != null) {
                val spent = redeemed
                val cleanup = platform.httpClient(fingerprint)
                withTimeoutOrNull(5_000) { runCatching { HttpSyncTransport(url, spent.refreshToken, cleanup).revokeDevice(spent.workspaceId, deviceId) } }
                cleanup.close()
            }
            if (state.value.connection == null) client.close()
            throw e
        }
    }

    /** A new pairing code (valid ten minutes) for another device of this workspace. */
    suspend fun invite(): PairingLink {
        val c = requireNotNull(state.value.connection) { "Not connected" }
        val invite = transport().createPairing(c.workspaceId)
        return PairingLink(c.url, invite.code, c.workspaceId, (invite.fingerprint ?: c.fingerprint)?.let { PairingLink.normalizeFingerprint(it) })
    }

    /** Every device of the workspace, removed ones included. */
    suspend fun devices(): List<ServerDevice> =
        transport().devices(requireNotNull(state.value.connection) { "Not connected" }.workspaceId)

    /** Removes a device from the server: its sign-in ends at once. Removing this device disconnects it. */
    suspend fun revoke(deviceId: String) {
        val c = requireNotNull(state.value.connection) { "Not connected" }
        if (deviceId == c.deviceId) {
            disconnect()
            return
        }
        transport().revokeDevice(c.workspaceId, deviceId)
    }

    /** Sends and fetches changes now. Failures are in [status], not thrown. */
    suspend fun syncNow() = lock.withLock {
        val c = state.value.connection ?: return@withLock
        state.update { it.copy(phase = SyncStatus.Phase.SYNCING) } // the last problem stays visible until this sync settles it
        try {
            if (!outbox.isEnabled() || outbox.deviceId() != c.deviceId) {
                throw SyncRefusedException("This device's data no longer matches its connection (for example after restoring a backup). Disconnect it, then connect again.")
            }
            // A refusal is remembered by the client: after one, a manual retry starts clean with the latest token.
            val sync = client?.takeIf { it.refused == null } ?: newClient(c).also { client = it }
            val report = sync.sync()
            val unsent = outbox.size()
            val message = if (report.rejected > 0) "${report.rejected} change(s) were refused by the server; see the list below" else null
            state.update { it.copy(phase = SyncStatus.Phase.IDLE, lastSyncAt = now(), pending = unsent, message = message) }
            save()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncRefusedException) {
            set(SyncStatus.Phase.ATTENTION, e.message ?: "The server refused this device")
        } catch (e: SyncTransportException) {
            set(SyncStatus.Phase.OFFLINE, "The server cannot be reached: ${e.message?.removePrefix("Server unreachable: ")}")
        } catch (e: Exception) {
            set(SyncStatus.Phase.ATTENTION, e.message ?: e.toString())
        }
        val pending = runCatching { outbox.size() }.getOrDefault(state.value.pending)
        state.update { it.copy(pending = pending) }
    }

    /**
     * Ends the link; everything stays on this device. Unsent changes stay local (they are never
     * sent), and numbering carries on in this device's series. Returns the number of unsent changes dropped.
     */
    suspend fun disconnect(): Long = lock.withLock {
        val c = state.value.connection ?: return@withLock 0
        val unsent = outbox.size()
        withTimeoutOrNull(5_000) { runCatching { transport().revokeDevice(c.workspaceId, c.deviceId) } }
        outbox.disable()
        forget()
        unsent
    }

    fun dismissRejected(opId: String? = null) {
        state.update { s -> s.copy(rejected = if (opId == null) emptyList() else s.rejected.filterNot { it.opId == opId }) }
        save()
    }

    // --- internals ---

    private fun transportFor(client: HttpClient, c: SyncConnection) = HttpSyncTransport(c.url, c.refreshToken, client) { next ->
        // Rotation (section 7.1): the new token is saved before the old one is let go.
        state.update { s -> s.connection?.takeIf { it.deviceId == c.deviceId }?.let { s.copy(connection = it.copy(refreshToken = next)) } ?: s }
        save()
    }

    private fun newClient(c: SyncConnection): SyncClient =
        SyncClient(database, transport(), c.workspaceId).also { sync ->
            sync.onRejected = { ops ->
                state.update { it.copy(rejected = (it.rejected + ops).takeLast(MAX_REJECTED)) }
                save()
            }
        }

    private fun adopt(c: SyncConnection, client: HttpClient, t: HttpSyncTransport) {
        http = client
        transport = t
        this.client = null
        state.update { it.copy(connection = c, phase = SyncStatus.Phase.IDLE, message = null, lastSyncAt = null, pending = 0) }
        save()
    }

    private fun forget() {
        http?.close()
        unlink()
    }

    private fun unlink() {
        http = null
        transport = null
        client = null
        state.update { it.copy(connection = null, phase = SyncStatus.Phase.OFF, message = null, pending = 0, lastSyncAt = null) }
        save()
    }

    private fun set(phase: SyncStatus.Phase, message: String? = null) {
        state.update { it.copy(phase = phase, message = message) }
    }

    /** The server link of the saved connection, made on first use after a start. */
    private fun transport(): HttpSyncTransport {
        val c = requireNotNull(state.value.connection) { "Not connected" }
        return transport ?: transportFor(http ?: platform.httpClient(c.fingerprint).also { http = it }, c).also { transport = it }
    }

    private fun save(connection: SyncConnection? = state.value.connection) {
        val s = state.value
        store.write(if (connection == null && s.rejected.isEmpty() && !s.skipMetered) null else Saved(connection, s.lastSyncAt, s.rejected, s.skipMetered).toJson())
    }

    private class Saved(val connection: SyncConnection?, val lastSyncAt: Long?, val rejected: List<RejectedOp>, val skipMetered: Boolean) {
        fun toJson(): String = buildJsonObject {
            connection?.let { c ->
                put(
                    "connection",
                    buildJsonObject {
                        put("url", c.url)
                        c.fingerprint?.let { put("fingerprint", it) }
                        put("allowPlainHttp", c.allowPlainHttp)
                        put("workspaceId", c.workspaceId)
                        put("workspaceName", c.workspaceName)
                        put("deviceId", c.deviceId)
                        put("series", c.series)
                        put("refreshToken", c.refreshToken)
                    },
                )
            }
            lastSyncAt?.let { put("lastSyncAt", it) }
            put("skipMetered", skipMetered)
            put(
                "rejected",
                JsonArray(
                    rejected.map { r ->
                        buildJsonObject {
                            put("opId", r.opId)
                            put("entity", r.entity)
                            put("entityId", r.entityId)
                            r.action?.let { put("action", it) }
                            put("kind", r.kind)
                            r.reason?.let { put("reason", it) }
                            put("at", r.at)
                        }
                    },
                ),
            )
        }.toString()

        companion object {
            private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

            fun parse(text: String?): Saved {
                val o = runCatching { Json.parseToJsonElement(text ?: return Saved(null, null, emptyList(), false)).jsonObject }.getOrNull()
                    ?: return Saved(null, null, emptyList(), false)
                val connection = (o["connection"] as? JsonObject)?.let { c ->
                    runCatching {
                        SyncConnection(
                            c.str("url")!!, c.str("fingerprint"), c["allowPlainHttp"]?.jsonPrimitive?.booleanOrNull == true, c.str("workspaceId")!!,
                            c.str("workspaceName")!!, c.str("deviceId")!!, c.str("series")!!, c.str("refreshToken")!!,
                        )
                    }.getOrNull()
                }
                val rejected = runCatching {
                    o["rejected"]?.jsonArray?.map {
                        val r = it.jsonObject
                        RejectedOp(r.str("opId")!!, r.str("entity")!!, r.str("entityId")!!, r.str("action"), r.str("kind") ?: "upsert", r.str("reason"), r["at"]?.jsonPrimitive?.longOrNull ?: 0)
                    }
                }.getOrNull().orEmpty()
                return Saved(connection, o["lastSyncAt"]?.jsonPrimitive?.longOrNull, rejected, o["skipMetered"]?.jsonPrimitive?.booleanOrNull == true)
            }
        }
    }

    private companion object {
        const val MAX_REJECTED = 200
    }
}
