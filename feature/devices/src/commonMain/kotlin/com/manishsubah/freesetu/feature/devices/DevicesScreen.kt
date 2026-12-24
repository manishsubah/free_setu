package com.manishsubah.freesetu.feature.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manishsubah.freesetu.core.designsystem.component.ErrorMessage
import com.manishsubah.freesetu.core.designsystem.component.LoadingMessage
import com.manishsubah.freesetu.core.designsystem.component.ScreenColumn
import com.manishsubah.freesetu.core.designsystem.component.ScreenTitle
import com.manishsubah.freesetu.core.designsystem.component.SecondaryButton
import com.manishsubah.freesetu.core.designsystem.theme.Spacing
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.feature.devices.resources.Res
import com.manishsubah.freesetu.feature.devices.resources.devices_title
import com.manishsubah.freesetu.feature.devices.resources.kind_laptop
import com.manishsubah.freesetu.feature.devices.resources.kind_phone
import com.manishsubah.freesetu.feature.devices.resources.laptop
import com.manishsubah.freesetu.feature.devices.resources.list_failed
import com.manishsubah.freesetu.feature.devices.resources.loading
import com.manishsubah.freesetu.feature.devices.resources.no_devices
import com.manishsubah.freesetu.feature.devices.resources.phone
import com.manishsubah.freesetu.feature.devices.resources.tap_to_send
import com.manishsubah.freesetu.feature.devices.resources.try_again
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/**
 * [onSendTo] is null on devices that cannot send. [belowDevices] lets the app add content from other features, which
 * this module does not know.
 */
@Composable
fun DevicesScreen(
    onSendTo: ((PairedDevice) -> Unit)? = null,
    viewModel: DevicesViewModel = koinViewModel(),
    belowDevices: @Composable ColumnScope.() -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ScreenColumn {
        ScreenTitle(stringResource(Res.string.devices_title))
        DeviceList(state, onSendTo, onRetry = viewModel::onRetry)
        belowDevices()
    }
}

@Composable
private fun DeviceList(state: DevicesUiState, onSendTo: ((PairedDevice) -> Unit)?, onRetry: () -> Unit) {
    when (state) {
        DevicesUiState.Loading -> LoadingMessage(stringResource(Res.string.loading))
        DevicesUiState.Empty -> Text(stringResource(Res.string.no_devices), textAlign = TextAlign.Center)
        DevicesUiState.Failed -> {
            ErrorMessage(stringResource(Res.string.list_failed))
            SecondaryButton(stringResource(Res.string.try_again), onRetry)
        }
        is DevicesUiState.Paired -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
            // By key and not by name, because two devices can have the same name.
            state.devices.forEach { device -> key(device.key) { DeviceRow(device, onSendTo) } }
        }
    }
}

@Composable
private fun DeviceRow(device: PairedDevice, onSendTo: ((PairedDevice) -> Unit)?) {
    // Merged, so a screen reader reads the whole row at once.
    val modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}
    // Without an address, only the other device can connect.
    if (onSendTo != null && device.address != null) {
        Card(onClick = { onSendTo(device) }, modifier = modifier) {
            DeviceInfo(device, action = stringResource(Res.string.tap_to_send))
        }
    } else {
        Card(modifier) { DeviceInfo(device, action = null) }
    }
}

@Composable
private fun DeviceInfo(device: PairedDevice, action: String?) {
    val (icon, kind) = when (device.kind) {
        DeviceKind.Phone -> Res.drawable.phone to Res.string.kind_phone
        DeviceKind.Laptop -> Res.drawable.laptop to Res.string.kind_laptop
    }
    Row(
        modifier = Modifier.padding(Spacing.medium),
        horizontalArrangement = Arrangement.spacedBy(Spacing.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null)
        Column {
            Text(device.name, style = MaterialTheme.typography.titleMedium)
            Text(action ?: stringResource(kind), style = MaterialTheme.typography.bodySmall)
        }
    }
}
