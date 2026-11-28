package app.openbill.core.sync

import androidx.room.Transactor
import androidx.room.useReaderConnection
import app.openbill.core.database.DatabaseTransactionRunner
import app.openbill.core.database.OpenBillDatabase
import kotlin.time.Clock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * One picture of this device: [name] is the firm id (logo, [signature] for its signature) or
 * `item-<id>` (an item's photo), the same names the apps keep them under (`logos/<name>.png`).
 * A picture is one row of `attachments` with the id [rowId]; the row carries the picture's
 * `blob:sha256:<hex>` reference and the bytes travel as an attachment of the workspace.
 */
data class MediaKey(val name: String, val signature: Boolean = false) {
    val rowId: String get() = "img:$name" + if (signature) ":sig" else ""

    companion object {
        private val ROW = Regex("img:([A-Za-z0-9_-]{1,80})(:sig)?")

        /** The key of a row id, or null for anything that is not strictly one of ours (ids come from other devices and name files). */
        fun parse(rowId: String): MediaKey? = ROW.matchEntire(rowId)?.let { MediaKey(it.groupValues[1], it.groupValues[2].isNotEmpty()) }
    }
}

/** A picture file on this device. */
data class MediaFile(val key: MediaKey, val size: Long, val modified: Long)

/** The device's picture files, implemented by the app shells ([LogosMediaFiles] on Android and the desktop). */
interface MediaFiles {
    suspend fun list(): List<MediaFile>
    suspend fun read(key: MediaKey): ByteArray?

    /** Writes atomically (a half-written picture is never visible). */
    suspend fun write(key: MediaKey, bytes: ByteArray): MediaFile
    suspend fun delete(key: MediaKey)

    /** What [SyncMedia] last reconciled, kept outside the picture folder so backups do not carry it. */
    fun manifest(): String?
    fun saveManifest(text: String)
}

/**
 * Pictures between this device and the workspace (docs/10-server.md 6.2.2 d, S1c): firm logo and
 * signature, item photos. The apps keep them as files, so the sync state is a three-way compare
 * of what is on disk (L), what the workspace's `attachments` row says (R) and what the two last
 * agreed on (M, the manifest, with each file's size and time so unchanged files are not hashed again):
 *
 * - L = R: nothing to do.
 * - only this device changed (L differs from M, R is M or missing): write or delete the row, an
 *   ordinary op that reaches the others like any other change.
 * - only the workspace changed: fetch the blob and replace the file, or delete the file when the row went.
 * - both changed: this device's picture wins and its row goes out later (last writer by server order).
 * - never agreed (M missing) and both exist: the workspace's picture wins; a device does not overwrite
 *   an established picture just because it has an older file.
 *
 * The bytes are sent before the ops that mention them ([upload]) and fetched after ([download]); a
 * picture whose blob is not there yet (or whose download failed) simply shows its placeholder and is
 * tried again at the next sync. A file is only ever stored under the hash of its own bytes, and a
 * row id names a file only if it is strictly `img:<name>[:sig]` (rows come from other devices).
 * ponytail: whole pictures are held in memory (a few hundred KB each; 8 MB at most); one blob per request.
 */
class SyncMedia(
    private val database: OpenBillDatabase,
    private val files: MediaFiles,
    private val blobs: BlobTransport,
    private val workspaceId: String,
    private val deviceId: String,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private class Entry(val sha: String, val size: Long, val modified: Long)

    private class Row(val sha: String)

    private var manifest: MutableMap<String, Entry>? = null
    private val onServer = HashSet<String>()
    private val refused = HashSet<String>()
    private val ignored = HashMap<String, Pair<Long, Long>>()
    private val toFetch = LinkedHashMap<String, String>()
    private var unsent = 0
    private var changes = 0

    /** Pictures still to be sent or fetched; they show a placeholder until then. */
    val waiting: Int get() = toFetch.size + unsent

    /** The last reason a picture could not move (too large, refused), in words; null when all went through. */
    var problem: String? = null
        private set

    /** True once since the last call when a picture file on this device was replaced or removed by a sync (the screens redraw). */
    fun takeChanges(): Boolean = (changes > 0).also { changes = 0 }

    private fun entries(): MutableMap<String, Entry> = manifest ?: parseManifest(files.manifest()).also { manifest = it }

    /** Compares disk and rows (see the class doc): local pictures become rows, remote ones are queued for [download]. */
    suspend fun reconcile() {
        problem = null
        val rows = readRows()
        val onDisk = files.list().associateBy { it.key.rowId }
        val known = entries()
        toFetch.clear()
        for (id in rows.keys + onDisk.keys + known.keys) {
            val key = MediaKey.parse(id) ?: continue
            val file = onDisk[id]
            val m = known[id]
            if (file != null && m == null && ignored[id] == (file.size to file.modified)) continue
            if (file != null && file.size > MAX_BYTES) {
                problem = "A picture is over ${MAX_BYTES shr 20} MB and stays on this device"
                continue
            }
            val local = file?.let { f -> if (m != null && m.size == f.size && m.modified == f.modified) m.sha else files.read(key)?.let(::sha256Hex) }
            val remote = rows[id]?.sha
            when {
                local == remote -> if (local == null) known.remove(id) else if (m == null || m.sha != local) known[id] = Entry(local, file!!.size, file.modified)
                local != null && remote == null ->
                    if (m != null && local == m.sha) {
                        // The workspace dropped the picture and this device had nothing newer.
                        files.delete(key)
                        known.remove(id)
                        changes++
                    } else if (writeRow(key, local, file!!.size)) {
                        known[id] = Entry(local, file.size, file.modified)
                    } else {
                        ignored[id] = file.size to file.modified // a file of no firm or item here (left over); not looked at again until it changes
                    }
                local == null && remote != null ->
                    if (m != null && m.sha == remote) {
                        deleteRow(id)
                        known.remove(id)
                    } else {
                        toFetch[id] = remote
                    }
                local != null && remote != null ->
                    if (m != null && local != m.sha && writeRow(key, local, file!!.size)) {
                        known[id] = Entry(local, file.size, file.modified)
                    } else {
                        toFetch[id] = remote
                    }
            }
        }
        save()
    }

    /** Sends the bytes of every picture row this device holds and the workspace lacks. Call before pushing the rows. */
    suspend fun upload() {
        val known = entries()
        val candidates = readRows().filter { (id, row) -> known[id]?.sha == row.sha && row.sha !in onServer && row.sha !in refused }
        unsent = 0
        if (candidates.isEmpty()) return
        val byHash = candidates.entries.groupBy({ it.value.sha }, { it.key })
        for (chunk in byHash.keys.chunked(MISSING_PER_CALL)) {
            val missing = blobs.missingBlobs(workspaceId, chunk)
            onServer += chunk.filter { it !in missing }
            for (sha in chunk.filter { it in missing }) {
                val key = byHash.getValue(sha).firstNotNullOfOrNull { MediaKey.parse(it) } ?: continue
                val bytes = files.read(key)
                if (bytes == null || sha256Hex(bytes) != sha) {
                    unsent++ // changed since the last look: the next reconcile settles it
                    continue
                }
                try {
                    blobs.putBlob(workspaceId, sha, bytes)
                    onServer += sha
                } catch (e: SyncSignedOutException) {
                    throw e
                } catch (e: SyncRefusedException) {
                    refused += sha // too large, or the workspace's space is used up: not retried every sync
                    problem = "A picture was not accepted by the server: ${e.message}"
                }
            }
        }
    }

    /** Fetches the pictures the workspace has and this device lacks; those not uploaded yet wait. Call after pulling the rows. */
    suspend fun download() {
        if (toFetch.isEmpty()) return
        val known = entries()
        for ((id, sha) in toFetch.entries.toList()) {
            val key = MediaKey.parse(id) ?: continue
            val bytes = try {
                blobs.getBlob(workspaceId, sha) ?: continue
            } catch (e: SyncSignedOutException) {
                throw e
            } catch (e: SyncRefusedException) {
                problem = "A picture could not be fetched: ${e.message}"
                continue
            }
            if (bytes.size > MAX_BYTES || sha256Hex(bytes) != sha) {
                problem = "A picture from the server was damaged and was not used"
                continue
            }
            val file = files.write(key, bytes)
            known[id] = Entry(sha, file.size, file.modified)
            toFetch.remove(id)
            changes++
        }
        save()
    }

    // --- rows ---

    private suspend fun readRows(): Map<String, Row> = database.useReaderConnection { c ->
        c.usePrepared("SELECT id, sha256 FROM attachments WHERE id LIKE 'img:%' AND deletedAt IS NULL") { s ->
            buildMap { while (s.step()) put(s.getText(0), Row(s.getText(1))) }
        }
    }

    /** The firm a picture belongs to: itself for a firm's logo and signature, the item's firm for a photo; null when it is not here. */
    private suspend fun firmOf(key: MediaKey): String? = database.useReaderConnection { c ->
        val item = key.name.startsWith("item-")
        c.usePrepared(if (item) "SELECT firmId FROM items WHERE id = ?" else "SELECT id FROM firms WHERE id = ?") { s ->
            s.bindText(1, if (item) key.name.removePrefix("item-") else key.name)
            if (s.step()) s.getText(0) else null
        }
    }

    private suspend fun writeRow(key: MediaKey, sha: String, size: Long): Boolean {
        val firm = firmOf(key) ?: return false
        val item = key.name.startsWith("item-")
        val at = now()
        DatabaseTransactionRunner(database).writeWith("media.save") { c: Transactor ->
            c.usePrepared(
                "INSERT INTO attachments (id, firmId, entityType, entityId, fileName, mimeType, sizeBytes, storagePath, sha256, createdAt, updatedAt, deletedAt, revision, originDeviceId) " +
                    "VALUES (?1, ?2, ?3, ?4, ?5, 'image/png', ?6, ?7, ?8, ?9, ?9, NULL, 0, ?10) " +
                    "ON CONFLICT (id) DO UPDATE SET firmId = excluded.firmId, sizeBytes = excluded.sizeBytes, storagePath = excluded.storagePath, sha256 = excluded.sha256, " +
                    "updatedAt = excluded.updatedAt, deletedAt = NULL, revision = attachments.revision + 1, originDeviceId = excluded.originDeviceId",
            ) { s ->
                s.bindText(1, key.rowId)
                s.bindText(2, firm)
                s.bindText(3, if (item) "item" else "firm")
                s.bindText(4, if (item) key.name.removePrefix("item-") else key.name)
                s.bindText(5, if (key.signature) "signature.png" else if (item) "photo.png" else "logo.png")
                s.bindLong(6, size)
                s.bindText(7, BLOB + sha)
                s.bindText(8, sha)
                s.bindLong(9, at)
                s.bindText(10, deviceId)
                s.step()
            }
        }
        return true
    }

    private suspend fun deleteRow(id: String) {
        DatabaseTransactionRunner(database).writeWith("media.delete") { c: Transactor ->
            c.usePrepared("DELETE FROM attachments WHERE id = ?") { s ->
                s.bindText(1, id)
                s.step()
            }
        }
    }

    // --- manifest ---

    private fun save() {
        files.saveManifest(
            buildJsonObject {
                entries().forEach { (id, e) ->
                    put(id, buildJsonObject { put("sha", e.sha); put("size", e.size); put("modified", e.modified) })
                }
            }.toString(),
        )
    }

    private fun parseManifest(text: String?): MutableMap<String, Entry> {
        val out = LinkedHashMap<String, Entry>()
        val o = runCatching { Json.parseToJsonElement(text ?: return out).jsonObject }.getOrNull() ?: return out
        for ((id, v) in o) {
            val e = (v as? JsonObject) ?: continue
            val sha = (e["sha"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: continue
            out[id] = Entry(sha, e["size"]?.jsonPrimitive?.longOrNull ?: -1, e["modified"]?.jsonPrimitive?.longOrNull ?: -1)
        }
        return out
    }

    companion object {
        const val BLOB = "blob:sha256:"

        /** A picture is a PNG of at most a few hundred KB; this is a ceiling for damaged or hostile input. */
        const val MAX_BYTES = 8L shl 20
        private const val MISSING_PER_CALL = 500
    }
}
