package com.manishsubah.freesetu

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.manishsubah.freesetu.background.TransferServiceStarter
import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.storage.ContentUriSource
import com.manishsubah.freesetu.feature.transfer.FilePicker

private val ANY_FILE = arrayOf("*/*")

internal class AndroidFilePicker(private val service: TransferServiceStarter) : FilePicker {
    @Composable
    override fun rememberLauncher(onPicked: (List<FileSource>) -> Unit): () -> Unit {
        // The application's resolver, because a transfer can outlive the activity.
        val resolver = LocalContext.current.applicationContext.contentResolver
        val launcher = rememberLauncherForActivityResult(OpenMultipleDocuments()) { uris ->
            if (uris.isEmpty()) return@rememberLauncherForActivityResult
            service.keepReadable(uris)
            onPicked(uris.map { ContentUriSource(resolver, it) })
        }
        return { launcher.launch(ANY_FILE) }
    }
}
