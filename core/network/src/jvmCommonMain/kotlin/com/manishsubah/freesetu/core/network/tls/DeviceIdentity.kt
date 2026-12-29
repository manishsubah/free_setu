package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.network.toHex
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.cert.X509Certificate

/** The private key that proves who this device is, and the certificate that carries its public key. */
actual class DeviceIdentity(
    internal val privateKey: PrivateKey,
    internal val certificate: X509Certificate,
) {
    actual val fingerprint: KeyFingerprint = certificate.publicKey.fingerprint()
}

internal fun PublicKey.fingerprint(): KeyFingerprint {
    val hash = MessageDigest.getInstance("SHA-256").digest(encoded)
    return KeyFingerprint(hash.toHex())
}
