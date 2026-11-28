package app.openbill.core.sync

import androidx.room.useWriterConnection
import app.openbill.core.database.OpenBillDatabase
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The file work of [SyncPlatform] on Android and the desktop: [databaseFile] is the live
 * database, [keepDir] receives the safety copy made when a snapshot replaces it, [closeDatabase]
 * closes the app's database handle, and [restartApp] restarts (or closes) the app.
 */
open class JvmSyncPlatform(
    override val deviceName: String,
    override val platformName: String,
    private val databaseFile: File,
    private val keepDir: File,
    private val closeDatabase: () -> Unit,
    private val restartApp: () -> Unit,
    private val metered: (() -> Boolean)? = null,
    override val media: MediaFiles? = null,
) : SyncPlatform {
    override val knowsMeteredNetworks: Boolean get() = metered != null

    override fun isMetered(): Boolean = metered?.invoke() == true

    override suspend fun liveCopy(database: OpenBillDatabase): ByteArray = withContext(Dispatchers.IO) {
        val copy = File.createTempFile("openbill-seed", ".db", databaseFile.absoluteFile.parentFile)
        try {
            copy.delete()
            // VACUUM INTO writes a consistent copy of the whole database while the app keeps using it.
            database.useWriterConnection { c -> c.usePrepared("VACUUM INTO ?") { it.bindText(1, copy.path); it.step() } }
            copy.readBytes()
        } finally {
            copy.delete()
        }
    }

    override suspend fun joinWithSnapshot(snapshot: ByteArray, deviceId: String, series: String, cursor: Long, epoch: String, deviceSeq: Long): String = withContext(Dispatchers.IO) {
        val parent = databaseFile.absoluteFile.parentFile
        val staged = File(parent, databaseFile.name + ".join")
        staged.delete()
        try {
            staged.writeBytes(snapshot)
            // Everything that can fail on the snapshot happens before the live database is touched.
            SyncSnapshots.join(staged, deviceId, series, cursor, epoch, deviceSeq)
            keepDir.mkdirs()
            val kept = File(keepDir, "before-sync-join-${System.currentTimeMillis()}.db")
            closeDatabase()
            val sidecars = listOf("-wal", "-shm", "-journal").map { File(databaseFile.path + it) }
            try {
                if (databaseFile.exists()) move(databaseFile, kept)
                sidecars.filter { it.exists() }.forEach { move(it, File(kept.path + it.name.removePrefix(databaseFile.name))) }
                move(staged, databaseFile)
            } catch (e: Exception) {
                // Put the old database back: the app restarts on it unchanged.
                if (!databaseFile.exists() && kept.exists()) move(kept, databaseFile)
                sidecars.forEach { s -> File(kept.path + s.name.removePrefix(databaseFile.name)).takeIf { it.exists() }?.let { move(it, s) } }
                throw e
            }
            runCatching { Files.setPosixFilePermissions(kept.toPath(), PosixFilePermissions.fromString("rw-------")) }
            kept.path
        } finally {
            staged.delete()
        }
    }

    override fun restart() = restartApp()

    private fun move(from: File, to: File) {
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
}

/**
 * The apps' picture folder (`logos/`, shared by firm logo and signature and item photos): `<name>.png` and
 * `<name>-signature.png`. [manifestFile] lives outside it, so a backup of the folder does not carry sync's notes.
 */
class LogosMediaFiles(private val dir: File, private val manifestFile: File) : MediaFiles {
    private fun file(key: MediaKey): File {
        require(NAME.matches(key.name)) { "Not a picture name" }
        return File(dir, key.name + (if (key.signature) "-signature" else "") + ".png")
    }

    override suspend fun list(): List<MediaFile> = withContext(Dispatchers.IO) {
        if (!dir.isDirectory) return@withContext emptyList()
        // A folder that exists but cannot be read must not look empty: that would read as "every picture was deleted".
        val found = dir.listFiles() ?: throw java.io.IOException("Cannot read ${dir.path}")
        found.mapNotNull { f ->
            val base = f.name.removeSuffix(".png").takeIf { it != f.name && f.isFile } ?: return@mapNotNull null
            val signature = base.endsWith("-signature")
            val name = base.removeSuffix("-signature")
            if (NAME.matches(name)) MediaFile(MediaKey(name, signature), f.length(), f.lastModified()) else null
        }
    }

    override suspend fun read(key: MediaKey): ByteArray? = withContext(Dispatchers.IO) { file(key).takeIf { it.isFile }?.readBytes() }

    override suspend fun write(key: MediaKey, bytes: ByteArray): MediaFile = withContext(Dispatchers.IO) {
        val f = file(key)
        f.parentFile.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeBytes(bytes)
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING)
        MediaFile(key, f.length(), f.lastModified())
    }

    override suspend fun delete(key: MediaKey) {
        withContext(Dispatchers.IO) { file(key).delete() }
    }

    override fun manifest(): String? = manifestFile.takeIf { it.isFile }?.readText()

    override fun saveManifest(text: String) {
        manifestFile.absoluteFile.parentFile.mkdirs()
        val tmp = File(manifestFile.path + ".tmp")
        tmp.writeText(text)
        Files.move(tmp.toPath(), manifestFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    private companion object {
        val NAME = Regex("[A-Za-z0-9_-]{1,80}")
    }
}

/** [SyncStore] in one private file (mode 0600): it holds the device's refresh token. Written atomically. */
class FileSyncStore(private val file: File) : SyncStore {
    override fun read(): String? = file.takeIf { it.isFile }?.readText()?.ifBlank { null }

    override fun write(text: String?) {
        if (text == null) {
            file.delete()
            return
        }
        file.absoluteFile.parentFile.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(text)
        runCatching { Files.setPosixFilePermissions(tmp.toPath(), PosixFilePermissions.fromString("rw-------")) }
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
