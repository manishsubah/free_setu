package com.manishsubah.freesetu.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DeviceNameTest {

    @Test
    fun editsRejectUnsafeOrOverlongTextInsteadOfSavingASurprise() {
        listOf("", "  ", "a\nb", "a\u0000", "a\u202Eb", "\u200D", "a".repeat(41), "a\uD800").forEach {
            assertNull(DeviceName.edited(it))
        }
        assertEquals("Office Mac", DeviceName.edited("  Office   Mac  ")?.value)
        assertEquals("मेरा फ़ोन", DeviceName.edited("मेरा फ़ोन")?.value)
        val emoji = "a".repeat(38) + "😀"
        assertEquals(emoji, DeviceName.edited(emoji)?.value)
    }

    @Test
    fun normalNamesStayAsTheyAre() {
        listOf("Pixel 10", "Manish's MacBook", "मेरा फ़ोन", "我的手机", "Phone 👨\u200D👩\u200D👧").forEach {
            assertEquals(it, DeviceName.from(it)?.value)
        }
    }

    @Test
    fun namesCannotMisleadTheUser() {
        mapOf(
            "Pixel\n\nAllowed by Free Setu" to "Pixel Allowed by Free Setu",
            "  Pixel \t  10 " to "Pixel 10",
            "Pixel\u0000\u001B[31m" to "Pixel [31m",
            "\u202Ekcatta\u202C" to "kcatta",
            "Pi\u200Bxel\uFEFF\u2066" to "Pixel",
            "line\u2028break" to "line break",
        ).forEach { (untrusted, expected) -> assertEquals(expected, DeviceName.from(untrusted)?.value) }
    }

    @Test
    fun namesWithoutAnythingToReadAreRefused() {
        listOf("", "   ", "\n\t", "\u200B\u202E", "\u200D").forEach { assertNull(DeviceName.from(it)) }
    }

    @Test
    fun longNamesAreCutWithoutBreakingAnEmoji() {
        assertEquals("a".repeat(40), DeviceName.from("a".repeat(10_000))?.value)
        val name = DeviceName.from("a".repeat(39) + "😀😀")?.value.orEmpty()
        assertEquals("a".repeat(39), name)
    }
}
