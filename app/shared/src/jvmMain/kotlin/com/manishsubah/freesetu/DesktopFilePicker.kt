package com.manishsubah.freesetu

import androidx.compose.runtime.Composable
import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.storage.PathSource
import com.manishsubah.freesetu.feature.transfer.FilePicker
import com.manishsubah.freesetu.resources.Res
import com.manishsubah.freesetu.resources.choose_files
import java.awt.EventQueue
import java.awt.FileDialog
import java.awt.Frame
import java.awt.KeyboardFocusManager
import java.nio.file.Path
import org.jetbrains.compose.resources.stringResource

/** The file dialog of the system. Java's own JFileChooser would look foreign on every computer. */
internal class DesktopFilePicker(private val showDialog: (title: String) -> List<Path> = ::showFileDialog) : FilePicker {

    private var isOpen = false

    @Composable
    override fun rememberLauncher(onPicked: (List<FileSource>) -> Unit): () -> Unit {
        val title = stringResource(Res.string.choose_files)
        return { open(title, onPicked) }
    }

    internal fun open(title: String, onPicked: (List<FileSource>) -> Unit) {
        // Both clicks of a double click come before the first dialog can block them.
        if (isOpen) return
        isOpen = true
        // Later, because the dialog blocks this event until it closes, and Compose must finish the click first.
        EventQueue.invokeLater {
            val paths = try {
                showDialog(title)
            } finally {
                isOpen = false
            }
            if (paths.isNotEmpty()) onPicked(paths.map(::PathSource))
        }
    }
}

private fun showFileDialog(title: String): List<Path> {
    val window = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow as? Frame
    val dialog = FileDialog(window, title, FileDialog.LOAD)
    dialog.isMultipleMode = true
    dialog.isVisible = true
    return dialog.files.map { it.toPath() }.also { dialog.dispose() }
}
