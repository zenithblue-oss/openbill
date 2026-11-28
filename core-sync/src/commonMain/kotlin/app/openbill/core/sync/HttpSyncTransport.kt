package app.openbill.core.sync

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull

/** A pairing code from [HttpSyncTransport.createPairing]; [fingerprint] is set for a self-signed server. */
data class PairingInvite(val code: String, val expiresAt: Long, val fingerprint: String?)

/** A device as the server lists it; [revokedAt] is set once removed. */
data class ServerDevice(val id: String, val name: String, val platform: String, val series: String, val lastSeenAt: Long, val revokedAt: Long?)

/** A redeemed pairing code: the workspace joined, whether it holds data, this device's number series and session. */
data class Redeemed(val workspaceId: String, val workspaceName: String, val seeded: Boolean, val series: String, val refreshToken: String, val deviceSeq: Long = 0)

/**
 * [SyncTransport] over the server's HTTP API (docs/10-server.md 6.3, 8). Signs in with a
 * long-lived [refreshToken] for short-lived access tokens, renewed on 401. Link failures and 5xx/429
 * are [SyncTransportException] (retried by [SyncClient]); a refusal (403/404/409, a revoked sign-in)
 * is [SyncRefusedException]. [client] carries TLS settings (certificate pinning from pairing).
 *
 * The server rotates the refresh token on every renewal (section 7.1): [onRefreshToken] must store
 * the new one durably before it returns; until then the old one still renews.
 */
class HttpSyncTransport(
    baseUrl: String,
    refreshToken: String,
    private val client: HttpClient,
    private val onRefreshToken: suspend (String) -> Unit = {},
) : SyncTransport, BlobTransport {
    private val base = baseUrl.trimEnd('/')
    private val lock = Mutex()
    private var access: String? = null
    private var refreshToken: String = refreshToken

    /** A one-time code for another device to join [workspaceId] (owner only). */
    suspend fun createPairing(workspaceId: String, series: String? = null): PairingInvite {
        val body = JsonObject(series?.let { mapOf("series" to JsonPrimitive(it)) }.orEmpty()).toString()
        val o = Json.parseToJsonElement(call(HttpMethod.Post, "/api/v1/workspaces/$workspaceId/pairing-invitations", body).bodyAsText()).jsonObject
        return PairingInvite(o.str("code")!!, o.getValue("expiresAt").jsonPrimitive.long, o.str("fingerprint"))
    }

    /** The workspace's paired devices, revoked ones included (owner only). */
    suspend fun devices(workspaceId: String): List<ServerDevice> =
        Json.parseToJsonElement(call(HttpMethod.Get, "/api/v1/workspaces/$workspaceId/devices").bodyAsText()).jsonObject.getValue("devices").jsonArray.map {
            val o = it.jsonObject
            ServerDevice(o.str("id")!!, o.str("name")!!, o.str("platform")!!, o.str("series")!!, o.getValue("lastSeenAt").jsonPrimitive.long, o["revokedAt"]?.jsonPrimitive?.longOrNull)
        }

    /** Revokes a device: the owner any device, a device itself when it unpairs. */
    suspend fun revokeDevice(workspaceId: String, deviceId: String) {
        call(HttpMethod.Delete, "/api/v1/workspaces/$workspaceId/devices/$deviceId")
    }

    override suspend fun push(workspaceId: String, ops: List<SyncOperation>): PushResponse =
        SyncWire.parsePushResponse(call(HttpMethod.Post, "/api/v1/sync/workspaces/$workspaceId/ops", SyncWire.pushRequest(ops)).bodyAsText())

    override suspend fun pull(workspaceId: String, after: Long, limit: Int): PullResponse =
        SyncWire.parsePullResponse(call(HttpMethod.Get, "/api/v1/sync/workspaces/$workspaceId/ops?after=$after&limit=$limit").bodyAsText())

    override suspend fun snapshot(workspaceId: String): Snapshot {
        val r = call(HttpMethod.Get, "/api/v1/sync/workspaces/$workspaceId/snapshot")
        return Snapshot(r.headers[SEQ_HEADER]!!.toLong(), r.headers[EPOCH_HEADER]!!, r.bodyAsBytes())
    }

    /**
     * The workspace as an ordinary OpenBill app backup file with its pictures (owner only, S1d): what the apps' Restore from
     * backup turns into a standalone business. Held in memory, like the snapshot (ponytail: stream it to a file for very large data).
     */
    suspend fun exportBackup(workspaceId: String): ByteArray = call(HttpMethod.Get, "/api/v1/workspaces/$workspaceId/export").bodyAsBytes()

    /** Seeds an empty [workspaceId] with this device's database file (section 6.6). */
    suspend fun seed(workspaceId: String, database: ByteArray) {
        call(HttpMethod.Post, "/api/v1/sync/workspaces/$workspaceId/seed", database, ContentType.Application.OctetStream)
    }

    override suspend fun missingBlobs(workspaceId: String, shas: List<String>): Set<String> {
        val body = JsonObject(mapOf("shas" to kotlinx.serialization.json.JsonArray(shas.map(::JsonPrimitive)))).toString()
        val o = Json.parseToJsonElement(call(HttpMethod.Post, "/api/v1/sync/workspaces/$workspaceId/blobs/missing", body).bodyAsText()).jsonObject
        return o.getValue("missing").jsonArray.map { it.jsonPrimitive.content }.toSet()
    }

    override suspend fun putBlob(workspaceId: String, sha: String, bytes: ByteArray) {
        call(HttpMethod.Put, "/api/v1/sync/workspaces/$workspaceId/blobs/$sha", bytes, ContentType.Application.OctetStream)
    }

    override suspend fun getBlob(workspaceId: String, sha: String): ByteArray? {
        val r = call(HttpMethod.Get, "/api/v1/sync/workspaces/$workspaceId/blobs/$sha", check = false)
        if (r.status.value == 404) return null
        return r.checked().bodyAsBytes()
    }

    private suspend fun call(method: HttpMethod, path: String, body: Any? = null, type: ContentType = ContentType.Application.Json, check: Boolean = true): HttpResponse {
        for (attempt in 0..1) {
            val token = lock.withLock { access ?: renew().also { access = it } }
            val response = send(method, path, token, body, type)
            if (response.status.value == 401 && attempt == 0) {
                lock.withLock { if (access == token) access = null }
                continue
            }
            return if (check) response.checked() else response
        }
        error("unreachable")
    }

    private suspend fun renew(): String {
        val body = JsonObject(mapOf("refreshToken" to JsonPrimitive(refreshToken))).toString()
        val o = Json.parseToJsonElement(send(HttpMethod.Post, "/api/v1/auth/token", null, body, ContentType.Application.Json).checked().bodyAsText()).jsonObject
        o.str("refreshToken")?.takeIf { it != refreshToken }?.let { next ->
            onRefreshToken(next)
            refreshToken = next
        }
        return o.getValue("accessToken").jsonPrimitive.content
    }

    private suspend fun send(method: HttpMethod, path: String, token: String?, body: Any?, type: ContentType): HttpResponse = try {
        client.request(base + path) {
            this.method = method
            token?.let { header(HttpHeaders.Authorization, "Bearer $it") }
            if (body != null) {
                contentType(type)
                setBody(body)
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw SyncTransportException("Server unreachable: ${e.message}", e)
    }

    private suspend fun HttpResponse.checked(): HttpResponse {
        val status = status.value
        if (status in 200..299) return this
        val problem = SyncWire.parseProblem(bodyAsText())
        val detail = problem?.second ?: "HTTP $status"
        throw when (status) {
            501 -> SyncRefusedException(detail)
            408, 429, in 500..599 -> SyncTransportException("Server busy or failing: $detail")
            // The two sign-outs the server explains: removed by the owner, or its sign-in was used twice (docs/10-server.md 7.1).
            401 -> if (problem?.first == "device_revoked" || problem?.first == "token_reused") {
                SyncSignedOutException(detail, reused = problem.first == "token_reused")
            } else {
                SyncRefusedException("The server refused this device's sign-in: $detail")
            }
            else -> SyncRefusedException(detail)
        }
    }

    companion object {
        const val SEQ_HEADER = "X-OpenBill-Seq"
        const val EPOCH_HEADER = "X-OpenBill-Epoch"

        private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

        /**
         * Redeems a pairing [code] (section 7.2) as this install ([deviceId], the S0a sync id). The
         * returned refresh token is bound to the device. Link failures are [SyncTransportException];
         * a wrong, used or expired code, a duplicate device or another schema is [SyncRefusedException].
         */
        suspend fun redeem(client: HttpClient, baseUrl: String, code: String, deviceId: String, name: String, platform: String, schemaVersion: Int): Redeemed {
            val body = JsonObject(
                mapOf("code" to JsonPrimitive(code), "deviceId" to JsonPrimitive(deviceId), "name" to JsonPrimitive(name), "platform" to JsonPrimitive(platform)),
            ).toString()
            val r = try {
                client.request(baseUrl.trimEnd('/') + "/api/v1/pairing/redeem") {
                    method = HttpMethod.Post
                    contentType(ContentType.Application.Json)
                    setBody(body)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw SyncTransportException("Server unreachable: ${e.message}", e)
            }
            val text = r.bodyAsText()
            if (r.status.value != 201) {
                val detail = SyncWire.parseProblem(text)?.second ?: "Pairing failed (HTTP ${r.status.value})"
                throw if (r.status.value == 429 || r.status.value >= 500) SyncTransportException(detail) else SyncRefusedException(detail)
            }
            val o = Json.parseToJsonElement(text).jsonObject
            val server = o.getValue("schemaVersion").jsonPrimitive.int
            if (server != schemaVersion) {
                throw SyncRefusedException("The server stores data schema $server and this app schema $schemaVersion: update ${if (server > schemaVersion) "this app" else "the server"} first")
            }
            return Redeemed(o.str("workspaceId")!!, o.str("workspaceName")!!, o.getValue("seeded").jsonPrimitive.boolean, o.str("series")!!, o.str("refreshToken")!!, o["deviceSeq"]?.jsonPrimitive?.longOrNull ?: 0)
        }

        /** Signs in with a password; returns the refresh token to keep (never the password). */
        suspend fun login(client: HttpClient, baseUrl: String, username: String, password: String): String {
            val body = JsonObject(mapOf("username" to JsonPrimitive(username), "password" to JsonPrimitive(password))).toString()
            val r = client.request(baseUrl.trimEnd('/') + "/api/v1/auth/login") {
                method = HttpMethod.Post
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            val text = r.bodyAsText()
            if (r.status.value != 200) throw SyncRefusedException(SyncWire.parseProblem(text)?.second ?: "Sign-in failed (HTTP ${r.status.value})")
            return Json.parseToJsonElement(text).jsonObject.getValue("refreshToken").jsonPrimitive.content
        }
    }
}
