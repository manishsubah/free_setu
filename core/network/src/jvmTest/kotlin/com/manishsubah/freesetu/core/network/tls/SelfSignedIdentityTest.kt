package com.manishsubah.freesetu.core.network.tls

import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class SelfSignedIdentityTest {

    @Test
    fun certificateIsSignedByItsOwnKeyAndIsValidNow() {
        val certificate = createSelfSignedIdentity().certificate
        certificate.verify(certificate.publicKey)
        certificate.checkValidity()
    }

    @Test
    fun fingerprintIsTheSha256OfThePublicKey() {
        val identity = createSelfSignedIdentity()
        val expected = MessageDigest.getInstance("SHA-256")
            .digest(identity.certificate.publicKey.encoded)
            .joinToString("") { "%02x".format(it) }
        assertEquals(expected, identity.fingerprint.hex)
    }

    @Test
    fun everyDeviceGetsADifferentIdentity() {
        assertNotEquals(createSelfSignedIdentity().fingerprint, createSelfSignedIdentity().fingerprint)
    }

    @Test
    fun certificateDoesNotRevealTheOwner() {
        assertEquals("CN=Free Setu", createSelfSignedIdentity().certificate.subjectX500Principal.name)
    }
}
