package com.manishsubah.freesetu.core.network.tls

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.time.Duration
import java.time.Instant
import java.util.Date
import javax.security.auth.x500.X500Principal

private const val ANDROID_KEYSTORE = "AndroidKeyStore"
private const val DEVICE_KEY_ALIAS = "device-identity"
private val CLOCK_DIFFERENCE = Duration.ofDays(1)
private val VALIDITY = Duration.ofDays(365L * 30)

/**
 * Returns this phone's identity, creating it on first use.
 *
 * Android Keystore signs with the private key but never gives it to the app, so it cannot be copied.
 */
fun androidKeystoreIdentity(alias: String = DEVICE_KEY_ALIAS): DeviceIdentity {
    val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    if (!keyStore.containsAlias(alias)) createKey(alias)
    return DeviceIdentity(
        privateKey = keyStore.getKey(alias, null) as PrivateKey,
        certificate = keyStore.getCertificate(alias) as X509Certificate,
    )
}

private fun createKey(alias: String) {
    val now = Instant.now()
    val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
        // Android's TLS hashes the data itself and asks the key to sign that hash, which needs DIGEST_NONE.
        .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256)
        // The same name on every device, so the certificate reveals nothing about its owner.
        .setCertificateSubject(X500Principal("CN=Free Setu"))
        .setCertificateNotBefore(Date.from(now - CLOCK_DIFFERENCE))
        .setCertificateNotAfter(Date.from(now + VALIDITY))
        .build()
    KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE).run {
        initialize(spec)
        generateKeyPair()
    }
}
