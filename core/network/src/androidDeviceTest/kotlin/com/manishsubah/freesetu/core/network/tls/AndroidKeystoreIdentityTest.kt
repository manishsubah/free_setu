package com.manishsubah.freesetu.core.network.tls

import java.security.KeyStore
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class AndroidKeystoreIdentityTest {

    private val alias = "test-${UUID.randomUUID()}"
    private val otherAlias = "$alias-other"

    @AfterTest
    fun deleteKeys() {
        KeyStore.getInstance("AndroidKeyStore").apply {
            load(null)
            deleteEntry(alias)
            deleteEntry(otherAlias)
        }
    }

    @Test
    fun identityStaysTheSame() {
        assertEquals(androidKeystoreIdentity(alias).fingerprint, androidKeystoreIdentity(alias).fingerprint)
        assertNotEquals(androidKeystoreIdentity(alias).fingerprint, androidKeystoreIdentity(otherAlias).fingerprint)
    }

    @Test
    fun privateKeyCannotBeRead() {
        assertNull(androidKeystoreIdentity(alias).privateKey.encoded)
    }
}
