package com.manishsubah.freesetu.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class MatchingCodeTest {

    @Test
    fun hasExactlySixDigits() {
        assertEquals("000123", MatchingCode("000123").digits)
        for (wrong in listOf("", "12345", "1234567", "12a456", " 12345", "١٢٣٤٥٦")) {
            assertFailsWith<IllegalArgumentException>(wrong) { MatchingCode(wrong) }
        }
    }

    @Test
    fun isNotPrinted() {
        assertFalse("482913" in MatchingCode("482913").toString())
    }
}
