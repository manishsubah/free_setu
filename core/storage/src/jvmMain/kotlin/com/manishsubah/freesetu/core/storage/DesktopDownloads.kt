package com.manishsubah.freesetu.core.storage

import com.manishsubah.freesetu.core.domain.ReceiveDestination
import com.manishsubah.freesetu.core.domain.UnfinishedTransfer
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** Only this computer selects a path. A peer can supply a filename, never a directory. */
class DesktopDownloads(
    private val store: DownloadFolderStore,
    val default: Path,
    private val privateFolder: Path,
    private val io: CoroutineDispatcher,
) : ReceiveDestination {
    private val defaultSink = FolderSink(default)
    @Volatile private var latest: FolderSink? = null

    suspend fun current(): Path = withContext(io) {
        store.read()?.let { checked(Path.of(it)) } ?: default
    }

    suspend fun choose(path: Path): Path = withContext(io) {
        if (!path.isAbsolute || Files.isSymbolicLink(path)) throw IOException("Choose a directory")
        val selected = checked(path.toRealPath())
        // Test real create and delete access, including on network and removable drives.
        Files.delete(Files.createTempFile(selected, ".free-setu-check-", ".tmp"))
        if (selected == default.toRealPathOrNull()) reset() else {
            store.write(selected.toString())
            selected
        }
    }

    suspend fun reset(): Path {
        store.write(null)
        return default
    }

    suspend fun openFolder(): Unit = withContext(io) {
        val path = current()
        if (path == default) Files.createDirectories(path)
        if (!Files.isDirectory(path, NOFOLLOW_LINKS)) throw IOException("Folder unavailable")
        java.awt.Desktop.getDesktop().open(path.toFile())
    }

    override suspend fun forTransfer(resume: UnfinishedTransfer?): FolderSink = withContext(io) {
        try {
            // Null in an older checkpoint means the original Downloads/Free Setu folder.
            val saved = if (resume == null) store.read() else resume.customFolder
            if (saved == null) {
                if (Files.isSymbolicLink(default)) throw IOException("Default folder redirected")
                return@withContext defaultSink
            }
            val path = checked(Path.of(saved))
            latest?.takeIf { it.customFolder == saved } ?: FolderSink(path, custom = true).also { latest = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw IOException("Download folder unavailable", e)
        }
    }

    private fun checked(path: Path): Path {
        if (!path.isAbsolute || path.parent == null || path.toRealPath() != path ||
            !Files.isDirectory(path, NOFOLLOW_LINKS) || !Files.isWritable(path) || !Files.isReadable(path) ||
            path.startsWith(privateFolder.toRealPathOrNull() ?: privateFolder.toAbsolutePath().normalize()) ||
            path.toString().any { it.isISOControl() || it.category == CharCategory.FORMAT }
        ) throw IOException("Choose an accessible download folder")
        return path
    }

    private fun Path.toRealPathOrNull() = if (Files.exists(this)) toRealPath() else null
}
