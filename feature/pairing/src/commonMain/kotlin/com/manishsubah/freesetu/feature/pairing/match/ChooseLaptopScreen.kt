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
import com.manishsubah.freesetu.core.designsystem.component.SecondaryButton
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
import com.manishsubah.freesetu.feature.pairing.resources.type_address
import com.manishsubah.freesetu.feature.pairing.resources.waiting_for_laptop_answer
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** For pairing without a camera. The user chooses the laptop, or types the address that it shows. */
@Composable
fun ChooseLaptopScreen(onBack: () -> Unit, viewModel: ChooseLaptopViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val connect = rememberLocalNetworkPermission { isGranted ->
        if (isGranted) viewModel.onConnect() else viewModel.onPermissionDenied()
    }
    // The search notices the answer by itself.
    val allowSearch = rememberLocalNetworkPermission {}

    ScreenColumn {
        ScreenTitle(stringResource(Res.string.scan_title), onBack = onBack)
        when (val step = state.step) {
            ChooseLaptopStep.Ready, is ChooseLaptopStep.Problem -> {
                Text(stringResource(Res.string.enter_help), textAlign = TextAlign.Center)
                if (step is ChooseLaptopStep.Problem) ErrorMessage(problemText(step))
                LaptopList(state.search, viewModel::onChoose, onAllow = allowSearch)
                when (val address = state.typedAddress) {
                    null -> SecondaryButton(stringResource(Res.string.type_address), viewModel::onTypeInstead)
                    else -> {
                        val isWrong = step == ChooseLaptopStep.InvalidAddress
                        AddressField(address, isWrong, onChange = viewModel::onAddressChange, onDone = connect)
                        PrimaryButton(stringResource(Res.string.connect), connect)
                    }
                }
            }
            ChooseLaptopStep.Connecting -> LoadingMessage(stringResource(Res.string.connecting))
            is ChooseLaptopStep.Comparing -> CodeQuestion(step.question, viewModel::onAnswer)
            ChooseLaptopStep.WaitingForAnswer -> LoadingMessage(stringResource(Res.string.waiting_for_laptop_answer))
            is ChooseLaptopStep.Paired -> {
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
private fun problemText(problem: ChooseLaptopStep.Problem) = stringResource(
    when (problem) {
        ChooseLaptopStep.InvalidAddress -> Res.string.address_invalid
        ChooseLaptopStep.PermissionNeeded -> Res.string.permission_needed
        ChooseLaptopStep.Declined -> Res.string.codes_not_confirmed
        ChooseLaptopStep.Unreachable -> Res.string.enter_unreachable
        ChooseLaptopStep.Failed -> Res.string.match_failed
    },
)
