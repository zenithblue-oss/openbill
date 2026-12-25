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
import kotlinx.coroutines.flow.first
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

/** A server backup downloaded by [SyncManager.downloadServerBackup]: an OpenBill app backup file under a suggested [fileName]. */
class ServerBackupFile(val fileName: String, val bytes: ByteArray)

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

/**
 * The workspace this device left without forgetting it ([SyncManager.disconnect] with its changes kept): the
 * device keeps its identity, number series and unsent changes, so connecting to the same workspace again
 * sends them and carries on in the same series (docs/10-server.md 6.6).
 */
data class LeftWorkspace(val workspaceId: String, val workspaceName: String, val deviceId: String, val series: String, val at: Long)

/** What the sync screen shows. */
data class SyncStatus(
    val connection: SyncConnection? = null,
    val phase: Phase = Phase.OFF,
    val lastSyncAt: Long? = null,
    /** Local changes not yet accepted by the server (also counted while the device is disconnected with its changes kept). */
    val pending: Long = 0,
    /** The last problem, in words for the user; null when the last sync went through. */
    val message: String? = null,
    /** Changes of this device the server refused, for the user to review. */
    val rejected: List<RejectedOp> = emptyList(),
    val skipMetered: Boolean = false,
    /** Set while the device is disconnected but still keeps its changes for the workspace it left. */
    val left: LeftWorkspace? = null,
    /** Why the server ended this device's sign-in; set together with [Phase.ATTENTION]. */
    val signedOut: SignedOut? = null,
    /** Pictures still being sent or fetched; until then they show a placeholder. */
    val mediaWaiting: Int = 0,
    /** Why a picture could not move, in words; null when none is stuck. */
    val mediaProblem: String? = null,
) {
    /** The server signed this device out: [REMOVED] by the owner, or [REUSED] because its sign-in was copied and used twice. */
    enum class SignedOut { REMOVED, REUSED }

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

    /** This device had left the same workspace with its changes kept: they are sent now and its numbering carries on. Nothing was replaced. */
    RESUMED,
}

/**
 * This device's data would be replaced by the server's: the user must confirm first. [codeSpent]
 * when the pairing code has already been used up finding that out (it was for another workspace
 * than the one this device left): a new code is needed after confirming.
 */
class ReplaceNeededException(message: String, val codeSpent: Boolean = false) : Exception(message)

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

    /** Told when a sync fails, once until the problem changes (offline, every retry fails the same way). */
    @Volatile
    var onError: (Throwable) -> Unit = {}

    private val state = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> get() = state

    private var mediaSync: SyncMedia? = null
    private val mediaTick = MutableStateFlow(0)

    /** Counts up whenever a sync replaced or removed a picture file here: screens showing pictures redraw on it. */
    val mediaVersion: StateFlow<Int> get() = mediaTick

    init {
        val saved = Saved.parse(store.read())
        state.value = SyncStatus(
            connection = saved.connection,
            phase = if (saved.connection == null) SyncStatus.Phase.OFF else SyncStatus.Phase.IDLE,
            lastSyncAt = saved.lastSyncAt,
            rejected = saved.rejected,
            skipMetered = saved.skipMetered,
            left = saved.left,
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
                if (state.value.connection == null) {
                    // Disconnected with the changes kept: they are still counted, but nothing is sent.
                    if (state.value.left != null) {
                        val kept = runCatching { outbox.size() }.getOrDefault(0)
                        if (kept != state.value.pending) state.update { it.copy(pending = kept) }
                    }
                    continue
                }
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
        // A device that left a workspace with its changes kept and is now paired to that same workspace again sends them
        // and replaces nothing; any other workspace is a join from a snapshot (with a safety copy).
        val left = state.value.left?.takeIf { outbox.isEnabled() && outbox.deviceId() == it.deviceId }
        val mayResume = left != null && (link.workspaceId == null || link.workspaceId == left.workspaceId)
        if (outbox.hasBusinessData() && !replaceLocal && !mayResume) {
            throw ReplaceNeededException("This device holds business data. If the server already has data, it replaces what is here (a safety copy is kept); if not, this device's data is uploaded.")
        }
        val deviceId = outbox.deviceId()
        val client = platform.httpClient(fingerprint)
        var redeemed: Redeemed? = null
        try {
            redeemed = HttpSyncTransport.redeem(client, url, link.code.trim(), deviceId, platform.deviceName, platform.platformName, OPENBILL_DATABASE_VERSION)
            val c = SyncConnection(url, fingerprint, allowPlainHttp, redeemed.workspaceId, redeemed.workspaceName, deviceId, redeemed.series, redeemed.refreshToken)
            val t = transportFor(client, c)
            val resume = left != null && redeemed.seeded && redeemed.workspaceId == left.workspaceId && redeemed.series == left.series &&
                database.syncDao().state()?.series == left.series
            if (resume) {
                // Same workspace, same identity and series: the kept changes go out with the next sync, after the pull.
                adopt(c, client, t)
                kicked = true
                ConnectResult.RESUMED
            } else if (mayResume && !replaceLocal && outbox.hasBusinessData()) {
                // The code was for another workspace than the one this device left: only now is that known, and the code is used up.
                throw ReplaceNeededException(
                    "This code is for ${redeemed.workspaceName}, not for the workspace this device left (${left?.workspaceName}). Connecting to it replaces this device's data " +
                        "(a safety copy is kept) and drops its unsent changes. The code has been used up: ask for a new one, then confirm the replacement.",
                    codeSpent = true,
                )
            } else if (!redeemed.seeded) {
                if (outbox.isEnabled()) outbox.disable() // changes kept from an earlier connection are in the data about to be uploaded
                outbox.chooseForRecurring() // before recording starts, so the choice is part of the uploaded data
                outbox.enable(redeemed.series)
                resetMedia()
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
                    state.update { it.copy(left = null, signedOut = null) } // the joined data starts a new history: nothing is kept for the old one
                    resetMedia()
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

    /**
     * The server's copy of this workspace as an OpenBill app backup file with its pictures (S1d; owner only, the server
     * refuses anyone else). Save it, then use Restore from backup to open it as a standalone, unsynced business.
     */
    suspend fun downloadServerBackup(): ServerBackupFile {
        val c = requireNotNull(state.value.connection) { "Not connected" }
        val slug = c.workspaceName.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).ifBlank { "workspace" }
        // ponytail: the date is UTC (no date library in common code); just a label, so late-night IST shows the day before.
        val day = Clock.System.now().toString().take(10).replace("-", "")
        return ServerBackupFile("server-backup-$slug-$day.openbill.zip", transport().exportBackup(c.workspaceId))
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

    /**
     * Whether this device may make the recurring invoices now (docs/10-server.md 6.5). Standalone: yes. Connected: only the
     * chosen device, and only after a sync that began now, so a choice made elsewhere while it was away is known; waits
     * for that sync as long as it takes. Disconnected with its changes kept: no, they still belong to the workspace.
     */
    suspend fun makesRecurring(): Boolean {
        if (!outbox.makesRecurring()) return false
        if (!outbox.isEnabled()) return true
        val from = now()
        kick()
        state.first { it.connection == null || (it.lastSyncAt ?: 0) >= from }
        return state.value.connection != null && outbox.makesRecurring()
    }

    /** The one of [devices] that makes the recurring invoices; null when it was removed or disconnected, so that none does. */
    suspend fun recurringDevice(devices: List<ServerDevice>): ServerDevice? {
        val chosen = outbox.recurringDevice()
        return devices.firstOrNull { it.revokedAt == null && if (chosen != null) it.id == chosen else it.series == SyncOutbox.RECURRING_DEFAULT_SERIES }
    }

    /** Moves the recurring invoices to this device; false while the server has not accepted it yet. */
    suspend fun makeRecurringHere(): Boolean {
        outbox.chooseForRecurring()
        syncNow()
        return outbox.makesRecurring()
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
            // Pictures: new local ones become rows and their bytes go up first, so the rows never run ahead of the files.
            val pictures = mediaSync ?: platform.media?.let { SyncMedia(database, it, transport(), c.workspaceId, c.deviceId) }?.also { mediaSync = it }
            pictures?.reconcile()
            pictures?.upload()
            val report = sync.sync()
            pictures?.reconcile()
            pictures?.download()
            if (pictures?.takeChanges() == true) mediaTick.update { it + 1 }
            val unsent = outbox.size()
            val message = if (report.rejected > 0) "${report.rejected} change(s) were refused by the server; see the list below" else null
            state.update {
                it.copy(
                    phase = SyncStatus.Phase.IDLE, lastSyncAt = now(), pending = unsent, message = message, signedOut = null,
                    mediaWaiting = pictures?.waiting ?: 0, mediaProblem = pictures?.problem,
                )
            }
            save()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncSignedOutException) {
            state.update { it.copy(signedOut = if (e.reused) SyncStatus.SignedOut.REUSED else SyncStatus.SignedOut.REMOVED) }
            failed(e, SyncStatus.Phase.ATTENTION, e.message ?: "The server signed this device out")
        } catch (e: SyncRefusedException) {
            failed(e, SyncStatus.Phase.ATTENTION, e.message ?: "The server refused this device")
        } catch (e: SyncTransportException) {
            failed(e, SyncStatus.Phase.OFFLINE, "The server cannot be reached: ${e.message?.removePrefix("Server unreachable: ")}")
        } catch (e: Exception) {
            failed(e, SyncStatus.Phase.ATTENTION, e.message ?: e.toString())
        }
        val pending = runCatching { outbox.size() }.getOrDefault(state.value.pending)
        state.update { it.copy(pending = pending) }
    }

    /**
     * Ends the link; everything stays on this device and it works on its own again, numbering on in
     * its series. Unsent changes are the user's choice ([keepChanges], on by default): kept, they are
     * sent when this device connects to the same workspace again (the device keeps its identity and
     * series, so nothing is numbered twice, and changes the server refuses are listed for review); dropped,
     * the device forgets the workspace and a later connection starts from the server's data. Returns
     * the number of unsent changes.
     */
    suspend fun disconnect(keepChanges: Boolean = true): Long = lock.withLock {
        val c = state.value.connection ?: return@withLock 0
        val unsent = outbox.size()
        withTimeoutOrNull(5_000) { runCatching { transport().revokeDevice(c.workspaceId, c.deviceId) } }
        val keep = keepChanges && outbox.isEnabled()
        if (!keep) outbox.disable()
        forget(if (keep) LeftWorkspace(c.workspaceId, c.workspaceName, c.deviceId, c.series, now()) else null)
        unsent
    }

    /** Whether this device is connected, or disconnected with changes it still keeps for a workspace. */
    suspend fun isLinked(): Boolean = state.value.connection != null || state.value.left != null || outbox.isEnabled()

    /**
     * Leaves sync completely, for anything that replaces or removes this device's data under it (restoring a
     * backup, deleting a business): the device is removed from the server's list (best effort), recording stops,
     * and unsent changes and the kept workspace are dropped. The data stays; connecting again later joins from
     * the server's data (with a safety copy). Returns the number of unsent changes dropped.
     */
    suspend fun leave(): Long = lock.withLock {
        val c = state.value.connection
        val unsent = runCatching { outbox.size() }.getOrDefault(0)
        if (c != null) withTimeoutOrNull(5_000) { runCatching { transport().revokeDevice(c.workspaceId, c.deviceId) } }
        outbox.disable()
        forget(null)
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
        mediaSync = null
        state.update { it.copy(connection = c, phase = SyncStatus.Phase.IDLE, message = null, lastSyncAt = null, pending = 0, left = null, signedOut = null, mediaWaiting = 0, mediaProblem = null) }
        save()
    }

    /** Unlinks; [left] is the workspace whose unsent changes the device keeps, or null when it forgets everything. */
    private fun forget(left: LeftWorkspace? = null) {
        http?.close()
        if (left == null) resetMedia()
        unlink(left)
    }

    /**
     * Forgets what the picture sync last agreed on. It belongs to one history of one data set: after a restore, a
     * delete or a join the files and rows may be other ones, and a stale agreement would read a missing file as
     * "deleted here" and delete the picture for every device.
     */
    private fun resetMedia() {
        mediaSync = null
        runCatching { platform.media?.saveManifest("{}") }
    }

    private fun unlink(left: LeftWorkspace? = null) {
        http = null
        transport = null
        client = null
        mediaSync = null
        state.update {
            it.copy(
                connection = null, phase = SyncStatus.Phase.OFF, message = null, pending = if (left != null) it.pending else 0, lastSyncAt = null,
                left = left, signedOut = null, mediaWaiting = 0, mediaProblem = null,
            )
        }
        save()
    }

    private fun failed(e: Throwable, phase: SyncStatus.Phase, message: String) {
        if (state.value.message != message) onError(e)
        set(phase, message)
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
        store.write(if (connection == null && s.rejected.isEmpty() && !s.skipMetered && s.left == null) null else Saved(connection, s.lastSyncAt, s.rejected, s.skipMetered, s.left).toJson())
    }

    private class Saved(val connection: SyncConnection?, val lastSyncAt: Long?, val rejected: List<RejectedOp>, val skipMetered: Boolean, val left: LeftWorkspace? = null) {
        fun toJson(): String = buildJsonObject {
            left?.let { l ->
                put(
                    "left",
                    buildJsonObject {
                        put("workspaceId", l.workspaceId)
                        put("workspaceName", l.workspaceName)
                        put("deviceId", l.deviceId)
                        put("series", l.series)
                        put("at", l.at)
                    },
                )
            }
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
                val left = (o["left"] as? JsonObject)?.let { l ->
                    runCatching { LeftWorkspace(l.str("workspaceId")!!, l.str("workspaceName")!!, l.str("deviceId")!!, l.str("series")!!, l["at"]?.jsonPrimitive?.longOrNull ?: 0) }.getOrNull()
                }
                return Saved(connection, o["lastSyncAt"]?.jsonPrimitive?.longOrNull, rejected, o["skipMetered"]?.jsonPrimitive?.booleanOrNull == true, left)
            }
        }
    }

    private companion object {
        const val MAX_REJECTED = 200
    }
}
