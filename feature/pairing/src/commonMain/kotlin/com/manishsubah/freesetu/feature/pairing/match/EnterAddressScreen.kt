package com.manishsubah.freesetu.feature.pairing.match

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
import com.manishsubah.freesetu.core.designsystem.component.ErrorMessage
import com.manishsubah.freesetu.core.designsystem.component.LoadingMessage
import com.manishsubah.freesetu.core.designsystem.component.PrimaryButton
import com.manishsubah.freesetu.core.designsystem.component.ScreenColumn
import com.manishsubah.freesetu.core.designsystem.component.ScreenTitle
import com.manishsubah.freesetu.core.designsystem.component.SuccessMessage
import com.manishsubah.freesetu.core.designsystem.permission.rememberLocalNetworkPermission
import com.manishsubah.freesetu.feature.pairing.resources.Res
import com.manishsubah.freesetu.feature.pairing.resources.address_invalid
import com.manishsubah.freesetu.feature.pairing.resources.address_label
import com.manishsubah.freesetu.feature.pairing.resources.codes_not_confirmed
import com.manishsubah.freesetu.feature.pairing.resources.connect
import com.manishsubah.freesetu.feature.pairing.resources.connecting
import com.manishsubah.freesetu.feature.pairing.resources.done
import com.manishsubah.freesetu.feature.pairing.resources.enter_help
import com.manishsubah.freesetu.feature.pairing.resources.enter_unreachable
import com.manishsubah.freesetu.feature.pairing.resources.match_failed
import com.manishsubah.freesetu.feature.pairing.resources.paired
import com.manishsubah.freesetu.feature.pairing.resources.permission_needed
import com.manishsubah.freesetu.feature.pairing.resources.scan_title
import com.manishsubah.freesetu.feature.pairing.resources.waiting_for_laptop_answer
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** For pairing without a camera. The user types the address that the laptop shows. */
@Composable
fun EnterAddressScreen(onBack: () -> Unit, viewModel: EnterAddressViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val connect = rememberLocalNetworkPermission { isGranted ->
        if (isGranted) viewModel.onConnect() else viewModel.onPermissionDenied()
    }

    ScreenColumn {
        ScreenTitle(stringResource(Res.string.scan_title), onBack = onBack)
        when (val step = state.step) {
            EnterAddressStep.Ready, is EnterAddressStep.Problem -> {
                Text(stringResource(Res.string.enter_help), textAlign = TextAlign.Center)
                AddressField(
                    address = state.address,
                    isWrong = step == EnterAddressStep.InvalidAddress,
                    onChange = viewModel::onAddressChange,
                    onDone = connect,
                )
                if (step is EnterAddressStep.Problem) ErrorMessage(problemText(step))
                PrimaryButton(stringResource(Res.string.connect), connect)
            }
            EnterAddressStep.Connecting -> LoadingMessage(stringResource(Res.string.connecting))
            is EnterAddressStep.Comparing -> CodeQuestion(step.question, viewModel::onAnswer)
            EnterAddressStep.WaitingForAnswer -> LoadingMessage(stringResource(Res.string.waiting_for_laptop_answer))
            is EnterAddressStep.Paired -> {
                SuccessMessage(stringResource(Res.string.paired, step.deviceName))
                PrimaryButton(stringResource(Res.string.done), onBack)
            }
        }
    }
}

@Composable
private fun AddressField(address: String, isWrong: Boolean, onChange: (String) -> Unit, onDone: () -> Unit) =
    OutlinedTextField(
        value = address,
        onValueChange = onChange,
        label = { Text(stringResource(Res.string.address_label)) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        isError = isWrong,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Uri,
            imeAction = ImeAction.Go,
            autoCorrectEnabled = false,
        ),
        keyboardActions = KeyboardActions(onGo = { onDone() }),
    )

@Composable
private fun problemText(problem: EnterAddressStep.Problem) = stringResource(
    when (problem) {
        EnterAddressStep.InvalidAddress -> Res.string.address_invalid
        EnterAddressStep.PermissionNeeded -> Res.string.permission_needed
        EnterAddressStep.Declined -> Res.string.codes_not_confirmed
        EnterAddressStep.Unreachable -> Res.string.enter_unreachable
        EnterAddressStep.Failed -> Res.string.match_failed
    },
)
