package com.manishsubah.freesetu.connect

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manishsubah.freesetu.FilePicker
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.Refusal
import com.manishsubah.freesetu.core.domain.SendOutcome
import com.manishsubah.freesetu.rememberLocalNetworkPermission
import com.manishsubah.freesetu.resources.Res
import com.manishsubah.freesetu.resources.address_invalid
import com.manishsubah.freesetu.resources.address_label
import com.manishsubah.freesetu.resources.cancel
import com.manishsubah.freesetu.resources.check_laptop_key
import com.manishsubah.freesetu.resources.choose_file
import com.manishsubah.freesetu.resources.connect
import com.manishsubah.freesetu.resources.connect_help
import com.manishsubah.freesetu.resources.connect_title
import com.manishsubah.freesetu.resources.connected
import com.manishsubah.freesetu.resources.connecting
import com.manishsubah.freesetu.resources.failed
import com.manishsubah.freesetu.resources.key_differs
import com.manishsubah.freesetu.resources.key_matches
import com.manishsubah.freesetu.resources.not_accepted
import com.manishsubah.freesetu.resources.opening_file
import com.manishsubah.freesetu.resources.own_key
import com.manishsubah.freesetu.resources.permission_needed
import com.manishsubah.freesetu.resources.send_busy
import com.manishsubah.freesetu.resources.send_declined
import com.manishsubah.freesetu.resources.send_interrupted
import com.manishsubah.freesetu.resources.send_no_space
import com.manishsubah.freesetu.resources.send_not_saved
import com.manishsubah.freesetu.resources.send_unreadable
import com.manishsubah.freesetu.resources.sending
import com.manishsubah.freesetu.resources.sent
import com.manishsubah.freesetu.resources.try_again
import com.manishsubah.freesetu.resources.unreachable
import com.manishsubah.freesetu.resources.waiting_for_answer
import com.manishsubah.freesetu.ui.KeyText
import com.manishsubah.freesetu.ui.TransferProgressBar
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun ConnectScreen(viewModel: ConnectViewModel, filePicker: FilePicker) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val permission = rememberLocalNetworkPermission()
    val chooseFile = filePicker.rememberLauncher(viewModel::onFilePicked)

    ConnectContent(
        state = state,
        onAddressChange = viewModel::onAddressChange,
        onConnect = {
            permission.request { isGranted ->
                if (isGranted) viewModel.onConnect() else viewModel.onPermissionDenied()
            }
        },
        onKeyMatches = viewModel::onKeyMatches,
        onKeyDiffers = viewModel::onKeyDiffers,
        onChooseFile = chooseFile,
        onCancelSending = viewModel::onCancelSending,
    )
}

@Composable
private fun ConnectContent(
    state: ConnectUiState,
    onAddressChange: (String) -> Unit,
    onConnect: () -> Unit,
    onKeyMatches: (KeyFingerprint) -> Unit,
    onKeyDiffers: () -> Unit,
    onChooseFile: () -> Unit,
    onCancelSending: () -> Unit,
) {
    Text(stringResource(Res.string.connect_title), style = MaterialTheme.typography.headlineSmall)
    Text(stringResource(Res.string.connect_help))
    OutlinedTextField(
        value = state.address,
        onValueChange = onAddressChange,
        enabled = !state.step.isBusySending,
        label = { Text(stringResource(Res.string.address_label)) },
        singleLine = true,
        isError = state.step == ConnectStep.InvalidAddress,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Uri,
            imeAction = ImeAction.Go,
            autoCorrectEnabled = false,
        ),
        keyboardActions = KeyboardActions(onGo = { onConnect() }),
    )

    when (val step = state.step) {
        ConnectStep.EnterAddress -> ConnectButton(Res.string.connect, onConnect)
        ConnectStep.InvalidAddress -> Problem(Res.string.address_invalid, Res.string.connect, onConnect)
        ConnectStep.PermissionNeeded -> Problem(Res.string.permission_needed, Res.string.try_again, onConnect)
        ConnectStep.NotAccepted -> Problem(Res.string.not_accepted, Res.string.try_again, onConnect)
        ConnectStep.Unreachable -> Problem(Res.string.unreachable, Res.string.try_again, onConnect)
        ConnectStep.Failed -> Problem(Res.string.failed, Res.string.try_again, onConnect)
        ConnectStep.Connecting -> {
            CircularProgressIndicator()
            Text(stringResource(Res.string.connecting))
        }
        is ConnectStep.CheckKey -> {
            Text(stringResource(Res.string.check_laptop_key))
            KeyText(step.key)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onKeyDiffers) { Text(stringResource(Res.string.key_differs)) }
                Button(onClick = { onKeyMatches(step.key) }) { Text(stringResource(Res.string.key_matches)) }
            }
        }
        is ConnectStep.ReadyToSend -> {
            LastResult(step.lastResult)
            Button(onClick = onChooseFile) { Text(stringResource(Res.string.choose_file)) }
        }
        ConnectStep.OpeningFile -> Waiting(stringResource(Res.string.opening_file), onCancelSending)
        is ConnectStep.WaitingForAnswer ->
            Waiting(stringResource(Res.string.waiting_for_answer, step.fileName), onCancelSending)
        is ConnectStep.Sending -> {
            Text(stringResource(Res.string.sending, step.progress.fileName))
            TransferProgressBar(step.progress)
            OutlinedButton(onClick = onCancelSending) { Text(stringResource(Res.string.cancel)) }
        }
    }

    state.ownKey?.takeIf { state.step.showsOwnKey }?.let {
        Text(stringResource(Res.string.own_key), style = MaterialTheme.typography.labelLarge)
        KeyText(it)
    }
}

private val ConnectStep.isBusySending: Boolean
    get() = this is ConnectStep.OpeningFile || this is ConnectStep.WaitingForAnswer || this is ConnectStep.Sending

/** Hidden while another key is on screen, and once both devices have accepted each other. */
private val ConnectStep.showsOwnKey: Boolean
    get() = this !is ConnectStep.CheckKey && this !is ConnectStep.ReadyToSend && !isBusySending

@Composable
private fun LastResult(result: SendOutcome?) {
    val message = when (result) {
        null -> stringResource(Res.string.connected)
        is SendOutcome.Sent -> stringResource(Res.string.sent, result.fileName)
        is SendOutcome.Refused -> stringResource(
            when (result.reason) {
                Refusal.Declined -> Res.string.send_declined
                Refusal.Busy -> Res.string.send_busy
                Refusal.NotEnoughSpace -> Res.string.send_no_space
            },
        )
        SendOutcome.FileUnreadable -> stringResource(Res.string.send_unreadable)
        SendOutcome.NotSaved -> stringResource(Res.string.send_not_saved)
        SendOutcome.Interrupted, is SendOutcome.NotConnected -> stringResource(Res.string.send_interrupted)
    }
    val isGood = result == null || result is SendOutcome.Sent
    Text(
        text = message,
        color = if (isGood) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        style = if (isGood) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge,
    )
}

@Composable
private fun Waiting(message: String, onCancel: () -> Unit) {
    CircularProgressIndicator()
    Text(message)
    OutlinedButton(onClick = onCancel) { Text(stringResource(Res.string.cancel)) }
}

@Composable
private fun Problem(message: StringResource, action: StringResource, onAction: () -> Unit) {
    Text(stringResource(message), color = MaterialTheme.colorScheme.error)
    ConnectButton(action, onAction)
}

@Composable
private fun ConnectButton(label: StringResource, onClick: () -> Unit) {
    Button(onClick = onClick) { Text(stringResource(label)) }
}
