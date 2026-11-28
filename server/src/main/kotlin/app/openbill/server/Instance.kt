package app.openbill.server

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import app.openbill.core.model.Ulid
import java.io.File
import java.security.MessageDigest

/**
 * `instance.sqlite` (docs/10-server.md section 3): local accounts, hashed tokens, workspaces,
 * memberships and the server audit log (section 10, hash-chained). One connection behind one
 * lock: every call is a few rows. ponytail: global lock, a connection pool if sign-ins ever queue.
 */
class Instance(file: File, private val now: () -> Long = System::currentTimeMillis) : AutoCloseable {
    /** A signed-in account; [deviceWorkspace] and [deviceId] are set when the token belongs to a paired device. */
    class User(val id: String, val username: String, val admin: Boolean, val deviceWorkspace: String? = null, val deviceId: String? = null)

    class Workspace(val id: String, val name: String, val createdAt: Long, val createdBy: String = "")

    /** A paired device (section 7.2); [id] is the install's own sync device id (S0a). */
    class Device(
        val workspaceId: String, val id: String, val userId: String, val name: String, val platform: String, val series: String,
        val createdAt: Long, val lastSeenAt: Long, val revokedAt: Long?, val revokedReason: String? = null,
    )

    class Redeemed(val workspace: Workspace, val device: Device, val access: String, val refresh: String)

    sealed interface Renewal {
        class Ok(val access: String, val refresh: String) : Renewal
        data object Invalid : Renewal

        /** The device was removed; [reused] when the removal was the theft alarm of [Reused]. */
        class Revoked(val reused: Boolean = false) : Renewal

        /**
         * A refresh token that was already rotated away came back: it was copied or leaked. The device
         * it belonged to ([workspaceId], [deviceId]; null for a password session) is signed out for good.
         */
        class Reused(val userId: String, val workspaceId: String?, val deviceId: String?) : Renewal
    }

    private val c: SQLiteConnection = BundledSQLiteDriver().open(file.path)

    init {
        c.prepare("PRAGMA journal_mode = WAL").use { it.step() }
        c.execSQL("PRAGMA synchronous = FULL")
        c.execSQL("PRAGMA foreign_keys = ON")
        val version = c.prepare("PRAGMA user_version").use { it.step(); it.getLong(0) }
        check(version <= SCHEMA) { "instance.sqlite is from a newer server (schema $version); downgrade refused" }
        if (version < 2) {
            tx {
                if (version < 1) createV1()
                // v2 (S1b): device-bound, rotating refresh tokens; devices; pairing codes; persistent throttle.
                c.execSQL("ALTER TABLE tokens ADD COLUMN deviceWs TEXT")
                c.execSQL("ALTER TABLE tokens ADD COLUMN deviceId TEXT")
                c.execSQL("ALTER TABLE tokens ADD COLUMN prev TEXT")
                c.execSQL("CREATE INDEX tokens_prev ON tokens (prev)")
                c.execSQL("CREATE INDEX tokens_device ON tokens (deviceWs, deviceId)")
                c.execSQL(
                    "CREATE TABLE devices (workspaceId TEXT NOT NULL REFERENCES workspaces (id), id TEXT NOT NULL, userId TEXT NOT NULL REFERENCES users (id), " +
                        "name TEXT NOT NULL, platform TEXT NOT NULL, series TEXT NOT NULL, createdAt INTEGER NOT NULL, lastSeenAt INTEGER NOT NULL, revokedAt INTEGER, " +
                        "PRIMARY KEY (workspaceId, id), UNIQUE (workspaceId, series))",
                )
                c.execSQL(
                    "CREATE TABLE pairings (hash TEXT PRIMARY KEY, workspaceId TEXT NOT NULL REFERENCES workspaces (id), userId TEXT NOT NULL REFERENCES users (id), " +
                        "series TEXT, expiresAt INTEGER NOT NULL, createdAt INTEGER NOT NULL)",
                )
                c.execSQL("CREATE TABLE throttle (key TEXT PRIMARY KEY, windowStart INTEGER NOT NULL, failures INTEGER NOT NULL, lockouts INTEGER NOT NULL, until INTEGER NOT NULL)")
                c.execSQL("PRAGMA user_version = 2")
            }
        }
        if (version < 3) {
            // v3 (S1c): refresh tokens that were rotated away are remembered until they would have expired, so a replay is caught.
            tx {
                c.execSQL("CREATE TABLE spent_tokens (hash TEXT PRIMARY KEY, userId TEXT NOT NULL, deviceWs TEXT, deviceId TEXT, expiresAt INTEGER NOT NULL)")
                c.execSQL("CREATE INDEX spent_tokens_expires ON spent_tokens (expiresAt)")
                c.execSQL("ALTER TABLE devices ADD COLUMN revokedReason TEXT")
                c.execSQL("PRAGMA user_version = $SCHEMA")
            }
        }
    }

    private fun createV1() {
        c.execSQL("CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        c.execSQL(
            "CREATE TABLE users (id TEXT PRIMARY KEY, username TEXT NOT NULL UNIQUE COLLATE NOCASE, passwordHash TEXT NOT NULL, " +
                "admin INTEGER NOT NULL, disabled INTEGER NOT NULL DEFAULT 0, createdAt INTEGER NOT NULL)",
        )
        c.execSQL(
            "CREATE TABLE tokens (hash TEXT PRIMARY KEY, kind TEXT NOT NULL, userId TEXT NOT NULL REFERENCES users (id), " +
                "parent TEXT, expiresAt INTEGER NOT NULL, createdAt INTEGER NOT NULL)",
        )
        c.execSQL("CREATE INDEX tokens_parent ON tokens (parent)")
        c.execSQL("CREATE TABLE workspaces (id TEXT PRIMARY KEY, name TEXT NOT NULL, createdBy TEXT NOT NULL REFERENCES users (id), createdAt INTEGER NOT NULL)")
        c.execSQL(
            "CREATE TABLE members (workspaceId TEXT NOT NULL REFERENCES workspaces (id), userId TEXT NOT NULL REFERENCES users (id), " +
                "PRIMARY KEY (workspaceId, userId))",
        )
        c.execSQL(
            "CREATE TABLE audit (n INTEGER PRIMARY KEY, at INTEGER NOT NULL, actor TEXT, action TEXT NOT NULL, target TEXT, " +
                "address TEXT, detail TEXT, prevHash TEXT NOT NULL, hash TEXT NOT NULL)",
        )
    }

    @Synchronized
    fun ping(): Boolean = c.prepare("SELECT 1").use { it.step() }

    @Synchronized
    fun hasUsers(): Boolean = c.prepare("SELECT EXISTS (SELECT 1 FROM users)").use { it.step(); it.getLong(0) == 1L }

    /** A new setup token replaces any earlier one; valid only while there is no user. */
    @Synchronized
    fun newSetupToken(): String = Tokens.new(Tokens.SETUP).also { token ->
        run("INSERT OR REPLACE INTO meta (key, value) VALUES ('setupToken', ?)", Tokens.hash(token))
    }

    /** Creates the first admin with the setup token (single use); false when the token is wrong or setup is done. */
    @Synchronized
    fun setup(token: String, username: String, passwordHash: String): User? = tx {
        val stored = c.prepare("SELECT value FROM meta WHERE key = 'setupToken'").use { if (it.step()) it.getText(0) else null }
        if (stored == null || hasUsers() || !Tokens.same(stored, Tokens.hash(token))) return@tx null
        run("DELETE FROM meta WHERE key = 'setupToken'")
        insertUser(username, passwordHash, admin = true)
    }

    @Synchronized
    fun createUser(username: String, passwordHash: String, admin: Boolean): User = tx {
        require(findUser(username) == null) { "User $username exists" }
        run("DELETE FROM meta WHERE key = 'setupToken'")
        insertUser(username, passwordHash, admin)
    }

    private fun insertUser(username: String, passwordHash: String, admin: Boolean): User {
        require(username.matches(USERNAME)) { "A username is 3-64 letters, digits, dots, dashes or underscores" }
        val id = Ulid.create(now()).toString()
        run("INSERT INTO users (id, username, passwordHash, admin, createdAt) VALUES (?, ?, ?, ?, ?)", id, username, passwordHash, if (admin) 1L else 0L, now())
        return User(id, username, admin)
    }

    /** (user, password hash) of an enabled account. */
    @Synchronized
    fun findUser(username: String): Pair<User, String>? =
        c.prepare("SELECT id, username, admin, passwordHash FROM users WHERE username = ? AND disabled = 0").use { s ->
            s.bindText(1, username)
            if (s.step()) User(s.getText(0), s.getText(1), s.getLong(2) == 1L) to s.getText(3) else null
        }

    @Synchronized
    fun findUserById(id: String): User? = c.prepare("SELECT id, username, admin FROM users WHERE id = ? AND disabled = 0").use { s ->
        s.bindText(1, id)
        if (s.step()) User(s.getText(0), s.getText(1), s.getLong(2) == 1L) else null
    }

    /** A refresh token (a session) and its first access token. */
    @Synchronized
    fun signIn(user: User, accessMinutes: Long, refreshDays: Long): Pair<String, String> = tx {
        val refresh = Tokens.new(Tokens.REFRESH)
        run("INSERT INTO tokens (hash, kind, userId, expiresAt, createdAt) VALUES (?, 'refresh', ?, ?, ?)", Tokens.hash(refresh), user.id, now() + refreshDays * DAY, now())
        issueAccess(user.id, Tokens.hash(refresh), accessMinutes) to refresh
    }

    /**
     * Rotation (section 7.1): every renewal replaces the refresh token and returns the new one with
     * a fresh access token; the old one stops working. A response lost on the way is not a lock-out:
     * the token it replaced still renews once more as long as its successor was never used (the
     * successor is then dropped). A token of a revoked device is [Renewal.Revoked].
     *
     * Reuse detection (S1c): once the successor has itself been used, the token before it is spent
     * and remembered until it would have expired. Presenting a spent token means two parties hold
     * the same sign-in: the device (or, for a password session, every session of the account) is
     * removed at once and [Renewal.Reused] says so, so the caller can write the audit entry.
     * ponytail: a thief who renews first while the owner's response is still in flight is not
     * told apart from a lost response; the owner's next renewal then moves the chain on and the
     * thief's copy is the one that fails. Per-device revocation covers the rest.
     */
    @Synchronized
    fun renew(refresh: String, accessMinutes: Long, refreshDays: Long): Renewal = tx {
        val presented = Tokens.hash(refresh)
        run("DELETE FROM tokens WHERE expiresAt <= ?", now())
        class Found(val hash: String, val userId: String, val ws: String?, val deviceId: String?, val prev: String?, val expiresAt: Long)
        fun find(column: String) = c.prepare(
            "SELECT t.hash, t.userId, t.deviceWs, t.deviceId, t.prev, t.expiresAt FROM tokens t JOIN users u ON u.id = t.userId WHERE t.$column = ? AND t.kind = 'refresh' AND u.disabled = 0",
        ).use { s ->
            s.bindText(1, presented)
            if (s.step()) Found(s.getText(0), s.getText(1), if (s.isNull(2)) null else s.getText(2), if (s.isNull(3)) null else s.getText(3), if (s.isNull(4)) null else s.getText(4), s.getLong(5)) else null
        }
        // The current token, or the one whose replacement never arrived.
        val current = find("hash")
        val found = current ?: find("prev")
        if (found == null) {
            val spent = c.prepare("SELECT userId, deviceWs, deviceId FROM spent_tokens WHERE hash = ? AND expiresAt > ?").use { s ->
                s.bindText(1, presented)
                s.bindLong(2, now())
                if (s.step()) Triple(s.getText(0), if (s.isNull(1)) null else s.getText(1), if (s.isNull(2)) null else s.getText(2)) else null
            } ?: return@tx Renewal.Invalid
            val (spentUser, spentWs, spentDevice) = spent
            if (spentWs != null && spentDevice != null) {
                removeDevice(spentWs, spentDevice, "token reused")
            } else {
                run("DELETE FROM tokens WHERE userId = ? AND deviceWs IS NULL", spentUser)
            }
            return@tx Renewal.Reused(spentUser, spentWs, spentDevice)
        }
        val (hash, userId, ws, deviceId) = listOf(found.hash, found.userId, found.ws, found.deviceId)
        if (ws != null && deviceId != null) {
            val device = device(ws, deviceId)
            if (device == null || device.revokedAt != null) return@tx Renewal.Revoked(device?.revokedReason == "token reused")
            run("UPDATE devices SET lastSeenAt = ? WHERE workspaceId = ? AND id = ?", now(), ws, deviceId)
        }
        // The successor is in use: the token it replaced can never be presented again.
        if (current != null && current.prev != null) {
            run("INSERT OR REPLACE INTO spent_tokens (hash, userId, deviceWs, deviceId, expiresAt) VALUES (?, ?, ?, ?, ?)", current.prev, found.userId, ws, deviceId, current.expiresAt)
        }
        val next = Tokens.new(Tokens.REFRESH)
        val nextHash = Tokens.hash(next)
        run(
            "INSERT INTO tokens (hash, kind, userId, expiresAt, createdAt, deviceWs, deviceId, prev) VALUES (?, 'refresh', ?, ?, ?, ?, ?, ?)",
            nextHash, userId, now() + refreshDays * DAY, now(), ws, deviceId, presented,
        )
        // Access tokens already handed out keep working until they expire, now under the new session token.
        run("UPDATE tokens SET parent = ? WHERE parent = ?", nextHash, hash)
        run("DELETE FROM tokens WHERE hash = ?", hash)
        Renewal.Ok(issueAccess(userId!!, nextHash, accessMinutes, ws, deviceId), next)
    }

    private fun issueAccess(userId: String, parent: String, minutes: Long, deviceWs: String? = null, deviceId: String? = null): String {
        val access = Tokens.new(Tokens.ACCESS)
        run(
            "INSERT INTO tokens (hash, kind, userId, parent, expiresAt, createdAt, deviceWs, deviceId) VALUES (?, 'access', ?, ?, ?, ?, ?, ?)",
            Tokens.hash(access), userId, parent, now() + minutes * 60_000, now(), deviceWs, deviceId,
        )
        return access
    }

    @Synchronized
    fun userForAccess(access: String): User? = c.prepare(
        "SELECT u.id, u.username, u.admin, t.deviceWs, t.deviceId FROM tokens t JOIN users u ON u.id = t.userId WHERE t.hash = ? AND t.kind = 'access' AND t.expiresAt > ? AND u.disabled = 0",
    ).use { s ->
        s.bindText(1, Tokens.hash(access))
        s.bindLong(2, now())
        if (s.step()) User(s.getText(0), s.getText(1), s.getLong(2) == 1L, if (s.isNull(3)) null else s.getText(3), if (s.isNull(4)) null else s.getText(4)) else null
    }

    /** Ends every session and device token of [username] (`openbill-server token revoke`); the number of tokens removed. */
    @Synchronized
    fun revokeTokens(username: String): Int = tx {
        val user = findUser(username)?.first ?: throw IllegalArgumentException("No user $username")
        val n = c.prepare("SELECT COUNT(*) FROM tokens WHERE userId = ?").use { it.bindText(1, user.id); it.step(); it.getLong(0).toInt() }
        run("DELETE FROM tokens WHERE userId = ?", user.id)
        n
    }

    @Synchronized
    fun workspace(id: String): Workspace? = c.prepare("SELECT id, name, createdAt, createdBy FROM workspaces WHERE id = ?").use { s ->
        s.bindText(1, id)
        if (s.step()) Workspace(s.getText(0), s.getText(1), s.getLong(2), s.getText(3)) else null
    }

    /** The owner of a workspace is the account that created it; instance admins count as owners too. */
    @Synchronized
    fun isOwner(workspaceId: String, user: User): Boolean = user.admin || workspace(workspaceId)?.createdBy == user.id

    /**
     * A one-time pairing code (section 7.2) for [workspaceId], redeemed as [user], valid for
     * [minutes]. [series] is the number series the new device will use; null picks the next free one.
     * Returns the code (stored only as a hash) and its expiry.
     */
    @Synchronized
    fun createPairing(workspaceId: String, user: User, series: String?, minutes: Long = 10): Pair<String, Long> = tx {
        if (series != null) {
            require(series.matches(SERIES)) { "A number series is 1-3 capital letters or digits" }
            require(devices(workspaceId).none { it.series == series }) { "Series $series belongs to another device" }
        }
        run("DELETE FROM pairings WHERE expiresAt <= ?", now())
        val code = PairingCodes.new()
        val expires = now() + minutes * 60_000
        run(
            "INSERT INTO pairings (hash, workspaceId, userId, series, expiresAt, createdAt) VALUES (?, ?, ?, ?, ?, ?)",
            Tokens.hash(PairingCodes.normalize(code)), workspaceId, user.id, series, expires, now(),
        )
        code to expires
    }

    /**
     * Redeems a pairing code once (section 7.2): registers device [deviceId] (or re-admits it after a
     * revocation, keeping its number series) and gives it a device-bound session. Null when the code
     * is unknown, used or expired. A device id that is already active in the workspace is refused:
     * two installs would share one identity (a copied data folder, docs/10-server.md 6.2.2 e).
     */
    @Synchronized
    fun redeem(code: String, deviceId: String, name: String, platform: String, accessMinutes: Long, refreshDays: Long): Redeemed? = tx {
        require(deviceId.matches(DEVICE_ID)) { "Bad device id" }
        val label = name.trim().take(64).ifEmpty { "Device" }
        val kind = platform.trim().take(32).ifEmpty { "unknown" }
        val hash = Tokens.hash(PairingCodes.normalize(code))
        val (ws, userId, series) = c.prepare("SELECT workspaceId, userId, series FROM pairings WHERE hash = ? AND expiresAt > ?").use { s ->
            s.bindText(1, hash)
            s.bindLong(2, now())
            if (s.step()) Triple(s.getText(0), s.getText(1), if (s.isNull(2)) null else s.getText(2)) else null
        } ?: return@tx null
        val existing = device(ws, deviceId)
        if (existing != null && existing.revokedAt == null) {
            throw ApiError(
                409, "device_exists",
                "This device is already connected to the workspace. If it is the same device, remove it from the device list first; " +
                    "if its data folder was copied from another device, disconnect it and connect again",
            )
        }
        val user = c.prepare("SELECT u.id, u.username, u.admin FROM users u JOIN members m ON m.userId = u.id WHERE u.id = ? AND m.workspaceId = ? AND u.disabled = 0").use { s ->
            s.bindText(1, userId)
            s.bindText(2, ws)
            if (s.step()) User(s.getText(0), s.getText(1), s.getLong(2) == 1L) else null
        } ?: return@tx null
        run("DELETE FROM pairings WHERE hash = ?", hash)
        if (existing != null) {
            run("DELETE FROM tokens WHERE deviceWs = ? AND deviceId = ?", ws, deviceId)
            run("DELETE FROM spent_tokens WHERE deviceWs = ? AND deviceId = ?", ws, deviceId)
            run("UPDATE devices SET revokedAt = NULL, revokedReason = NULL, userId = ?, name = ?, platform = ?, lastSeenAt = ? WHERE workspaceId = ? AND id = ?", user.id, label, kind, now(), ws, deviceId)
        } else {
            val taken = devices(ws).map { it.series }.toSet()
            val pick = series?.takeIf { it !in taken } ?: SERIES_ORDER.first { it !in taken }
            run(
                "INSERT INTO devices (workspaceId, id, userId, name, platform, series, createdAt, lastSeenAt) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                ws, deviceId, user.id, label, kind, pick, now(), now(),
            )
        }
        val refresh = Tokens.new(Tokens.REFRESH)
        run(
            "INSERT INTO tokens (hash, kind, userId, expiresAt, createdAt, deviceWs, deviceId) VALUES (?, 'refresh', ?, ?, ?, ?, ?)",
            Tokens.hash(refresh), user.id, now() + refreshDays * DAY, now(), ws, deviceId,
        )
        val access = issueAccess(user.id, Tokens.hash(refresh), accessMinutes, ws, deviceId)
        Redeemed(workspace(ws)!!, device(ws, deviceId)!!, access, refresh)
    }

    @Synchronized
    fun device(workspaceId: String, id: String): Device? = devicesWhere("workspaceId = ? AND id = ?", workspaceId, id).firstOrNull()

    /** [workspaceId]'s devices, or every device on the instance when null. */
    @Synchronized
    fun devices(workspaceId: String?): List<Device> =
        if (workspaceId == null) devicesWhere("1 = 1") else devicesWhere("workspaceId = ?", workspaceId)

    private fun devicesWhere(condition: String, vararg args: String): List<Device> = c.prepare(
        "SELECT workspaceId, id, userId, name, platform, series, createdAt, lastSeenAt, revokedAt, revokedReason FROM devices WHERE $condition ORDER BY createdAt",
    ).use { s ->
        args.forEachIndexed { i, a -> s.bindText(i + 1, a) }
        buildList {
            while (s.step()) {
                add(
                    Device(
                        s.getText(0), s.getText(1), s.getText(2), s.getText(3), s.getText(4), s.getText(5), s.getLong(6), s.getLong(7),
                        if (s.isNull(8)) null else s.getLong(8), if (s.isNull(9)) null else s.getText(9),
                    ),
                )
            }
        }
    }

    /** Revokes a device at once: its tokens go, its record stays (series reserved, re-pairing re-admits it). False if it was not active. */
    @Synchronized
    fun revokeDevice(workspaceId: String, id: String): Boolean = tx { removeDevice(workspaceId, id, null) }

    /** Inside a transaction. [reason] is told to the device when it next tries to sign in. */
    private fun removeDevice(workspaceId: String, id: String, reason: String?): Boolean {
        val active = device(workspaceId, id)?.let { it.revokedAt == null } == true
        run("UPDATE devices SET revokedAt = ?, revokedReason = ? WHERE workspaceId = ? AND id = ? AND revokedAt IS NULL", now(), reason, workspaceId, id)
        // Access tokens end now; the refresh token stays only to tell the device why it was refused (renew checks the device, and re-admitting deletes it).
        run("DELETE FROM tokens WHERE deviceWs = ? AND deviceId = ? AND kind = 'access'", workspaceId, id)
        return active
    }

    /** Seconds until [key] may try again; 0 when allowed. */
    @Synchronized
    fun throttleWait(key: String): Long = c.prepare("SELECT until FROM throttle WHERE key = ?").use { s ->
        s.bindText(1, key)
        if (s.step()) ((s.getLong(0) - now() + 999) / 1000).coerceAtLeast(0) else 0
    }

    /** One failure for [key]: [perMinute] failures within a minute lock it for [baseMs], doubling per lockout up to [capMs]. */
    @Synchronized
    fun throttleFail(key: String, perMinute: Int, baseMs: Long, capMs: Long) = tx {
        val t = now()
        var (start, failures, lockouts) = c.prepare("SELECT windowStart, failures, lockouts FROM throttle WHERE key = ?").use { s ->
            s.bindText(1, key)
            if (s.step()) Triple(s.getLong(0), s.getLong(1), s.getLong(2)) else Triple(t, 0L, 0L)
        }
        if (t - start >= 60_000) {
            start = t
            failures = 0
        }
        failures++
        var until = 0L
        if (failures >= perMinute) {
            until = t + minOf(baseMs shl lockouts.coerceAtMost(20).toInt(), capMs)
            lockouts++
            failures = 0
            start = t
        }
        run(
            "INSERT INTO throttle (key, windowStart, failures, lockouts, until) VALUES (?, ?, ?, ?, ?) " +
                "ON CONFLICT (key) DO UPDATE SET windowStart = excluded.windowStart, failures = excluded.failures, lockouts = excluded.lockouts, " +
                "until = MAX(until, excluded.until)",
            key, start, failures, lockouts, until,
        )
        // Keys quiet for a day start over.
        run("DELETE FROM throttle WHERE until < ? AND windowStart < ?", t - DAY, t - DAY)
    }

    @Synchronized
    fun throttleClear(key: String) {
        run("DELETE FROM throttle WHERE key = ?", key)
    }

    /**
     * Housekeeping (S1c), run at start and once a day: drops expired tokens, pairing codes and
     * spent-token records, and throttle rows whose lock and window ended more than a day ago (a
     * key that has been quiet that long starts over anyway). Returns how many rows went.
     * Never touches users, devices, workspaces or the audit chain.
     */
    @Synchronized
    fun sweep(): Int = tx {
        val t = now()
        listOf(
            "DELETE FROM tokens WHERE expiresAt <= $t",
            "DELETE FROM pairings WHERE expiresAt <= $t",
            "DELETE FROM spent_tokens WHERE expiresAt <= $t",
            "DELETE FROM throttle WHERE until < ${t - DAY} AND windowStart < ${t - DAY}",
        ).sumOf { sql ->
            run(sql)
            c.prepare("SELECT changes()").use { it.step(); it.getLong(0).toInt() }
        }
    }

    /** Row counts of the housekeeping tables, for tests and the `status` line. */
    @Synchronized
    fun counts(): Map<String, Long> = listOf("tokens", "pairings", "spent_tokens", "throttle").associateWith { table ->
        c.prepare("SELECT COUNT(*) FROM $table").use { it.step(); it.getLong(0) }
    }

    /** Signs out the session [access] belongs to: its refresh token and every access token from it. */
    @Synchronized
    fun signOut(access: String) = tx {
        val parent = c.prepare("SELECT parent FROM tokens WHERE hash = ? AND kind = 'access'").use { s ->
            s.bindText(1, Tokens.hash(access))
            if (s.step()) s.getText(0) else null
        }
        run("DELETE FROM tokens WHERE hash = ?", Tokens.hash(access))
        if (parent != null) {
            run("DELETE FROM tokens WHERE parent = ?", parent)
            run("DELETE FROM tokens WHERE hash = ?", parent)
        }
    }

    @Synchronized
    fun createWorkspace(name: String, owner: User, id: String = Ulid.create(now()).toString()): Workspace = tx {
        require(name.isNotBlank() && name.length <= 100) { "A workspace name is 1-100 characters" }
        val ws = Workspace(id, name.trim(), now(), owner.id)
        run("INSERT INTO workspaces (id, name, createdBy, createdAt) VALUES (?, ?, ?, ?)", ws.id, ws.name, owner.id, ws.createdAt)
        run("INSERT INTO members (workspaceId, userId) VALUES (?, ?)", ws.id, owner.id)
        ws
    }

    @Synchronized
    fun workspaces(user: User): List<Workspace> =
        c.prepare("SELECT w.id, w.name, w.createdAt FROM workspaces w JOIN members m ON m.workspaceId = w.id WHERE m.userId = ? ORDER BY w.createdAt").use { s ->
            s.bindText(1, user.id)
            buildList { while (s.step()) add(Workspace(s.getText(0), s.getText(1), s.getLong(2))) }
        }

    @Synchronized
    fun allWorkspaces(): List<Workspace> = c.prepare("SELECT id, name, createdAt, createdBy FROM workspaces ORDER BY createdAt").use { s ->
        buildList { while (s.step()) add(Workspace(s.getText(0), s.getText(1), s.getLong(2), s.getText(3))) }
    }

    @Synchronized
    fun isMember(workspaceId: String, user: User): Boolean =
        c.prepare("SELECT EXISTS (SELECT 1 FROM members WHERE workspaceId = ? AND userId = ?)").use { s ->
            s.bindText(1, workspaceId)
            s.bindText(2, user.id)
            s.step()
            s.getLong(0) == 1L
        }

    /**
     * Appends a server audit event (section 10). Each row hashes the previous row's hash with its
     * own fields, so an edit or a removed row breaks the chain ([verifyAudit]). Never pass secrets.
     */
    @Synchronized
    fun audit(actor: String?, action: String, target: String? = null, address: String? = null, detail: String? = null) = tx {
        val prev = c.prepare("SELECT hash FROM audit ORDER BY n DESC LIMIT 1").use { if (it.step()) it.getText(0) else GENESIS }
        val at = now()
        run(
            "INSERT INTO audit (at, actor, action, target, address, detail, prevHash, hash) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            at, actor, action, target, address, detail, prev, chain(prev, at, actor, action, target, address, detail),
        )
    }

    /** Null when the chain is intact, else the first broken row number. */
    @Synchronized
    fun verifyAudit(): Long? = c.prepare("SELECT n, at, actor, action, target, address, detail, prevHash, hash FROM audit ORDER BY n").use { s ->
        var prev = GENESIS
        while (s.step()) {
            fun t(i: Int) = if (s.isNull(i)) null else s.getText(i)
            val ok = s.getText(7) == prev && s.getText(8) == chain(prev, s.getLong(1), t(2), s.getText(3), t(4), t(5), t(6))
            if (!ok) return@use s.getLong(0)
            prev = s.getText(8)
        }
        null
    }

    /** Recent audit rows as (time, actor, action, target), newest first. */
    @Synchronized
    fun auditTail(limit: Int): List<List<String?>> = c.prepare("SELECT at, actor, action, target FROM audit ORDER BY n DESC LIMIT ?").use { s ->
        s.bindLong(1, limit.toLong())
        buildList { while (s.step()) add((0..3).map { if (s.isNull(it)) null else s.getText(it) }) }
    }

    @Synchronized
    override fun close() = c.close()

    private fun chain(prev: String, at: Long, vararg fields: String?): String {
        val text = (listOf(prev, at.toString()) + fields.map { it?.replace("\\", "\\\\")?.replace("|", "\\|") ?: "\\0" }).joinToString("|")
        return MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun run(sql: String, vararg args: Any?) = c.prepare(sql).use { s ->
        args.forEachIndexed { i, a -> s.bind(i + 1, a) }
        s.step()
    }

    private fun SQLiteStatement.bind(i: Int, a: Any?) = when (a) {
        null -> bindNull(i)
        is String -> bindText(i, a)
        is Long -> bindLong(i, a)
        is Int -> bindLong(i, a.toLong())
        else -> throw IllegalArgumentException("Cannot bind ${a::class.simpleName}")
    }

    private fun <T> tx(block: () -> T): T {
        c.execSQL("BEGIN IMMEDIATE")
        try {
            return block().also { c.execSQL("COMMIT") }
        } catch (e: Throwable) {
            runCatching { c.execSQL("ROLLBACK") }
            throw e
        }
    }

    companion object {
        /** `PRAGMA user_version` of this server's `instance.sqlite`; backups from a newer one are refused. */
        const val SCHEMA = 3L
        const val DAY = 86_400_000L
        const val GENESIS = "0"
        val USERNAME = Regex("[A-Za-z0-9._-]{3,64}")
        val SERIES = Regex("[A-Z0-9]{1,3}")
        val DEVICE_ID = Regex("[A-Za-z0-9]{8,64}")

        /** Number series handed out in order (section 6.5): A-Z, then AA, AB ... ZZ. Never reused within a workspace. */
        val SERIES_ORDER: Sequence<String> = sequence {
            val letters = ('A'..'Z').map(Char::toString)
            yieldAll(letters)
            for (a in letters) for (b in letters) yield(a + b)
        }
    }
}
