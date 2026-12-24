package com.manishsubah.freesetu.core.storage

import androidx.room3.Room
import com.manishsubah.freesetu.core.domain.PairedDevices
import kotlinx.coroutines.CoroutineDispatcher
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFilePermissions

private const val DATABASE_NAME = "free-setu.db"

/**
 * Keeps the paired devices in [folder], which only its owner can open.
 *
 * The list holds no secrets, but it decides who may connect. Nobody else may be able to add a device to it.
 */
fun savedPairedDevices(ioDispatcher: CoroutineDispatcher, folder: Path): PairedDevices =
    roomPairedDevices(ioDispatcher, folder)

internal fun roomPairedDevices(ioDispatcher: CoroutineDispatcher, folder: Path) = RoomPairedDevices(ioDispatcher) {
    Files.createDirectories(folder)
    // Null on Windows, where the user's own app folder is already closed to other users.
    Files.getFileAttributeView(folder, PosixFileAttributeView::class.java)
        ?.setPermissions(PosixFilePermissions.fromString("rwx------"))
    val file = folder.resolve(DATABASE_NAME)
    setAsideIfDamaged(file.toFile())
    Room.databaseBuilder<AppDatabase>(file.toString())
}
