package app.openbill.core.sync

import io.ktor.http.Url
import io.ktor.http.encodeURLParameter
import io.ktor.http.parseQueryString

/**
 * What a new device needs to join (docs/10-server.md 7.2): the server's address, a one-time
 * pairing [code], and for a self-signed LAN server the certificate's SHA-256 [fingerprint] to pin.
 * Shown as a QR code and as an `openbill://pair?...` link; typed in by hand as URL and code.
 */
data class PairingLink(val url: String, val code: String, val workspaceId: String? = null, val fingerprint: String? = null) {
    fun toLink(): String = buildString {
        append("openbill://pair?u=").append(url.encodeURLParameter()).append("&c=").append(code.encodeURLParameter())
        workspaceId?.let { append("&w=").append(it.encodeURLParameter()) }
        fingerprint?.let { append("&fp=").append(normalizeFingerprint(it) ?: it.encodeURLParameter()) }
    }

    companion object {
        /** 127.0.0.0/8 as an address: a name such as `127.example.com` can point anywhere. */
        private val LOOPBACK_V4 = Regex("127(\\.(25[0-5]|2[0-4][0-9]|1?[0-9]?[0-9])){3}")

        /** An `openbill://pair` link (as scanned or pasted), or null when [text] is not one. */
        fun parse(text: String): PairingLink? {
            val t = text.trim()
            if (!t.startsWith("openbill://pair?")) return null
            val q = runCatching { parseQueryString(t.substringAfter('?')) }.getOrNull() ?: return null
            val url = q["u"]?.trim()?.ifEmpty { null } ?: return null
            val code = q["c"]?.trim()?.ifEmpty { null } ?: return null
            return PairingLink(url, code, q["w"], q["fp"]?.let { normalizeFingerprint(it) ?: return null })
        }

        /** A SHA-256 fingerprint as 64 lowercase hex digits (accepts `AB:CD:...`); null when malformed. */
        fun normalizeFingerprint(text: String): String? =
            text.trim().replace(":", "").replace(" ", "").lowercase().takeIf { it.matches(Regex("[0-9a-f]{64}")) }

        /**
         * Checks a server address before anything is sent to it (section 13): https, or plain http only
         * to this machine or, with [allowPlainHttp] (the user's explicit LAN opt-in), to any address.
         * Returns the address without a trailing slash.
         */
        fun checkServerUrl(text: String, allowPlainHttp: Boolean): String {
            val trimmed = text.trim().trimEnd('/')
            val url = runCatching { Url(trimmed) }.getOrNull()
            require(url != null && url.host.isNotEmpty() && (trimmed.startsWith("https://") || trimmed.startsWith("http://"))) {
                "Enter the server address, for example https://192.168.1.10:8090"
            }
            if (url.protocol.name == "http") {
                require(allowPlainHttp || url.host in setOf("localhost", "[::1]", "::1") || LOOPBACK_V4.matches(url.host)) {
                    "This address uses plain http: business data would travel unencrypted. Use https, or allow plain http on your own network"
                }
            }
            return trimmed
        }
    }
}
