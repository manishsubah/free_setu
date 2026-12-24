package com.manishsubah.freesetu.core.storage

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

class AppDataFolderTest {

    private val home = Path.of("home")

    @Test
    fun everySystemHasItsOwnPlace() {
        assertEquals(
            home.resolve("Library").resolve("Application Support").resolve("Free Setu"),
            appDataFolder("Mac OS X", home, emptyMap()),
        )
        assertEquals(
            Path.of("local").resolve("Free Setu"),
            appDataFolder("Windows 11", home, mapOf("LOCALAPPDATA" to "local")),
        )
        assertEquals(
            Path.of("data").resolve("Free Setu"),
            appDataFolder("Linux", home, mapOf("XDG_DATA_HOME" to "data")),
        )
    }

    @Test
    fun aMissingSettingHasADefault() {
        assertEquals(
            home.resolve("AppData").resolve("Local").resolve("Free Setu"),
            appDataFolder("Windows 11", home, emptyMap()),
        )
        assertEquals(
            home.resolve(".local").resolve("share").resolve("Free Setu"),
            appDataFolder("Linux", home, mapOf("XDG_DATA_HOME" to "")),
        )
    }
}
