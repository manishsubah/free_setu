package com.manishsubah.freesetu.feature.pairing.match

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manishsubah.freesetu.core.designsystem.component.ErrorMessage
import com.manishsubah.freesetu.core.designsystem.component.LoadingMessage
import com.manishsubah.freesetu.core.designsystem.component.PrimaryButton
import com.manishsubah.freesetu.core.designsystem.component.ScreenColumn
import com.manishsubah.freesetu.core.designsystem.component.ScreenTitle
import com.manishsubah.freesetu.core.designsystem.component.SuccessMessage
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.feature.pairing.resources.Res
import com.manishsubah.freesetu.feature.pairing.resources.address_help
import com.manishsubah.freesetu.feature.pairing.resources.address_limits
import com.manishsubah.freesetu.feature.pairing.resources.choose_help
import com.manishsubah.freesetu.feature.pairing.resources.codes_not_confirmed
import com.manishsubah.freesetu.feature.pairing.resources.done
import com.manishsubah.freesetu.feature.pairing.resources.match_failed
import com.manishsubah.freesetu.feature.pairing.resources.paired
import com.manishsubah.freesetu.feature.pairing.resources.preparing_address
import com.manishsubah.freesetu.feature.pairing.resources.show_no_network
import com.manishsubah.freesetu.feature.pairing.resources.show_title
import com.manishsubah.freesetu.feature.pairing.resources.try_again
import com.manishsubah.freesetu.feature.pairing.resources.waiting_for_match
import com.manishsubah.freesetu.feature.pairing.resources.waiting_too_long
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/**
 * For devices that cannot scan. They can find this device only while this is open. [receivingPort] is where this device
 * receives files. The other one saves it for later.
 */
@Composable
fun ShowAddressScreen(
    receivingPort: Int,
    onBack: () -> Unit,
    onDone: () -> Unit,
    viewModel: ShowAddressViewModel = koinViewModel { parametersOf(receivingPort) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ScreenColumn {
        ScreenTitle(stringResource(Res.string.show_title), onBack = onBack)
        when (val current = state) {
            ShowAddressUiState.Preparing -> LoadingMessage(stringResource(Res.string.preparing_address))
            is ShowAddressUiState.WaitingForDevice -> {
                Text(stringResource(Res.string.choose_help), textAlign = TextAlign.Center)
                Text(
                    text = current.ownName,
                    // A phone that turns its screen off also stops answering.
                    modifier = Modifier.keepScreenOn(),
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                )
                Text(stringResource(Res.string.address_help), textAlign = TextAlign.Center)
                current.addresses.forEach { Address(it) }
                Text(stringResource(Res.string.address_limits), textAlign = TextAlign.Center)
            }
            is ShowAddressUiState.Comparing -> CodeQuestion(current.question, viewModel::onAnswer)
            ShowAddressUiState.WaitingForAnswer -> LoadingMessage(stringResource(Res.string.waiting_for_match))
            is ShowAddressUiState.Paired -> {
                SuccessMessage(stringResource(Res.string.paired, current.deviceName))
                PrimaryButton(stringResource(Res.string.done), onDone)
            }
            is ShowAddressUiState.Problem -> {
                ErrorMessage(problemText(current))
                PrimaryButton(stringResource(Res.string.try_again), viewModel::onTryAgain)
            }
        }
    }
}

@Composable
private fun Address(address: PeerAddress) = Text(
    text = address.toShortText(usualPort = PeerAddress.DEFAULT_PAIRING_PORT),
    style = MaterialTheme.typography.titleLarge,
)

@Composable
private fun problemText(problem: ShowAddressUiState.Problem) = stringResource(
    when (problem) {
        ShowAddressUiState.Declined -> Res.string.codes_not_confirmed
        ShowAddressUiState.Expired -> Res.string.waiting_too_long
        ShowAddressUiState.NoNetwork -> Res.string.show_no_network
        ShowAddressUiState.Failed -> Res.string.match_failed
    },
)
