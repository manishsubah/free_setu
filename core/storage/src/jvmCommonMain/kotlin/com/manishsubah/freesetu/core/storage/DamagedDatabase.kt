package com.manishsubah.freesetu.core.storage

import androidx.sqlite.SQLiteException
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.io.File
import java.io.IOException

/** From SQLite: the content is broken, or this was never a database. */
private val DAMAGED = listOf("Error code: 11,", "Error code: 26,")

/**
 * Renames [database] when its content is damaged, so that the app can start with an empty one.
 *
 * Otherwise the app could never remember a device again. Every other problem, such as a missing permission, may
 * pass, so it leaves the file alone.
 */
internal fun setAsideIfDamaged(database: File) {
    if (!database.exists() || !isDamaged(database)) return
    // SQLite keeps recent changes in these files. They belong to the damaged database.
    listOf("-wal", "-shm").forEach { File(database.path + it).delete() }
    val aside = File(database.path + ".damaged")
    aside.delete()
    if (!database.renameTo(aside)) throw IOException("The damaged database could not be renamed")
}

private fun isDamaged(database: File): Boolean = try {
    val connection = BundledSQLiteDriver().open(database.path)
    try {
        connection.prepare("PRAGMA quick_check").use { result -> !result.step() || result.getText(0) != "ok" }
    } finally {
        connection.close()
    }
} catch (e: SQLiteException) {
    DAMAGED.any { it in e.message.orEmpty() }
}
