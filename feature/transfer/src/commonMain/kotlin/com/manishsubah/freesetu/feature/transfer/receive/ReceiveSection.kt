package com.manishsubah.freesetu.feature.transfer.receive

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manishsubah.freesetu.core.designsystem.component.ErrorMessage
import com.manishsubah.freesetu.core.designsystem.component.LoadingMessage
import com.manishsubah.freesetu.core.designsystem.component.SecondaryButton
import com.manishsubah.freesetu.feature.transfer.resources.Res
import com.manishsubah.freesetu.feature.transfer.resources.cancel
import com.manishsubah.freesetu.feature.transfer.resources.listen_failed
import com.manishsubah.freesetu.feature.transfer.resources.no_network
import com.manishsubah.freesetu.feature.transfer.resources.receive_title
import com.manishsubah.freesetu.feature.transfer.resources.receiving
import com.manishsubah.freesetu.feature.transfer.resources.starting
import com.manishsubah.freesetu.feature.transfer.resources.waiting_resume
import com.manishsubah.freesetu.feature.transfer.ui.TransferProgressBar
import org.jetbrains.compose.resources.stringResource

/** Whether this device is ready, and the files it is receiving. */
@Composable
fun ReceiveSection(viewModel: ReceiveViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    when (val current = state) {
        ReceiveUiState.Starting -> LoadingMessage(stringResource(Res.string.starting))
        ReceiveUiState.Failed -> ErrorMessage(stringResource(Res.string.listen_failed))
        // The Devices screen asks for the permission, because the search needs the same one.
        ReceiveUiState.NotAllowed -> Unit
        is ReceiveUiState.Listening -> ListeningContent(current, onCancel = viewModel::onCancel)
    }
}

@Composable
private fun ListeningContent(state: ReceiveUiState.Listening, onCancel: () -> Unit) {
    val transfer = state.transfer
    if (transfer is ReceiveStatus.Waiting) {
        LoadingMessage(stringResource(Res.string.waiting_resume))
        Text(transfer.fileName, textAlign = TextAlign.Center)
        return
    }
    if (transfer is ReceiveStatus.Receiving) {
        Text(
            text = stringResource(Res.string.receiving, transfer.progress.fileName),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        TransferProgressBar(transfer.progress, transfer.speed)
        SecondaryButton(stringResource(Res.string.cancel), onCancel)
        return
    }

    if (state.isOnNetwork) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(9.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
            Text(stringResource(Res.string.receive_title), style = MaterialTheme.typography.labelLarge)
        }
    }
    if (transfer is ReceiveStatus.Finished) ReceiveResult(transfer.files)
    if (!state.isOnNetwork) ErrorMessage(stringResource(Res.string.no_network))
}
