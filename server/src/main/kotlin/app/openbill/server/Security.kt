package app.openbill.server

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Password hashing with the JDK's PBKDF2-HMAC-SHA256 at 600,000 iterations (OWASP 2023), so the
 * server needs no native or extra crypto library. Stored as `pbkdf2-sha256$<iterations>$<salt>$<hash>`;
 * the iteration count travels with the hash, so it can be raised later.
 */
object Passwords {
    const val ITERATIONS = 600_000
    const val MIN_LENGTH = 10
    private val random = SecureRandom()

    fun requireStrong(password: String) {
        require(password.length in MIN_LENGTH..1024) { "A password needs at least $MIN_LENGTH characters" }
    }

    fun hash(password: String): String {
        val salt = ByteArray(16).also(random::nextBytes)
        return "pbkdf2-sha256\$$ITERATIONS\$${b64(salt)}\$${b64(derive(password, salt, ITERATIONS))}"
    }

    /** Constant-time comparison; a malformed stored hash never matches. */
    fun verify(password: String, stored: String): Boolean {
        val parts = stored.split('$')
        if (parts.size != 4 || parts[0] != "pbkdf2-sha256") return false
        val iterations = parts[1].toIntOrNull() ?: return false
        val expected = runCatching { Base64.getDecoder().decode(parts[3]) }.getOrNull() ?: return false
        val salt = runCatching { Base64.getDecoder().decode(parts[2]) }.getOrNull() ?: return false
        return MessageDigest.isEqual(derive(password, salt, iterations), expected)
    }

    /** Spends the same time as [verify] when there is no such user, so timing does not reveal usernames. */
    val DUMMY: String by lazy { hash("dummy-password-for-timing") }

    private fun derive(password: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun b64(bytes: ByteArray) = Base64.getEncoder().withoutPadding().encodeToString(bytes)
}

/**
 * Opaque bearer tokens (section 7.1): 256 random bits, prefixed by type for secret scanning
 * (`obat_` access, `obrt_` refresh, `obst_` setup), stored only as SHA-256 hashes.
 */
object Tokens {
    const val ACCESS = "obat_"
    const val REFRESH = "obrt_"
    const val SETUP = "obst_"
    private val random = SecureRandom()

    fun new(prefix: String): String = prefix + Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(random::nextBytes))

    fun hash(token: String): String = MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }

    /** Constant-time string comparison (for secrets compared directly, not looked up by hash). */
    fun same(a: String, b: String): Boolean = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())
}

/**
 * Sign-in and pairing throttle (section 11), kept in `instance.sqlite` so a restart does not reset
 * it. [perMinute] failures within a minute for one key lock it with a growing wait:
 * - an address (`ip:`): 1, 2, 4 ... 64 minutes, the brute-force brake;
 * - an account (`user:`): 15, 30, 60, 120 seconds at most, so anyone who knows a username can
 *   slow its owner down but never lock them out for long (no trivial denial of service), while
 *   a guesser spread over many addresses still gets about two tries a minute.
 */
class LoginLimiter(private val instance: Instance, private val perMinute: Int) {
    /** Seconds until [key] may try again; 0 when allowed. */
    fun blockedFor(key: String): Long = instance.throttleWait(key)

    fun failed(key: String) {
        val account = key.startsWith("user:")
        instance.throttleFail(key, perMinute, if (account) 15_000L else 60_000L, if (account) 120_000L else 64 * 60_000L)
    }

    fun succeeded(key: String) = instance.throttleClear(key)
}

/**
 * One-time pairing codes (section 7.2): 12 characters of Crockford base32 (60 random bits),
 * shown as `XXXX-XXXX-XXXX`. Typing slips are forgiven: case, spaces, dashes, O for 0, I and L for 1.
 */
object PairingCodes {
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private val random = SecureRandom()

    fun new(): String = (1..12).map { ALPHABET[random.nextInt(32)] }.chunked(4).joinToString("-") { it.joinToString("") }

    fun normalize(code: String): String =
        code.uppercase().filterNot { it == '-' || it.isWhitespace() }.map { c -> when (c) { 'O' -> '0'; 'I', 'L' -> '1'; else -> c } }.joinToString("")
}
