package com.manishsubah.freesetu.core.storage

import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.IncomingFile
import com.manishsubah.freesetu.core.domain.SafeFileName
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.util.UUID

private const val MAX_FILES_WITH_SAME_NAME = 1000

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
                Files.move(partial, finalPath, REPLACE_EXISTING)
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
            for (number in 1..MAX_FILES_WITH_SAME_NAME) {
                val candidate = if (number == 1) name else name.numbered(number)
                try {
                    return candidate to Files.createFile(pathInFolder(candidate))
                } catch (_: FileAlreadyExistsException) {
                    // Try the next number.
                }
            }
            throw IOException("Too many files have the same name")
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
