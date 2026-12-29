package com.manishsubah.freesetu.feature.pairing.scan

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.manishsubah.freesetu.feature.pairing.resources.cannot_scan
import com.manishsubah.freesetu.feature.pairing.resources.done
import com.manishsubah.freesetu.feature.pairing.resources.paired
import com.manishsubah.freesetu.feature.pairing.resources.permission_needed
import com.manishsubah.freesetu.feature.pairing.resources.scan
import com.manishsubah.freesetu.feature.pairing.resources.scan_camera_denied
import com.manishsubah.freesetu.feature.pairing.resources.scan_code_not_valid
import com.manishsubah.freesetu.feature.pairing.resources.scan_declined
import com.manishsubah.freesetu.feature.pairing.resources.scan_failed
import com.manishsubah.freesetu.feature.pairing.resources.scan_help
import com.manishsubah.freesetu.feature.pairing.resources.scan_other_code
import com.manishsubah.freesetu.feature.pairing.resources.scan_title
import com.manishsubah.freesetu.feature.pairing.resources.scan_unavailable
import com.manishsubah.freesetu.feature.pairing.resources.scan_unreachable
import com.manishsubah.freesetu.feature.pairing.resources.scan_wrong_device
import com.manishsubah.freesetu.feature.pairing.resources.scanning
import com.manishsubah.freesetu.feature.pairing.resources.waiting_for_pair
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun ScanCodeScreen(
    onBack: () -> Unit,
    onDone: () -> Unit,
    onCannotScan: () -> Unit,
    viewModel: ScanCodeViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Asked before scanning, so the code cannot expire while the user reads the question.
    val scan = rememberLocalNetworkPermission { isGranted ->
        if (isGranted) viewModel.onScan() else viewModel.onPermissionDenied()
    }
    // Whatever the user answers, the next screen still offers to type an address.
    val chooseDevice = rememberLocalNetworkPermission { onCannotScan() }

    ScreenColumn {
        ScreenTitle(stringResource(Res.string.scan_title), onBack = onBack)
        when (val current = state) {
            ScanCodeUiState.Ready -> {
                Text(stringResource(Res.string.scan_help), textAlign = TextAlign.Center)
                PrimaryButton(stringResource(Res.string.scan), scan)
                SecondaryButton(stringResource(Res.string.cannot_scan), chooseDevice)
            }
            ScanCodeUiState.Scanning -> LoadingMessage(stringResource(Res.string.scanning))
            ScanCodeUiState.Pairing -> LoadingMessage(stringResource(Res.string.waiting_for_pair))
            is ScanCodeUiState.Paired -> {
                SuccessMessage(stringResource(Res.string.paired, current.deviceName))
                PrimaryButton(stringResource(Res.string.done), onDone)
            }
            is ScanCodeUiState.Problem -> {
                ErrorMessage(problemText(current))
                PrimaryButton(stringResource(Res.string.scan), scan)
                SecondaryButton(stringResource(Res.string.cannot_scan), chooseDevice)
            }
        }
    }
}

@Composable
private fun problemText(problem: ScanCodeUiState.Problem) = stringResource(
    when (problem) {
        ScanCodeUiState.PermissionNeeded -> Res.string.permission_needed
        ScanCodeUiState.CameraDenied -> Res.string.scan_camera_denied
        ScanCodeUiState.ScannerUnavailable -> Res.string.scan_unavailable
        ScanCodeUiState.OtherCode -> Res.string.scan_other_code
        ScanCodeUiState.CodeNotValid -> Res.string.scan_code_not_valid
        ScanCodeUiState.Declined -> Res.string.scan_declined
        ScanCodeUiState.Unreachable -> Res.string.scan_unreachable
        ScanCodeUiState.WrongDevice -> Res.string.scan_wrong_device
        ScanCodeUiState.Failed -> Res.string.scan_failed
    },
)
