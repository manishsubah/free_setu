package com.manishsubah.freesetu.core.network.tls

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.time.Duration
import java.time.Instant
import java.util.Date

private val CLOCK_DIFFERENCE = Duration.ofDays(1)
private val VALIDITY = Duration.ofDays(365L * 30)
private const val SERIAL_NUMBER_BITS = 128

internal fun createSelfSignedIdentity(): DeviceIdentity {
    val random = SecureRandom()
    val keys = KeyPairGenerator.getInstance("EC").run {
        initialize(ECGenParameterSpec("secp256r1"), random)
        generateKeyPair()
    }
    // The same name on every device, so the certificate reveals nothing about its owner.
    val name = X500Name("CN=Free Setu")
    val now = Instant.now()
    val certificate = JcaX509v3CertificateBuilder(
        name,
        BigInteger(SERIAL_NUMBER_BITS, random).add(BigInteger.ONE),
        Date.from(now - CLOCK_DIFFERENCE),
        Date.from(now + VALIDITY),
        name,
        keys.public,
    ).build(JcaContentSignerBuilder("SHA256withECDSA").build(keys.private))

    return DeviceIdentity(keys.private, JcaX509CertificateConverter().getCertificate(certificate))
}
