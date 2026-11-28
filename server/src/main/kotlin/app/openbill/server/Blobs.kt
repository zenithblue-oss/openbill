package app.openbill.server

import app.openbill.core.sync.SyncServer
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Content-addressed attachments of each workspace (docs/10-server.md section 3):
 * `<data-dir>/workspaces/<workspace>/attachments/<sha256>`. A blob is stored only if its bytes
 * hash to the name it is uploaded under, so a device can never plant other content under a
 * known reference; the same bytes uploaded twice are one file. Workspaces never share a folder.
 * ponytail: no garbage collection of blobs no row refers to any more, and the quota is a plain
 * directory sum per upload; a counter and an unreferenced-blob sweep belong with S1d's backups.
 */
class BlobStore(private val workspaces: File) {
    class TooLarge(val limit: Long) : Exception("Too large")
    class OverQuota : Exception("Over quota")
    class HashMismatch : Exception("Hash mismatch")

    private fun dir(workspace: String): File {
        require(SyncServer.ID.matches(workspace)) { "Bad workspace id" }
        return File(workspaces, "$workspace/attachments")
    }

    fun file(workspace: String, sha: String): File {
        require(SHA.matches(sha)) { "A blob is named by its lowercase SHA-256" }
        return File(dir(workspace), sha)
    }

    fun exists(workspace: String, sha: String): Boolean = file(workspace, sha).isFile

    /** The members of [shas] this workspace does not hold yet. */
    fun missing(workspace: String, shas: Collection<String>): List<String> = shas.distinct().filterNot { exists(workspace, it) }

    fun used(workspace: String): Long = dir(workspace).listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }?.sumOf { it.length() } ?: 0

    /**
     * Stores the bytes from [body] as blob [sha]: false when it was already there (nothing is read),
     * true when stored. Reads at most [max] bytes, holds nothing in memory, and refuses (leaving no
     * file) a body over [max] ([TooLarge]), one that would take the workspace past [quota]
     * ([OverQuota]) or one whose hash is not [sha] ([HashMismatch]).
     */
    suspend fun put(workspace: String, sha: String, body: ByteReadChannel, max: Long, quota: Long): Boolean {
        val target = file(workspace, sha)
        if (target.isFile) return false
        val dir = target.parentFile.apply { mkdirs() }
        val tmp = File.createTempFile("upload-", ".tmp", dir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0L
            tmp.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = body.readAvailable(buffer)
                    if (n < 0) break
                    size += n
                    if (size > max) throw TooLarge(max)
                    digest.update(buffer, 0, n)
                    out.write(buffer, 0, n)
                }
            }
            if (digest.digest().joinToString("") { "%02x".format(it) } != sha) throw HashMismatch()
            if (used(workspace) + size > quota) throw OverQuota()
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            return true
        } finally {
            tmp.delete()
        }
    }

    companion object {
        val SHA = Regex("[0-9a-f]{64}")
    }
}
