package com.manishsubah.freesetu.feature.pairing.match

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.manishsubah.freesetu.core.designsystem.component.EmptyMessage
import com.manishsubah.freesetu.core.designsystem.component.ErrorMessage
import com.manishsubah.freesetu.core.designsystem.component.LoadingMessage
import com.manishsubah.freesetu.core.designsystem.component.SecondaryButton
import com.manishsubah.freesetu.core.designsystem.component.keyboardFocusRing
import com.manishsubah.freesetu.core.designsystem.theme.Spacing
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.WaitingDevice
import com.manishsubah.freesetu.core.domain.WaitingDevices
import com.manishsubah.freesetu.feature.pairing.resources.Res
import com.manishsubah.freesetu.feature.pairing.resources.allow_search
import com.manishsubah.freesetu.feature.pairing.resources.no_waiting_devices
import com.manishsubah.freesetu.feature.pairing.resources.permission_needed
import com.manishsubah.freesetu.feature.pairing.resources.retry_search
import com.manishsubah.freesetu.feature.pairing.resources.search_failed
import com.manishsubah.freesetu.feature.pairing.resources.search_help
import com.manishsubah.freesetu.feature.pairing.resources.searching
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DeviceList(
    search: WaitingDevices?,
    onRetry: () -> Unit,
    onChoose: (WaitingDevice) -> Unit,
    onAllow: () -> Unit,
) = when (search) {
    null -> {
        ErrorMessage(stringResource(Res.string.search_failed))
        SecondaryButton(stringResource(Res.string.retry_search), onRetry)
    }
    WaitingDevices.NotAllowed -> {
        Text(stringResource(Res.string.permission_needed), textAlign = TextAlign.Center)
        SecondaryButton(stringResource(Res.string.allow_search), onAllow)
    }
    is WaitingDevices.Found -> if (search.devices.isEmpty()) {
        var stillLooking by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            delay(4_000)
            stillLooking = true
        }
        if (stillLooking) EmptyMessage(stringResource(Res.string.no_waiting_devices), stringResource(Res.string.search_help))
        else LoadingMessage(stringResource(Res.string.searching))
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
            search.devices.forEach { device -> key(device.address) { DeviceRow(device, onChoose) } }
        }
    }
}

/** Shows the address too, because two devices can have the same name. */
@Composable
private fun DeviceRow(device: WaitingDevice, onChoose: (WaitingDevice) -> Unit) =
    Card(onClick = { onChoose(device) }, modifier = Modifier.fillMaxWidth().keyboardFocusRing()) {
        Column(Modifier.padding(Spacing.medium)) {
            Text(device.name.value, style = MaterialTheme.typography.titleMedium)
            Text(
                text = device.address.toShortText(usualPort = PeerAddress.DEFAULT_PAIRING_PORT),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
