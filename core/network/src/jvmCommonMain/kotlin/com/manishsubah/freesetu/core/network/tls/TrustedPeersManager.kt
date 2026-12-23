package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.KeyFingerprint
import java.net.Socket
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedTrustManager

/** [key] is only what the other device claims. TLS has not yet checked that it owns the private key. */
internal class UntrustedPeerException(val key: KeyFingerprint) : CertificateException("The other device's key is not trusted")

/**
 * Trusts only exact keys the user has accepted, instead of a certificate authority.
 *
 * Names and dates in the certificate are ignored on purpose: the key is the identity. TLS itself
 * checks that the other device owns the matching private key.
 */
internal class TrustedPeersManager(
    private val isTrusted: (KeyFingerprint) -> Boolean,
) : X509ExtendedTrustManager() {

    fun requireTrusted(chain: Array<out X509Certificate>?): KeyFingerprint {
        val fingerprint = chain?.firstOrNull()?.publicKey?.fingerprint()
            ?: throw CertificateException("The other device sent no certificate")
        if (!isTrusted(fingerprint)) throw UntrustedPeerException(fingerprint)
        return fingerprint
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        requireTrusted(chain)
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) {
        requireTrusted(chain)
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) {
        requireTrusted(chain)
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        requireTrusted(chain)
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) {
        requireTrusted(chain)
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) {
        requireTrusted(chain)
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}
