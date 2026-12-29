package com.manishsubah.freesetu.core.storage

import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.IncomingFile
import com.manishsubah.freesetu.core.domain.OpenFile
import com.manishsubah.freesetu.core.domain.PartialFileId
import com.manishsubah.freesetu.core.domain.PartialFiles
import com.manishsubah.freesetu.core.domain.SafeFileName
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.OpenOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.io.path.deleteIfExists
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.isRegularFile
import kotlin.io.path.name

private const val COUNTED_NAMES = 100
private const val RANDOM_NAMES = 10

private val PARTIAL_NAME = Regex("""\.[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\.part""")

/** Android also deletes hidden files after a week. */
private val TIME_TO_CONTINUE = Duration.ofDays(7)

/** Saves received files in [folder], and creates the folder when it is first needed. */
class FolderSink internal constructor(
    folder: Path,
    private val custom: Boolean,
    private val mark: DownloadMark,
) : FileSink, PartialFiles {

    constructor(folder: Path, custom: Boolean = false) : this(folder, custom, systemDownloadMark())

    private val folder = folder.toAbsolutePath().normalize()

    override val customFolder = if (custom) this.folder.toString() else null
    private val prefix = if (custom) ".free-setu-" else "."

    private fun isPartial(name: String) =
        name.startsWith(prefix) && PARTIAL_NAME.matches("." + name.removePrefix(prefix))

    internal fun verifyFolder() {
        // The default Downloads directory and its app subfolder may not exist before acceptance.
        // Check both at each operation, since the receiver may have waited for consent or a restart.
        val redirected = if (custom) {
            folder.toRealPath() != folder || !Files.isDirectory(folder, NOFOLLOW_LINKS)
        } else {
            Files.isSymbolicLink(folder) || folder.parent?.let(Files::isSymbolicLink) == true
        }
        if (redirected) throw IOException("The download folder changed")
    }

    internal fun prepareFolder() {
        verifyFolder()
        if (!custom) {
            Files.createDirectories(folder)
            verifyFolder()
        }
    }

    override fun hasSpaceFor(size: Long): Boolean {
        verifyFolder()
        val existing = generateSequence(folder) { it.parent }.first { Files.exists(it) }
        return Files.getFileStore(existing).usableSpace > size
    }

    override fun create(name: SafeFileName): IncomingFile {
        prepareFolder()
        deleteExpired
        return PartialFile(name, folder.resolve("$prefix${UUID.randomUUID()}.part"), CREATE_NEW)
    }

    override fun read(id: PartialFileId): OpenFile? = existingPartial(id)?.let { PathSource(it).open() }

    override fun reopen(id: PartialFileId, name: SafeFileName): IncomingFile? =
        existingPartial(id)?.let { PartialFile(name, it, APPEND) }

    override fun delete(id: PartialFileId) {
        existingPartial(id)?.let(Files::deleteIfExists)
    }

    private fun existingPartial(id: PartialFileId): Path? {
        // Only names that this class gives, so an id can never lead to another file.
        if (!isPartial(id.value)) return null
        verifyFolder()
        return folder.resolve(id.value).takeIf { it.isRegularFile(NOFOLLOW_LINKS) }
    }

    /** A crash or a lost connection can leave them behind, and the user cannot see them. */
    private val deleteExpired by lazy {
        val oldest = Instant.now().minus(TIME_TO_CONTINUE)
        Files.newDirectoryStream(folder, "$prefix*.part").use { entries ->
            for (path in entries) {
                if (!isPartial(path.name) || !path.isRegularFile(NOFOLLOW_LINKS)) continue
                try {
                    if (path.getLastModifiedTime(NOFOLLOW_LINKS).toInstant() < oldest) path.deleteIfExists()
                } catch (_: IOException) {
                    // A locked partial must not block other transfers.
                }
            }
        }
    }

    /** Uses a random hidden name until the file is complete, so nobody opens half a file. */
    private inner class PartialFile(
        private val name: SafeFileName,
        private val partial: Path,
        howToOpen: OpenOption,
    ) : IncomingFile {
        override val id = PartialFileId(partial.name)
        private val output = Files.newOutputStream(partial, howToOpen, WRITE, NOFOLLOW_LINKS)
        private var isKept = false

        override fun write(buffer: ByteArray, count: Int) = output.write(buffer, 0, count)

        override fun finish(): SafeFileName {
            output.close()
            verifyFolder()
            if (!partial.isRegularFile(NOFOLLOW_LINKS)) throw IOException("Missing partial file")
            // Before the file gets its real name, so it is never visible without the mark.
            markAsDownloaded()
            val (finalName, finalPath) = reserve()
            try {
                // REPLACE_EXISTING deletes the empty file first, and then another transfer could take its name.
                Files.move(partial, finalPath, ATOMIC_MOVE)
            } catch (e: IOException) {
                verifyFolder()
                Files.deleteIfExists(finalPath)
                throw e
            }
            return finalName
        }

        private fun markAsDownloaded() = try {
            mark.addTo(partial)
        } catch (_: IOException) {
            // Losing the whole file would be worse than losing the warning.
        }

        override fun keep() {
            isKept = true
        }

        override fun close() {
            try {
                output.close()
            } finally {
                if (!isKept) {
                    verifyFolder()
                    Files.deleteIfExists(partial)
                }
            }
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
