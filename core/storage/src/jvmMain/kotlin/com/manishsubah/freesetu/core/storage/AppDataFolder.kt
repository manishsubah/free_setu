package com.manishsubah.freesetu.core.storage

import com.manishsubah.freesetu.core.domain.APP_NAME
import java.nio.file.Path

/** The folder where this system expects apps to keep their own data. The user does not normally open it. */
fun appDataFolder(): Path =
    appDataFolder(System.getProperty("os.name"), Path.of(System.getProperty("user.home")), System.getenv())

internal fun appDataFolder(system: String, home: Path, environment: Map<String, String>): Path {
    fun folderFrom(variable: String) = environment[variable]?.takeIf { it.isNotBlank() }?.let(Path::of)
    val parent = when {
        system.startsWith("Mac") -> home.resolve("Library").resolve("Application Support")
        // Local and not Roaming: a roaming folder is copied to other computers, and the key must stay on this one.
        system.startsWith("Windows") -> folderFrom("LOCALAPPDATA") ?: home.resolve("AppData").resolve("Local")
        else -> folderFrom("XDG_DATA_HOME") ?: home.resolve(".local").resolve("share")
    }
    return parent.resolve(APP_NAME)
}
