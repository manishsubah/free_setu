package com.manishsubah.freesetu.feature.pairing.show

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manishsubah.freesetu.core.designsystem.component.ChoiceButtons
import com.manishsubah.freesetu.core.designsystem.component.ErrorMessage
import com.manishsubah.freesetu.core.designsystem.component.LoadingMessage
import com.manishsubah.freesetu.core.designsystem.component.Panel
import com.manishsubah.freesetu.core.designsystem.component.PanelTitle
import com.manishsubah.freesetu.core.designsystem.component.PrimaryButton
import com.manishsubah.freesetu.core.designsystem.component.ScreenColumn
import com.manishsubah.freesetu.core.designsystem.component.ScreenTitle
import com.manishsubah.freesetu.core.designsystem.component.SecondaryButton
import com.manishsubah.freesetu.core.designsystem.component.SuccessMessage
import com.manishsubah.freesetu.core.domain.PairingInvitation
import com.manishsubah.freesetu.core.domain.PairingRequest
import com.manishsubah.freesetu.feature.pairing.resources.Res
import com.manishsubah.freesetu.feature.pairing.resources.ask_help
import com.manishsubah.freesetu.feature.pairing.resources.ask_no
import com.manishsubah.freesetu.feature.pairing.resources.ask_title
import com.manishsubah.freesetu.feature.pairing.resources.ask_yes
import com.manishsubah.freesetu.feature.pairing.resources.done
import com.manishsubah.freesetu.feature.pairing.resources.new_code
import com.manishsubah.freesetu.feature.pairing.resources.other_cannot_scan
import com.manishsubah.freesetu.feature.pairing.resources.paired
import com.manishsubah.freesetu.feature.pairing.resources.preparing_code
import com.manishsubah.freesetu.feature.pairing.resources.qr_code
import com.manishsubah.freesetu.feature.pairing.resources.saving
import com.manishsubah.freesetu.feature.pairing.resources.show_declined
import com.manishsubah.freesetu.feature.pairing.resources.show_expired
import com.manishsubah.freesetu.feature.pairing.resources.show_failed
import com.manishsubah.freesetu.feature.pairing.resources.show_help
import com.manishsubah.freesetu.feature.pairing.resources.show_limits
import com.manishsubah.freesetu.feature.pairing.resources.show_no_network
import com.manishsubah.freesetu.feature.pairing.resources.show_title
import io.github.alexzhirkevich.qrose.rememberQrCodePainter
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

private val MaxCodeSize = 336.dp

/** The whole code must fit on a phone that is turned sideways. */
private const val MAX_PART_OF_HEIGHT = 0.5f

/** Scanners need an empty border around the code to find it. */
private val QuietZone = 28.dp

/** [receivingPort] is where this device receives files. The other one saves it for later. */
@Composable
fun ShowCodeScreen(
    receivingPort: Int,
    onBack: () -> Unit,
    onDone: () -> Unit,
    onShowAddress: () -> Unit,
    viewModel: ShowCodeViewModel = koinViewModel { parametersOf(receivingPort) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ScreenColumn {
        ScreenTitle(stringResource(Res.string.show_title), onBack = onBack)
        when (val current = state) {
            ShowCodeUiState.Preparing -> LoadingMessage(stringResource(Res.string.preparing_code))
            is ShowCodeUiState.ShowingCode -> {
                Text(stringResource(Res.string.show_help), textAlign = TextAlign.Center)
                QrCode(current.invitation)
                Text(stringResource(Res.string.show_limits), textAlign = TextAlign.Center)
                SecondaryButton(stringResource(Res.string.other_cannot_scan), onShowAddress)
            }
            is ShowCodeUiState.Asking -> PairingQuestion(current.request, viewModel::onAnswer)
            ShowCodeUiState.Saving -> LoadingMessage(stringResource(Res.string.saving))
            is ShowCodeUiState.Paired -> {
                SuccessMessage(stringResource(Res.string.paired, current.deviceName))
                PrimaryButton(stringResource(Res.string.done), onDone)
            }
            is ShowCodeUiState.Problem -> {
                ErrorMessage(problemText(current))
                PrimaryButton(stringResource(Res.string.new_code), viewModel::onNewCode)
            }
        }
    }
}

/** Always dark on white, even in the dark theme, because many scanners cannot read an inverted code. */
@Composable
private fun QrCode(invitation: PairingInvitation) = Image(
    painter = rememberQrCodePainter(invitation.toQrText()),
    contentDescription = stringResource(Res.string.qr_code),
    modifier = Modifier
        // A phone that turns its screen off also stops answering.
        .keepScreenOn()
        .widthIn(max = min(MaxCodeSize, LocalWindowInfo.current.containerDpSize.height * MAX_PART_OF_HEIGHT))
        .aspectRatio(1f)
        .background(Color.White, RoundedCornerShape(16.dp))
        .padding(QuietZone),
)

@Composable
private fun PairingQuestion(request: PairingRequest, onAnswer: (Boolean) -> Unit) = Panel {
    PanelTitle(stringResource(Res.string.ask_title, request.name.value))
    Text(stringResource(Res.string.ask_help), textAlign = TextAlign.Center)
    ChoiceButtons(
        noText = stringResource(Res.string.ask_no),
        onNo = { onAnswer(false) },
        yesText = stringResource(Res.string.ask_yes),
        onYes = { onAnswer(true) },
    )
}

@Composable
private fun problemText(problem: ShowCodeUiState.Problem) = stringResource(
    when (problem) {
        ShowCodeUiState.Declined -> Res.string.show_declined
        ShowCodeUiState.Expired -> Res.string.show_expired
        ShowCodeUiState.NoNetwork -> Res.string.show_no_network
        ShowCodeUiState.Failed -> Res.string.show_failed
    },
)
