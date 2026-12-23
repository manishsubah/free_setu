package com.manishsubah.freesetu.feature.transfer.receive

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manishsubah.freesetu.core.designsystem.component.ErrorMessage
import com.manishsubah.freesetu.core.designsystem.component.KeyText
import com.manishsubah.freesetu.core.designsystem.component.LoadingMessage
import com.manishsubah.freesetu.core.designsystem.component.Panel
import com.manishsubah.freesetu.core.designsystem.component.PanelTitle
import com.manishsubah.freesetu.core.designsystem.component.SuccessMessage
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.feature.transfer.resources.Res
import com.manishsubah.freesetu.feature.transfer.resources.address_emulator
import com.manishsubah.freesetu.feature.transfer.resources.address_help
import com.manishsubah.freesetu.feature.transfer.resources.listen_failed
import com.manishsubah.freesetu.feature.transfer.resources.no_network
import com.manishsubah.freesetu.feature.transfer.resources.own_key
import com.manishsubah.freesetu.feature.transfer.resources.phone_connected
import com.manishsubah.freesetu.feature.transfer.resources.receive_title
import com.manishsubah.freesetu.feature.transfer.resources.receiving
import com.manishsubah.freesetu.feature.transfer.resources.starting
import com.manishsubah.freesetu.feature.transfer.ui.TransferProgressBar
import org.jetbrains.compose.resources.stringResource

/** The address an Android emulator uses to reach the computer it runs on. */
private const val HOST_SEEN_FROM_EMULATOR = "10.0.2.2"

/** Whether this device is ready, the files it is receiving, and how a phone can reach it. */
@Composable
fun ReceiveSection(viewModel: ReceiveViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    when (val current = state) {
        ReceiveUiState.Starting -> LoadingMessage(stringResource(Res.string.starting))
        ReceiveUiState.Failed -> ErrorMessage(stringResource(Res.string.listen_failed))
        is ReceiveUiState.Listening -> ListeningContent(current)
    }
}

@Composable
private fun ListeningContent(state: ReceiveUiState.Listening) {
    val transfer = state.transfer
    if (transfer is ReceiveStatus.Receiving) {
        Text(
            text = stringResource(Res.string.receiving, transfer.progress.fileName),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        TransferProgressBar(transfer.progress)
        return
    }

    Text(stringResource(Res.string.receive_title), style = MaterialTheme.typography.titleLarge)
    if (transfer is ReceiveStatus.Finished) {
        ReceiveResult(transfer.files)
    } else if (state.isPhoneConnected) {
        SuccessMessage(stringResource(Res.string.phone_connected))
    }
    Addresses(state.addresses)
    Panel {
        PanelTitle(stringResource(Res.string.own_key))
        KeyText(state.ownKey.hex)
    }
}

@Composable
private fun Addresses(addresses: List<PeerAddress>) {
    if (addresses.isEmpty()) {
        ErrorMessage(stringResource(Res.string.no_network))
        return
    }
    Text(stringResource(Res.string.address_help))
    addresses.forEach { Text(it.toString(), style = MaterialTheme.typography.titleLarge) }
    Text(
        text = stringResource(
            Res.string.address_emulator,
            PeerAddress(HOST_SEEN_FROM_EMULATOR, addresses.first().port).toString(),
        ),
        style = MaterialTheme.typography.bodySmall,
    )
}
