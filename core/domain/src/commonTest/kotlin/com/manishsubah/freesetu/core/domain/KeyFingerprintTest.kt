package com.manishsubah.freesetu.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class KeyFingerprintTest {

    @Test
    fun acceptsSha256Hex() {
        val hex = "0123456789abcdef".repeat(4)
        assertEquals(hex, KeyFingerprint(hex).hex)
    }

    @Test
    fun rejectsAnythingElse() {
        listOf("", "ab", "0".repeat(63), "0".repeat(65), "g".repeat(64), "A".repeat(64)).forEach { invalid ->
            assertFailsWith<IllegalArgumentException> { KeyFingerprint(invalid) }
        }
    }
}
