package com.manishsubah.freesetu.receive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.ReceiveFailure
import com.manishsubah.freesetu.resources.Res
import com.manishsubah.freesetu.resources.accept
import com.manishsubah.freesetu.resources.address_emulator
import com.manishsubah.freesetu.resources.address_help
import com.manishsubah.freesetu.resources.allow
import com.manishsubah.freesetu.resources.check_phone_key
import com.manishsubah.freesetu.resources.decline
import com.manishsubah.freesetu.resources.file_offered
import com.manishsubah.freesetu.resources.listen_failed
import com.manishsubah.freesetu.resources.no_network
import com.manishsubah.freesetu.resources.own_key
import com.manishsubah.freesetu.resources.phone_connected
import com.manishsubah.freesetu.resources.receive_cannot_save
import com.manishsubah.freesetu.resources.receive_damaged
import com.manishsubah.freesetu.resources.receive_interrupted
import com.manishsubah.freesetu.resources.receive_no_space
import com.manishsubah.freesetu.resources.receive_title
import com.manishsubah.freesetu.resources.received
import com.manishsubah.freesetu.resources.receiving
import com.manishsubah.freesetu.resources.refuse
import com.manishsubah.freesetu.resources.starting
import com.manishsubah.freesetu.ui.KeyText
import com.manishsubah.freesetu.ui.TransferProgressBar
import com.manishsubah.freesetu.ui.fileSizeText
import org.jetbrains.compose.resources.stringResource

/** The address an Android emulator uses to reach the computer it runs on. */
private const val HOST_SEEN_FROM_EMULATOR = "10.0.2.2"

@Composable
fun ReceiveScreen(viewModel: ReceiveViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    when (val current = state) {
        ReceiveUiState.Starting -> {
            CircularProgressIndicator()
            Text(stringResource(Res.string.starting))
        }
        ReceiveUiState.Failed -> Text(
            text = stringResource(Res.string.listen_failed),
            color = MaterialTheme.colorScheme.error,
        )
        is ReceiveUiState.Listening -> ListeningContent(
            state = current,
            onAllow = viewModel::onAllow,
            onRefuse = viewModel::onRefuse,
            onAcceptFile = viewModel::onAcceptFile,
            onDeclineFile = viewModel::onDeclineFile,
        )
    }
}

@Composable
private fun ListeningContent(
    state: ReceiveUiState.Listening,
    onAllow: (KeyFingerprint) -> Unit,
    onRefuse: () -> Unit,
    onAcceptFile: (FileOffer) -> Unit,
    onDeclineFile: (FileOffer) -> Unit,
) {
    val keyToCheck = state.keyToCheck
    if (keyToCheck != null) {
        Text(stringResource(Res.string.check_phone_key), style = MaterialTheme.typography.titleMedium)
        KeyText(keyToCheck)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onRefuse) { Text(stringResource(Res.string.refuse)) }
            Button(onClick = { onAllow(keyToCheck) }) { Text(stringResource(Res.string.allow)) }
        }
        return
    }
    state.offer?.let { offer ->
        Text(stringResource(Res.string.file_offered), style = MaterialTheme.typography.titleMedium)
        Text(offer.name.value, style = MaterialTheme.typography.titleLarge)
        Text(fileSizeText(offer.size))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { onDeclineFile(offer) }) { Text(stringResource(Res.string.decline)) }
            Button(onClick = { onAcceptFile(offer) }) { Text(stringResource(Res.string.accept)) }
        }
        return
    }
    val transfer = state.transfer
    if (transfer is ReceiveStatus.Receiving) {
        Text(
            text = stringResource(Res.string.receiving, transfer.progress.fileName),
            style = MaterialTheme.typography.titleMedium,
        )
        TransferProgressBar(transfer.progress)
        return
    }

    Text(stringResource(Res.string.receive_title), style = MaterialTheme.typography.headlineSmall)
    if (transfer != null) {
        TransferResult(transfer)
    } else if (state.isPhoneConnected) {
        Text(
            text = stringResource(Res.string.phone_connected),
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.titleLarge,
        )
    }
    Addresses(state.addresses)
    Text(stringResource(Res.string.own_key), style = MaterialTheme.typography.labelLarge)
    KeyText(state.ownKey)
}

@Composable
private fun TransferResult(status: ReceiveStatus) {
    when (status) {
        is ReceiveStatus.Receiving -> Unit
        is ReceiveStatus.Received -> Text(
            text = stringResource(Res.string.received, status.fileName),
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.titleLarge,
        )
        is ReceiveStatus.Failed -> {
            val message = when (status.reason) {
                ReceiveFailure.Interrupted -> Res.string.receive_interrupted
                ReceiveFailure.Damaged -> Res.string.receive_damaged
                ReceiveFailure.NotEnoughSpace -> Res.string.receive_no_space
                ReceiveFailure.CannotSave -> Res.string.receive_cannot_save
            }
            Text(stringResource(message, status.fileName), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun Addresses(addresses: List<PeerAddress>) {
    if (addresses.isEmpty()) {
        Text(stringResource(Res.string.no_network), color = MaterialTheme.colorScheme.error)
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
