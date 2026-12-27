package com.manishsubah.freesetu.feature.pairing.match

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manishsubah.freesetu.core.designsystem.component.ErrorMessage
import com.manishsubah.freesetu.core.designsystem.component.LoadingMessage
import com.manishsubah.freesetu.core.designsystem.component.PrimaryButton
import com.manishsubah.freesetu.core.designsystem.component.ScreenColumn
import com.manishsubah.freesetu.core.designsystem.component.ScreenTitle
import com.manishsubah.freesetu.core.designsystem.component.SecondaryButton
import com.manishsubah.freesetu.core.designsystem.component.SuccessMessage
import com.manishsubah.freesetu.core.designsystem.component.initialKeyboardFocus
import com.manishsubah.freesetu.core.designsystem.permission.rememberLocalNetworkPermission
import com.manishsubah.freesetu.core.domain.WaitingDevices
import com.manishsubah.freesetu.feature.pairing.resources.Res
import com.manishsubah.freesetu.feature.pairing.resources.address_invalid
import com.manishsubah.freesetu.feature.pairing.resources.address_label
import com.manishsubah.freesetu.feature.pairing.resources.codes_not_confirmed
import com.manishsubah.freesetu.feature.pairing.resources.connect
import com.manishsubah.freesetu.feature.pairing.resources.connecting
import com.manishsubah.freesetu.feature.pairing.resources.done
import com.manishsubah.freesetu.feature.pairing.resources.enter_help
import com.manishsubah.freesetu.feature.pairing.resources.enter_unreachable
import com.manishsubah.freesetu.feature.pairing.resources.find_title
import com.manishsubah.freesetu.feature.pairing.resources.match_failed
import com.manishsubah.freesetu.feature.pairing.resources.paired
import com.manishsubah.freesetu.feature.pairing.resources.permission_needed
import com.manishsubah.freesetu.feature.pairing.resources.type_address
import com.manishsubah.freesetu.feature.pairing.resources.waiting_for_match
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** For pairing without a camera. The user chooses the other device, or types the address that it shows. */
@Composable
fun ChooseDeviceScreen(
    onBack: () -> Unit,
    onDone: () -> Unit,
    viewModel: ChooseDeviceViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val connect = rememberLocalNetworkPermission { isGranted ->
        if (isGranted) viewModel.onConnect() else viewModel.onPermissionDenied()
    }
    // The search notices the answer by itself.
    val allowSearch = rememberLocalNetworkPermission {}

    ScreenColumn {
        ScreenTitle(stringResource(Res.string.find_title), onBack = onBack)
        when (val step = state.step) {
            ChooseDeviceStep.Ready, is ChooseDeviceStep.Problem -> {
                Text(stringResource(Res.string.enter_help), textAlign = TextAlign.Center)
                if (step is ChooseDeviceStep.Problem) ErrorMessage(problemText(step))
                if (state.typedAddress == null || (state.search as? WaitingDevices.Found)?.devices?.isNotEmpty() == true) {
                    DeviceList(state.search, viewModel::retrySearch, viewModel::onChoose, onAllow = allowSearch)
                }
                when (val address = state.typedAddress) {
                    null -> SecondaryButton(stringResource(Res.string.type_address), viewModel::onTypeInstead)
                    else -> {
                        val isWrong = step == ChooseDeviceStep.InvalidAddress
                        AddressField(address, isWrong, onChange = viewModel::onAddressChange, onDone = connect)
                        PrimaryButton(stringResource(Res.string.connect), connect)
                    }
                }
            }
            ChooseDeviceStep.Connecting -> LoadingMessage(stringResource(Res.string.connecting))
            is ChooseDeviceStep.Comparing -> CodeQuestion(step.question, viewModel::onAnswer)
            ChooseDeviceStep.WaitingForAnswer -> LoadingMessage(stringResource(Res.string.waiting_for_match))
            is ChooseDeviceStep.Paired -> {
                SuccessMessage(stringResource(Res.string.paired, step.deviceName))
                PrimaryButton(stringResource(Res.string.done), onDone)
            }
        }
    }
}

/**
 * Keeps its own copy of the text. The state of the view model comes back a moment later, and with fast typing the old
 * text would then replace the new one.
 */
@Composable
private fun AddressField(address: String, isWrong: Boolean, onChange: (String) -> Unit, onDone: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(address) }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            onChange(it)
        },
        label = { Text(stringResource(Res.string.address_label)) },
        modifier = Modifier.fillMaxWidth().initialKeyboardFocus(),
        singleLine = true,
        isError = isWrong,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Uri,
            imeAction = ImeAction.Go,
            autoCorrectEnabled = false,
        ),
        keyboardActions = KeyboardActions(onGo = { onDone() }),
    )
}

@Composable
private fun problemText(problem: ChooseDeviceStep.Problem) = stringResource(
    when (problem) {
        ChooseDeviceStep.InvalidAddress -> Res.string.address_invalid
        ChooseDeviceStep.PermissionNeeded -> Res.string.permission_needed
        ChooseDeviceStep.Declined -> Res.string.codes_not_confirmed
        ChooseDeviceStep.Unreachable -> Res.string.enter_unreachable
        ChooseDeviceStep.Failed -> Res.string.match_failed
    },
)
