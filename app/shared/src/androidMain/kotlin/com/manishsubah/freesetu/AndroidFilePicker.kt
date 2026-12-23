package com.manishsubah.freesetu

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.storage.ContentUriSource

private val ANY_FILE = arrayOf("*/*")

internal object AndroidFilePicker : FilePicker {
    @Composable
    override fun rememberLauncher(onPicked: (FileSource) -> Unit): () -> Unit {
        // The application's resolver, because a transfer can outlive the activity.
        val resolver = LocalContext.current.applicationContext.contentResolver
        val launcher = rememberLauncherForActivityResult(OpenDocument()) { uri ->
            if (uri != null) onPicked(ContentUriSource(resolver, uri))
        }
        return { launcher.launch(ANY_FILE) }
    }
}
