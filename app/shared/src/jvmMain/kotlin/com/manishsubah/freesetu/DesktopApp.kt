package com.manishsubah.freesetu

import androidx.compose.foundation.border
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.DragAndDropTransferAction
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.unit.dp
import com.manishsubah.freesetu.core.designsystem.component.PrimaryButton
import com.manishsubah.freesetu.core.designsystem.component.SecondaryButton
import com.manishsubah.freesetu.core.domain.MAX_FILES_PER_TRANSFER
import com.manishsubah.freesetu.core.storage.PathSource
import com.manishsubah.freesetu.core.storage.appDataFolder
import com.manishsubah.freesetu.feature.transfer.send.SendController
import com.manishsubah.freesetu.navigation.AppNavigation
import com.manishsubah.freesetu.resources.Res
import com.manishsubah.freesetu.resources.drop_cancel
import com.manishsubah.freesetu.resources.drop_checking
import com.manishsubah.freesetu.resources.drop_choose
import com.manishsubah.freesetu.resources.drop_close
import com.manishsubah.freesetu.resources.drop_copy
import com.manishsubah.freesetu.resources.drop_hint
import com.manishsubah.freesetu.resources.drop_invalid
import com.manishsubah.freesetu.resources.drop_review
import java.awt.datatransfer.DataFlavor.javaFileListFlavor
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DesktopApp() = AppTheme {
    val sending = koinInject<SendController>()
    val scope = rememberCoroutineScope()
    var dragAction by remember { mutableStateOf<DragAndDropTransferAction?>(null) }
    var checking by remember { mutableStateOf(false) }
    // An empty result represents a rejected batch. Null means no dialog.
    var review by remember { mutableStateOf<List<Path>?>(null) }
    val target = remember {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) { dragAction = event.action }
            override fun onChanged(event: DragAndDropEvent) { dragAction = event.action }
            override fun onExited(event: DragAndDropEvent) { dragAction = null }
            override fun onEnded(event: DragAndDropEvent) { dragAction = null }

            override fun onDrop(event: DragAndDropEvent): Boolean {
                dragAction = null
                // A successful MOVE can tell the source to delete the originals.
                if (checking || review != null || event.action != DragAndDropTransferAction.Copy) return false
                val paths = try {
                    dropPaths(event.awtTransferable.getTransferData(javaFileListFlavor))
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    // The source can disappear before handing over its file list.
                    null
                }
                if (paths == null) {
                    review = emptyList()
                    return false
                }
                checking = true
                scope.launch {
                    try {
                        review = withContext(Dispatchers.IO) { validateDrop(paths, appDataFolder()) }.orEmpty()
                    } finally {
                        checking = false
                    }
                }
                return true
            }
        }
    }
    Box(Modifier.fillMaxSize().dragAndDropTarget(
        shouldStartDragAndDrop = { event ->
            !checking && review == null &&
                event.awtTransferable.isDataFlavorSupported(javaFileListFlavor)
        },
        target = target,
    )) {
        AppNavigation()
        if (dragAction != null || checking) {
            val hint = when {
                checking -> Res.string.drop_checking
                dragAction == DragAndDropTransferAction.Copy -> Res.string.drop_hint
                else -> Res.string.drop_copy
            }
            Box(Modifier.fillMaxSize().border(3.dp, MaterialTheme.colorScheme.primary), Alignment.Center) {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primary) {
                    Text(stringResource(hint), Modifier.padding(24.dp))
                }
            }
        }
    }
    review?.let { paths ->
        DropReview(paths, onDismiss = { review = null }) {
            review = null
            sending.share(paths.map(::PathSource))
        }
    }
}

@Composable
private fun DropReview(paths: List<Path>, onDismiss: () -> Unit, onChoose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            if (paths.isEmpty()) Text(stringResource(Res.string.drop_invalid, MAX_FILES_PER_TRANSFER))
            else Text(stringResource(Res.string.drop_review, paths.size))
        },
        text = {
            LazyColumn(Modifier.heightIn(max = 280.dp)) {
                items(paths) { Text(it.fileName.toString(), Modifier.padding(vertical = 6.dp)) }
            }
        },
        dismissButton = {
            if (paths.isNotEmpty()) SecondaryButton(stringResource(Res.string.drop_cancel), onDismiss)
        },
        confirmButton = {
            if (paths.isEmpty()) PrimaryButton(stringResource(Res.string.drop_close), onDismiss)
            else PrimaryButton(stringResource(Res.string.drop_choose), onChoose)
        },
    )
}
