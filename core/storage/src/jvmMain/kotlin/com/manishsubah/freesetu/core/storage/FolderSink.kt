package com.manishsubah.freesetu.core.storage

import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.IncomingFile
import com.manishsubah.freesetu.core.domain.SafeFileName
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.util.UUID

private const val COUNTED_NAMES = 100
private const val RANDOM_NAMES = 10

/** Saves received files in [folder], and creates the folder when it is first needed. */
class FolderSink(folder: Path) : FileSink {

    private val folder = folder.toAbsolutePath().normalize()

    override fun hasSpaceFor(size: Long): Boolean {
        val existing = generateSequence(folder) { it.parent }.first { Files.exists(it) }
        return Files.getFileStore(existing).usableSpace > size
    }

    override fun create(name: SafeFileName): IncomingFile {
        Files.createDirectories(folder)
        return PartialFile(name)
    }

    /** Uses a random hidden name until the file is complete, so nobody opens half a file. */
    private inner class PartialFile(private val name: SafeFileName) : IncomingFile {
        private val partial = folder.resolve(".${UUID.randomUUID()}.part")
        private val output = Files.newOutputStream(partial, CREATE_NEW, WRITE)

        init {
            // Closing the app in the middle of a transfer skips close().
            partial.toFile().deleteOnExit()
        }

        override fun write(buffer: ByteArray, count: Int) = output.write(buffer, 0, count)

        override fun finish(): SafeFileName {
            output.close()
            val (finalName, finalPath) = reserve()
            try {
                // REPLACE_EXISTING deletes the empty file first, and then another transfer could take its name.
                Files.move(partial, finalPath, ATOMIC_MOVE)
            } catch (e: IOException) {
                Files.deleteIfExists(finalPath)
                throw e
            }
            return finalName
        }

        override fun close() {
            output.close()
            Files.deleteIfExists(partial)
        }

        /** Creates an empty file under a free name first, so two transfers can never pick the same one. */
        private fun reserve(): Pair<SafeFileName, Path> {
            for (candidate in possibleNames()) {
                try {
                    return candidate to Files.createFile(pathInFolder(candidate))
                } catch (_: FileAlreadyExistsException) {
                    // Try the next name.
                }
            }
            throw IOException("Too many files have the same name")
        }

        private fun possibleNames(): Sequence<SafeFileName> = sequence {
            yield(name)
            for (number in 2..COUNTED_NAMES) yield(name.numbered(number))
            repeat(RANDOM_NAMES) { yield(name.withRandomNumber()) }
        }
    }

    /** [SafeFileName] already prevents escaping the folder. This is a second, independent check. */
    private fun pathInFolder(name: SafeFileName): Path {
        val path = try {
            folder.resolve(name.value).normalize()
        } catch (e: InvalidPathException) {
            throw IOException("This system does not allow the file name", e)
        }
        if (path.parent != folder) throw IOException("The file name points outside the save folder")
        return path
    }
}
