package com.manishsubah.freesetu.feature.transfer.connect

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import com.manishsubah.freesetu.core.designsystem.component.SuccessMessage
import com.manishsubah.freesetu.core.designsystem.permission.rememberLocalNetworkPermission
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.feature.transfer.resources.Res
import com.manishsubah.freesetu.feature.transfer.resources.address_invalid
import com.manishsubah.freesetu.feature.transfer.resources.address_label
import com.manishsubah.freesetu.feature.transfer.resources.check_laptop_key
import com.manishsubah.freesetu.feature.transfer.resources.connect
import com.manishsubah.freesetu.feature.transfer.resources.connect_help
import com.manishsubah.freesetu.feature.transfer.resources.connect_title
import com.manishsubah.freesetu.feature.transfer.resources.connected
import com.manishsubah.freesetu.feature.transfer.resources.connecting
import com.manishsubah.freesetu.feature.transfer.resources.failed
import com.manishsubah.freesetu.feature.transfer.resources.key_differs
import com.manishsubah.freesetu.feature.transfer.resources.key_matches
import com.manishsubah.freesetu.feature.transfer.resources.not_accepted
import com.manishsubah.freesetu.feature.transfer.resources.own_key
import com.manishsubah.freesetu.feature.transfer.resources.permission_needed
import com.manishsubah.freesetu.feature.transfer.resources.send_files
import com.manishsubah.freesetu.feature.transfer.resources.try_again
import com.manishsubah.freesetu.feature.transfer.resources.unreachable
import com.manishsubah.freesetu.feature.transfer.send.SendTarget
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun ConnectScreen(
    viewModel: ConnectViewModel,
    onBack: () -> Unit,
    onSendFiles: (SendTarget) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val connect = rememberLocalNetworkPermission { isGranted ->
        if (isGranted) viewModel.onConnect() else viewModel.onPermissionDenied()
    }

    ConnectContent(
        state = state,
        onBack = onBack,
        onAddressChange = viewModel::onAddressChange,
        onConnect = connect,
        onKeyMatches = viewModel::onKeyMatches,
        onKeyDiffers = viewModel::onKeyDiffers,
        onSendFiles = onSendFiles,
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
    onSendFiles: (SendTarget) -> Unit,
) {
    ScreenColumn {
        ScreenTitle(stringResource(Res.string.connect_title), onBack = onBack)
        Text(stringResource(Res.string.connect_help), textAlign = TextAlign.Center)
        OutlinedTextField(
            value = state.address,
            onValueChange = onAddressChange,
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
            is ConnectStep.Connected -> {
                SuccessMessage(stringResource(Res.string.connected))
                PrimaryButton(stringResource(Res.string.send_files), onClick = { onSendFiles(step.target) })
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

/** Hidden while another key is on screen, and once both devices have accepted each other. */
private val ConnectStep.showsOwnKey: Boolean
    get() = this !is ConnectStep.CheckKey && this !is ConnectStep.Connected

@Composable
private fun Problem(message: StringResource, action: StringResource, onAction: () -> Unit) {
    ErrorMessage(stringResource(message))
    PrimaryButton(stringResource(action), onAction)
}
