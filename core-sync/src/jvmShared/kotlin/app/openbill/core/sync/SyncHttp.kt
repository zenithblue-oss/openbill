package app.openbill.core.sync

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * Certificate pinning (docs/10-server.md 7.2, 13) for a self-signed LAN server: the connection is
 * accepted only if the server's certificate has exactly the SHA-256 [fingerprint] from the pairing
 * link. A pinned certificate is the server's identity, so the host name is not matched (a LAN
 * address changes; the key does not). Without a fingerprint the platform's normal CA validation applies.
 */
internal class PinnedTrust(fingerprint: String) : X509TrustManager {
    private val expected = checkNotNull(PairingLink.normalizeFingerprint(fingerprint)) { "Not a SHA-256 certificate fingerprint" }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val leaf = chain?.firstOrNull() ?: throw CertificateException("The server sent no certificate")
        val actual = MessageDigest.getInstance("SHA-256").digest(leaf.encoded).joinToString("") { "%02x".format(it) }
        if (!MessageDigest.isEqual(actual.toByteArray(), expected.toByteArray())) {
            throw CertificateException("The server's certificate is not the one this device was paired with")
        }
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw CertificateException("No client certificates")

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

actual fun sha256Hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

actual fun syncHttpClient(fingerprint: String?): HttpClient =HttpClient(OkHttp) {
    expectSuccess = false
    engine {
        config {
            connectTimeout(15, TimeUnit.SECONDS)
            // Long enough for the server to pack a "download server backup" before its first byte (ponytail: a workspace that needs longer fails retryably).
            readTimeout(180, TimeUnit.SECONDS)
            writeTimeout(60, TimeUnit.SECONDS)
            if (fingerprint != null) {
                val trust = PinnedTrust(fingerprint)
                val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), SecureRandom()) }
                sslSocketFactory(context.socketFactory, trust)
                hostnameVerifier { _, _ -> true }
            }
        }
    }
}
