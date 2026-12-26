package com.manishsubah.freesetu

import com.manishsubah.freesetu.core.storage.DesktopDownloads
import com.manishsubah.freesetu.feature.settings.DownloadFolderActions
import com.manishsubah.freesetu.feature.settings.FolderChoice
import java.awt.EventQueue
import java.awt.KeyboardFocusManager
import java.nio.file.Path
import javax.swing.JFileChooser
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

internal class DesktopFolderActions(private val downloads: DesktopDownloads) : DownloadFolderActions {
    private fun choice(path: Path) = FolderChoice(path.toString(), path != downloads.default)

    override suspend fun current() = choice(downloads.current())

    override suspend fun choose(title: String): FolderChoice? {
        val selected = pickDirectory(title) ?: return null
        return choice(downloads.choose(selected))
    }

    override suspend fun reset() = FolderChoice(downloads.reset().toString(), false)
    override suspend fun open() = downloads.openFolder()
}

/** The chooser runs on the event thread. Validation and persistence run on the I/O dispatcher. */
private suspend fun pickDirectory(title: String): Path? = suspendCancellableCoroutine { continuation ->
    EventQueue.invokeLater {
        if (!continuation.isActive) return@invokeLater
        try {
            val window = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
            val chooser = JFileChooser().apply {
                dialogTitle = title
                fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                isAcceptAllFileFilterUsed = false
            }
            val approved = chooser.showOpenDialog(window) == JFileChooser.APPROVE_OPTION
            continuation.resume(if (approved) chooser.selectedFile?.toPath() else null)
        } catch (e: Exception) {
            continuation.resumeWithException(e)
        }
    }
}
