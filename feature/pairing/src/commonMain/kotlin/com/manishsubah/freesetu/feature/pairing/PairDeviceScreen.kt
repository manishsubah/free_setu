package com.manishsubah.freesetu.feature.pairing

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextAlign
import com.manishsubah.freesetu.core.designsystem.component.ErrorMessage
import com.manishsubah.freesetu.core.designsystem.component.LoadingMessage
import com.manishsubah.freesetu.core.designsystem.component.PrimaryButton
import com.manishsubah.freesetu.core.designsystem.component.ScreenColumn
import com.manishsubah.freesetu.core.designsystem.component.ScreenTitle
import com.manishsubah.freesetu.core.designsystem.component.SecondaryButton
import com.manishsubah.freesetu.core.designsystem.permission.rememberLocalNetworkPermission
import com.manishsubah.freesetu.feature.pairing.resources.Res
import com.manishsubah.freesetu.feature.pairing.resources.find_title
import com.manishsubah.freesetu.feature.pairing.resources.pair_help
import com.manishsubah.freesetu.feature.pairing.resources.pair_not_allowed
import com.manishsubah.freesetu.feature.pairing.resources.pair_title
import com.manishsubah.freesetu.feature.pairing.resources.preparing_code
import com.manishsubah.freesetu.feature.pairing.resources.scan_title
import com.manishsubah.freesetu.feature.pairing.resources.show_title
import org.jetbrains.compose.resources.stringResource

/**
 * Pairing needs one device that shows a code and one that uses it. Here the user chooses which one this is.
 *
 * [receivingPort] is null until this device can receive. [onScan] is null when it has no camera, and [onShow] is null
 * when it cannot receive at all, because the other device could not send anything to it.
 */
@Composable
fun PairDeviceScreen(
    receivingPort: Int?,
    onBack: () -> Unit,
    onFind: () -> Unit,
    onScan: (() -> Unit)?,
    onShow: ((receivingPort: Int) -> Unit)?,
) {
    var isWaitingForPort by rememberSaveable { mutableStateOf(false) }
    var isRefused by rememberSaveable { mutableStateOf(false) }
    val show = rememberLocalNetworkPermission { isGranted ->
        isWaitingForPort = isGranted
        isRefused = !isGranted
    }
    if (isWaitingForPort && receivingPort != null && onShow != null) {
        LaunchedEffect(receivingPort) {
            isWaitingForPort = false
            onShow(receivingPort)
        }
    }

    ScreenColumn {
        ScreenTitle(stringResource(Res.string.pair_title), onBack = onBack)
        Text(stringResource(Res.string.pair_help), textAlign = TextAlign.Center)
        if (isRefused) ErrorMessage(stringResource(Res.string.pair_not_allowed))
        if (isWaitingForPort && onShow != null) {
            LoadingMessage(stringResource(Res.string.preparing_code))
            return@ScreenColumn
        }
        if (onScan != null) PrimaryButton(stringResource(Res.string.scan_title), onScan)
        if (onShow != null) {
            // Next to a phone with a camera, showing the code is the quickest way for a laptop.
            val text = stringResource(Res.string.show_title)
            if (onScan == null) PrimaryButton(text, show) else SecondaryButton(text, show)
        }
        SecondaryButton(stringResource(Res.string.find_title), onFind)
    }
}
