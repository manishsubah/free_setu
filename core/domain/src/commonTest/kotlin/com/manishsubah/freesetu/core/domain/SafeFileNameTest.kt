package com.manishsubah.freesetu.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SafeFileNameTest {

    @Test
    fun keepsOrdinaryNames() {
        listOf("photo.jpg", "My report (final).pdf", "archive.tar.gz", "फ़ोटो.jpg", "👨‍👩‍👧.png", "README").forEach {
            assertEquals(it, clean(it))
        }
    }

    @Test
    fun cannotPointToAnotherFolder() {
        listOf("../../etc/passwd", "/etc/passwd", "..\\..\\Windows\\x.dll", "C:\\x.txt", "a/b", "..", ".", "~/x").forEach {
            val name = clean(it)
            assertTrue(name.none { char -> char in "/\\:" }, name)
            assertTrue(!name.startsWith("."), name)
        }
    }

    @Test
    fun removesHiddenAndMisleadingCharacters() {
        assertEquals("bashrc", clean(".bashrc"))
        assertEquals("photo_gpj.exe", clean("photo\u202Egpj.exe"))
        assertEquals("a_b_c", clean("a\u0000b\nc"))
        assertEquals("virus.exe", clean("virus.exe. . "))
    }

    @Test
    fun alwaysHasAName() {
        listOf("", "   ", "...", ". .").forEach { assertEquals("file", clean(it)) }
    }

    @Test
    fun avoidsWindowsDeviceNames() {
        assertEquals("_CON", clean("CON"))
        assertEquals("_nul.txt", clean("nul.txt"))
        assertEquals("_com1.tar.gz", clean("com1.tar.gz"))
        assertEquals("console.txt", clean("console.txt"))
    }

    @Test
    fun shortensLongNamesButKeepsTheExtension() {
        listOf("a".repeat(500), "é".repeat(500), "😀".repeat(500), "a" + "😀".repeat(500)).forEach {
            val name = clean("$it.jpg")
            assertTrue(name.encodeToByteArray().size <= 200, name)
            assertTrue(name.endsWith(".jpg"), name)
            assertEquals(name, name.encodeToByteArray().decodeToString(), "An emoji was cut in half")
        }
        assertTrue(clean("a." + "b".repeat(500)).encodeToByteArray().size <= 200)
    }

    @Test
    fun numbersGoBeforeTheExtension() {
        assertEquals("photo (2).jpg", SafeFileName.from("photo.jpg").numbered(2).value)
        assertEquals("README (3)", SafeFileName.from("README").numbered(3).value)
    }

    private fun clean(name: String) = SafeFileName.from(name).value
}
