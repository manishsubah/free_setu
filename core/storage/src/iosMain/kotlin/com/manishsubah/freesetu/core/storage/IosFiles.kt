@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.uuid.ExperimentalUuidApi::class)

package com.manishsubah.freesetu.core.storage

import androidx.room3.Room
import com.manishsubah.freesetu.core.domain.FileIOException
import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.domain.IncomingFile
import com.manishsubah.freesetu.core.domain.OpenFile
import com.manishsubah.freesetu.core.domain.PartialFileId
import com.manishsubah.freesetu.core.domain.PartialFiles
import com.manishsubah.freesetu.core.domain.SafeFileName
import kotlin.uuid.Uuid
import kotlinx.cinterop.*
import kotlinx.coroutines.CoroutineDispatcher
import platform.Foundation.*
import platform.posix.*
import platform.posix.close as closeDescriptor
import platform.posix.read as readDescriptor
import platform.posix.write as writeDescriptor

fun iosSavedData(dispatcher: CoroutineDispatcher): SavedData = RoomPairedDevices(dispatcher) {
    val folder = directory(NSApplicationSupportDirectory, "Free Setu")
    Room.databaseBuilder<AppDatabase>(name = "$folder/free-setu.db")
}

/**
 * iPhone backups can go to iCloud, so files that arrived over the local network stay out of them.
 *
 * Call it at every start. Folders of an older version are then covered too, before anything uses them.
 */
fun keepAppFoldersOutOfBackups() {
    for (location in listOf(NSDocumentDirectory, NSApplicationSupportDirectory)) {
        try {
            directory(location, "Free Setu")
        } catch (_: FileIOException) {
            // Saving a file or opening the database tries again, and stops there when it still fails.
        }
    }
}

/** Creates the folder when needed. Everything inside it stays out of backups. */
internal fun directory(location: NSSearchPathDirectory, subfolder: String): String {
    val parent = NSFileManager.defaultManager.URLForDirectory(location, NSUserDomainMask, null, true, null)
    val path = parent?.URLByAppendingPathComponent(subfolder, isDirectory = true)?.path
        ?: throw FileIOException("Could not find the app folder")
    if (!NSFileManager.defaultManager.createDirectoryAtPath(path, true, null, null)) {
        throw FileIOException("Could not create the app folder")
    }
    if (!NSURL.fileURLWithPath(path, isDirectory = true).setResourceValue(true, NSURLIsExcludedFromBackupKey, null)) {
        throw FileIOException("Could not keep the app folder out of backups")
    }
    return path
}

/** Publish a complete file with an exclusive hard link. No rename is allowed to replace a user's file. */
class IosDownloads : FileSink, PartialFiles {
    private val documents by lazy { directory(NSDocumentDirectory, "Free Setu") }
    private val partials by lazy { directory(NSApplicationSupportDirectory, "Free Setu/Partials") }

    override fun hasSpaceFor(size: Long): Boolean {
        val attributes = NSFileManager.defaultManager.attributesOfFileSystemForPath(documents, null)
        val available = attributes?.get(NSFileSystemFreeSize) as? NSNumber ?: return false
        return size >= 0 && size.toULong() <= available.unsignedLongLongValue
    }

    override fun create(name: SafeFileName): IncomingFile {
        val id = PartialFileId(Uuid.random().toString())
        val path = partialPath(id) ?: throw FileIOException("Could not create a temporary file")
        val fd = open(path, O_WRONLY or O_CREAT or O_EXCL or O_NOFOLLOW, 384)
        if (fd < 0) throw FileIOException("Could not create a temporary file")
        return PendingFile(id, fd, path, documents, name)
    }

    override fun read(id: PartialFileId): OpenFile? {
        val path = partialPath(id) ?: return null
        return try {
            openIosFile(path, id.value)
        } catch (_: FileIOException) {
            null
        }
    }

    override fun reopen(id: PartialFileId, name: SafeFileName): IncomingFile? {
        val path = partialPath(id) ?: return null
        val fd = open(path, O_WRONLY or O_APPEND or O_NOFOLLOW)
        return if (fd < 0) null else PendingFile(id, fd, path, documents, name)
    }

    override fun delete(id: PartialFileId) {
        partialPath(id)?.let { unlink(it) }
    }

    private fun partialPath(id: PartialFileId): String? =
        id.value.takeIf { Uuid.parseOrNull(it)?.toString() == it }?.let { "$partials/$it.part" }
}

internal fun openIosFile(path: String, name: String): OpenFile {
    val fd = open(path, O_RDONLY or O_NOFOLLOW or O_NONBLOCK)
    if (fd < 0) throw FileIOException("Could not read the file")
    try {
        val size = memScoped {
            val info = alloc<stat>()
            if (fstat(fd, info.ptr) != 0 || (info.st_mode.toInt() and S_IFMT) != S_IFREG) {
                throw FileIOException("This is not a regular file")
            }
            info.st_size
        }
        return DescriptorFile(fd, name, size)
    } catch (error: Throwable) {
        closeDescriptor(fd)
        throw error
    }
}

private class DescriptorFile(
    private val fd: Int,
    override val name: String,
    override val size: Long,
) : OpenFile {
    override fun read(buffer: ByteArray): Int {
        if (buffer.isEmpty()) return 0
        return buffer.usePinned {
            var count: Long
            do {
                count = readDescriptor(fd, it.addressOf(0), buffer.size.toULong())
            } while (count < 0 && errno == EINTR)
            if (count < 0) throw FileIOException("Could not read the file")
            if (count == 0L) -1 else count.toInt()
        }
    }

    override fun close() {
        closeDescriptor(fd)
    }
}

private class PendingFile(
    override val id: PartialFileId,
    private val fd: Int,
    private val path: String,
    private val documents: String,
    private val desired: SafeFileName,
) : IncomingFile {
    private var keepPartial = false

    override fun write(buffer: ByteArray, count: Int) {
        require(count in 0..buffer.size)
        buffer.usePinned {
            var offset = 0
            while (offset < count) {
                val wrote = writeDescriptor(fd, it.addressOf(offset), (count - offset).toULong())
                if (wrote < 0 && errno == EINTR) continue
                if (wrote <= 0) throw FileIOException("Could not write the received file")
                offset += wrote.toInt()
            }
        }
    }

    override fun finish(): SafeFileName {
        if (fsync(fd) != 0) throw FileIOException("Could not save the received file")
        val directory = open(documents, O_RDONLY or O_DIRECTORY or O_NOFOLLOW)
        if (directory < 0) throw FileIOException("Could not open the download folder")
        try {
            for (index in 1..10_000) {
                val name = if (index == 1) desired else desired.numbered(index)
                if (linkat(AT_FDCWD, path, directory, name.value, 0) == 0) return name
                if (errno != EEXIST) break
            }
            throw FileIOException("Could not publish the received file")
        } finally {
            closeDescriptor(directory)
        }
    }

    override fun keep() {
        keepPartial = true
    }

    override fun close() {
        closeDescriptor(fd)
        if (!keepPartial) unlink(path)
    }
}
