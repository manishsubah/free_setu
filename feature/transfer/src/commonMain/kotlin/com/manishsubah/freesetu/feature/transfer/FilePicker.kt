package com.manishsubah.freesetu.feature.transfer

import androidx.compose.runtime.Composable
import com.manishsubah.freesetu.core.domain.FileSource

/** The system's own file chooser. The app can read only the files that the user picks. */
interface FilePicker {
    /** Returns a function that opens the chooser. [onPicked] is not called when the user goes back. */
    @Composable
    fun rememberLauncher(onPicked: (List<FileSource>) -> Unit): () -> Unit
}
