package com.manishsubah.freesetu.core.network

import kotlin.test.Test
import kotlin.test.assertTrue

class JvmTransportSecurityTest {

    @Test
    fun supportsTls13() {
        assertTrue(createTransportSecurity().supportsTls13)
    }
}
