package com.manishsubah.freesetu.feature.transfer.connect

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manishsubah.freesetu.core.designsystem.component.ChoiceButtons
import com.manishsubah.freesetu.core.designsystem.component.ErrorMessage
import com.manishsubah.freesetu.core.designsystem.component.KeyText
import com.manishsubah.freesetu.core.designsystem.component.LoadingMessage
import com.manishsubah.freesetu.core.designsystem.component.Panel
import com.manishsubah.freesetu.core.designsystem.component.PanelTitle
import com.manishsubah.freesetu.core.designsystem.component.PrimaryButton
import com.manishsubah.freesetu.core.designsystem.component.ScreenColumn
import com.manishsubah.freesetu.core.designsystem.component.ScreenTitle
import com.manishsubah.freesetu.core.designsystem.component.SecondaryButton
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.MAX_FILES_PER_TRANSFER
import com.manishsubah.freesetu.feature.transfer.FilePicker
import com.manishsubah.freesetu.feature.transfer.rememberLocalNetworkPermission
import com.manishsubah.freesetu.feature.transfer.resources.Res
import com.manishsubah.freesetu.feature.transfer.resources.address_invalid
import com.manishsubah.freesetu.feature.transfer.resources.address_label
import com.manishsubah.freesetu.feature.transfer.resources.arrow_back
import com.manishsubah.freesetu.feature.transfer.resources.back
import com.manishsubah.freesetu.feature.transfer.resources.cancel
import com.manishsubah.freesetu.feature.transfer.resources.check_laptop_key
import com.manishsubah.freesetu.feature.transfer.resources.choose_files
import com.manishsubah.freesetu.feature.transfer.resources.connect
import com.manishsubah.freesetu.feature.transfer.resources.connect_help
import com.manishsubah.freesetu.feature.transfer.resources.connect_title
import com.manishsubah.freesetu.feature.transfer.resources.connecting
import com.manishsubah.freesetu.feature.transfer.resources.failed
import com.manishsubah.freesetu.feature.transfer.resources.key_differs
import com.manishsubah.freesetu.feature.transfer.resources.key_matches
import com.manishsubah.freesetu.feature.transfer.resources.not_accepted
import com.manishsubah.freesetu.feature.transfer.resources.opening_files
import com.manishsubah.freesetu.feature.transfer.resources.own_key
import com.manishsubah.freesetu.feature.transfer.resources.permission_needed
import com.manishsubah.freesetu.feature.transfer.resources.send_cancelled
import com.manishsubah.freesetu.feature.transfer.resources.sending
import com.manishsubah.freesetu.feature.transfer.resources.too_many_files
import com.manishsubah.freesetu.feature.transfer.resources.try_again
import com.manishsubah.freesetu.feature.transfer.resources.unreachable
import com.manishsubah.freesetu.feature.transfer.resources.waiting_for_answer
import com.manishsubah.freesetu.feature.transfer.resources.waiting_for_answer_files
import com.manishsubah.freesetu.feature.transfer.ui.TransferProgressBar
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

@Composable
fun ConnectScreen(
    viewModel: ConnectViewModel,
    onBack: () -> Unit,
    filePicker: FilePicker = koinInject(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val connect = rememberLocalNetworkPermission { isGranted ->
        if (isGranted) viewModel.onConnect() else viewModel.onPermissionDenied()
    }
    val chooseFiles = filePicker.rememberLauncher(viewModel::onFilesPicked)

    ConnectContent(
        state = state,
        onBack = onBack,
        onAddressChange = viewModel::onAddressChange,
        onConnect = connect,
        onKeyMatches = viewModel::onKeyMatches,
        onKeyDiffers = viewModel::onKeyDiffers,
        onChooseFiles = chooseFiles,
        onCancelSending = viewModel::onCancelSending,
    )
}

@Composable
private fun ConnectContent(
    state: ConnectUiState,
    onBack: () -> Unit,
    onAddressChange: (String) -> Unit,
    onConnect: () -> Unit,
    onKeyMatches: (KeyFingerprint) -> Unit,
    onKeyDiffers: () -> Unit,
    onChooseFiles: () -> Unit,
    onCancelSending: () -> Unit,
) {
    ScreenColumn {
        ScreenTitle(stringResource(Res.string.connect_title)) {
            IconButton(onClick = onBack) {
                Icon(painterResource(Res.drawable.arrow_back), contentDescription = stringResource(Res.string.back))
            }
        }
        Text(stringResource(Res.string.connect_help), textAlign = TextAlign.Center)
        OutlinedTextField(
            value = state.address,
            onValueChange = onAddressChange,
            enabled = !state.step.isBusySending,
            label = { Text(stringResource(Res.string.address_label)) },
            modifier = Modifier.fillMaxWidth(),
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
            ConnectStep.EnterAddress -> PrimaryButton(stringResource(Res.string.connect), onConnect)
            ConnectStep.InvalidAddress -> Problem(Res.string.address_invalid, Res.string.connect, onConnect)
            ConnectStep.PermissionNeeded -> Problem(Res.string.permission_needed, Res.string.try_again, onConnect)
            ConnectStep.NotAccepted -> Problem(Res.string.not_accepted, Res.string.try_again, onConnect)
            ConnectStep.Unreachable -> Problem(Res.string.unreachable, Res.string.try_again, onConnect)
            ConnectStep.Failed -> Problem(Res.string.failed, Res.string.try_again, onConnect)
            ConnectStep.Connecting -> LoadingMessage(stringResource(Res.string.connecting))
            is ConnectStep.CheckKey -> Panel {
                PanelTitle(stringResource(Res.string.check_laptop_key))
                KeyText(step.key.hex)
                ChoiceButtons(
                    noText = stringResource(Res.string.key_differs),
                    onNo = onKeyDiffers,
                    yesText = stringResource(Res.string.key_matches),
                    onYes = { onKeyMatches(step.key) },
                )
            }
            is ConnectStep.ReadyToSend -> {
                SendResult(step.lastResult)
                PrimaryButton(stringResource(Res.string.choose_files), onChooseFiles)
            }
            ConnectStep.TooManyFiles -> {
                ErrorMessage(stringResource(Res.string.too_many_files, MAX_FILES_PER_TRANSFER))
                PrimaryButton(stringResource(Res.string.choose_files), onChooseFiles)
            }
            ConnectStep.Cancelled -> Problem(Res.string.send_cancelled, Res.string.choose_files, onChooseFiles)
            ConnectStep.OpeningFiles -> Waiting(stringResource(Res.string.opening_files), onCancelSending)
            is ConnectStep.WaitingForAnswer -> Waiting(waitingText(step.fileNames), onCancelSending)
            is ConnectStep.Sending -> {
                Text(stringResource(Res.string.sending, step.progress.fileName), textAlign = TextAlign.Center)
                TransferProgressBar(step.progress)
                SecondaryButton(stringResource(Res.string.cancel), onCancelSending)
            }
        }

        state.ownKey?.takeIf { state.step.showsOwnKey }?.let {
            Panel {
                PanelTitle(stringResource(Res.string.own_key))
                KeyText(it.hex)
            }
        }
    }
}

private val ConnectStep.isBusySending: Boolean
    get() = this == ConnectStep.OpeningFiles || this is ConnectStep.WaitingForAnswer || this is ConnectStep.Sending

private val ConnectStep.canChooseFiles: Boolean
    get() = this is ConnectStep.ReadyToSend || this == ConnectStep.TooManyFiles || this == ConnectStep.Cancelled

/** Hidden while another key is on screen, and once both devices have accepted each other. */
private val ConnectStep.showsOwnKey: Boolean
    get() = this !is ConnectStep.CheckKey && !canChooseFiles && !isBusySending

@Composable
private fun waitingText(fileNames: List<String>): String =
    fileNames.singleOrNull()?.let { stringResource(Res.string.waiting_for_answer, it) }
        ?: pluralStringResource(Res.plurals.waiting_for_answer_files, fileNames.size, fileNames.size)

@Composable
private fun Waiting(message: String, onCancel: () -> Unit) {
    LoadingMessage(message)
    SecondaryButton(stringResource(Res.string.cancel), onCancel)
}

@Composable
private fun Problem(message: StringResource, action: StringResource, onAction: () -> Unit) {
    ErrorMessage(stringResource(message))
    PrimaryButton(stringResource(action), onAction)
}
