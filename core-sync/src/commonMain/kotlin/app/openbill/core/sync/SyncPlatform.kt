package app.openbill.core.sync

import app.openbill.core.database.OpenBillDatabase
import io.ktor.client.HttpClient

/**
 * What the sync manager needs from the app shell (Android, desktop): this device's name, a
 * network client, and the file work of joining a workspace from a snapshot (section 6.6).
 */
interface SyncPlatform {
    /** Shown in the server's device list, e.g. "Lenovo TB336FU" or the computer's name. */
    val deviceName: String

    /** `android`, `linux`, `windows` or `macos`. */
    val platformName: String

    /** True where [isMetered] is known (Android): the screen then offers "skip background sync on mobile data". */
    val knowsMeteredNetworks: Boolean get() = false

    /** True on a metered connection (mobile data): background sync may be told to wait. */
    fun isMetered(): Boolean = false

    /** The client for a server whose self-signed certificate has [fingerprint] (pinned), or normal CA validation when null. */
    fun httpClient(fingerprint: String?): HttpClient = syncHttpClient(fingerprint)

    /** The device's picture files (firm logo and signature, item photos), synced as attachments; null where there are none. */
    val media: MediaFiles? get() = null

    /** A consistent copy of the live database, to seed an empty workspace (the app keeps running). */
    suspend fun liveCopy(database: OpenBillDatabase): ByteArray

    /**
     * Replaces the live database with [snapshot] as this install: its [deviceId], recording in
     * [series], pulling after [cursor] in [epoch], numbering its new ops after [deviceSeq] (the last the server holds from it). The old database is kept as a safety copy (its
     * path is returned). The app must be restarted afterwards ([restart]); until then it has no database.
     */
    suspend fun joinWithSnapshot(snapshot: ByteArray, deviceId: String, series: String, cursor: Long, epoch: String, deviceSeq: Long): String

    /** Closes the app and starts it again (desktop: closes it; the user starts it). */
    fun restart()
}

/** An HTTP client for the sync server; pins the server's self-signed certificate when [fingerprint] is given. */
expect fun syncHttpClient(fingerprint: String?): HttpClient

/** Lowercase hex SHA-256 of [bytes]: the name of an attachment. */
expect fun sha256Hex(bytes: ByteArray): String

/** Where the manager keeps its small state (connection and token, review list) between runs; one text value. */
interface SyncStore {
    fun read(): String?
    fun write(text: String?)
}
