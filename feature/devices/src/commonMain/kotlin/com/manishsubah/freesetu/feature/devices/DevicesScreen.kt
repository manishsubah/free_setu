package com.manishsubah.freesetu.feature.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.manishsubah.freesetu.core.designsystem.component.ChoiceButtons
import com.manishsubah.freesetu.core.designsystem.component.ErrorMessage
import com.manishsubah.freesetu.core.designsystem.component.LoadingMessage
import com.manishsubah.freesetu.core.designsystem.component.QuestionDialog
import com.manishsubah.freesetu.core.designsystem.component.ScreenColumn
import com.manishsubah.freesetu.core.designsystem.component.ScreenTitle
import com.manishsubah.freesetu.core.designsystem.component.SecondaryButton
import com.manishsubah.freesetu.core.designsystem.permission.rememberLocalNetworkPermission
import com.manishsubah.freesetu.core.designsystem.theme.Spacing
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.feature.devices.resources.Res
import com.manishsubah.freesetu.feature.devices.resources.devices_title
import com.manishsubah.freesetu.feature.devices.resources.find_laptops
import com.manishsubah.freesetu.feature.devices.resources.keep
import com.manishsubah.freesetu.feature.devices.resources.kind_laptop
import com.manishsubah.freesetu.feature.devices.resources.kind_phone
import com.manishsubah.freesetu.feature.devices.resources.laptop
import com.manishsubah.freesetu.feature.devices.resources.list_failed
import com.manishsubah.freesetu.feature.devices.resources.loading
import com.manishsubah.freesetu.feature.devices.resources.no_devices
import com.manishsubah.freesetu.feature.devices.resources.phone
import com.manishsubah.freesetu.feature.devices.resources.remove
import com.manishsubah.freesetu.feature.devices.resources.remove_device
import com.manishsubah.freesetu.feature.devices.resources.remove_failed
import com.manishsubah.freesetu.feature.devices.resources.remove_help
import com.manishsubah.freesetu.feature.devices.resources.remove_question
import com.manishsubah.freesetu.feature.devices.resources.search_refused
import com.manishsubah.freesetu.feature.devices.resources.tap_to_send
import com.manishsubah.freesetu.feature.devices.resources.tap_to_send_nearby
import com.manishsubah.freesetu.feature.devices.resources.try_again
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/**
 * [onSendTo] is null on devices that cannot send. It receives every address where the laptop may be. [belowDevices] lets the app add content from other features, which
 * this module does not know.
 */
@Composable
fun DevicesScreen(
    onSendTo: ((PairedDevice, List<PeerAddress>) -> Unit)? = null,
    viewModel: DevicesViewModel = koinViewModel(),
    belowDevices: @Composable ColumnScope.() -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val askForLocalNetwork = rememberLocalNetworkPermission(viewModel::onLocalNetworkAnswer)
    ScreenColumn {
        ScreenTitle(stringResource(Res.string.devices_title))
        DeviceList(state, onSendTo, onRemove = viewModel::onRemove, onRetry = viewModel::onRetry)
        ((state as? DevicesUiState.Paired)?.search as? Search.NotAllowed)?.let {
            if (it.isRefused) ErrorMessage(stringResource(Res.string.search_refused))
            SecondaryButton(stringResource(Res.string.find_laptops), askForLocalNetwork)
        }
        belowDevices()
    }
    (state as? DevicesUiState.Paired)?.toRemove?.let {
        RemoveQuestion(it, onKeep = viewModel::onKeep, onRemove = viewModel::onConfirmRemove)
    }
}

@Composable
private fun DeviceList(
    state: DevicesUiState,
    onSendTo: ((PairedDevice, List<PeerAddress>) -> Unit)?,
    onRemove: (PairedDevice) -> Unit,
    onRetry: () -> Unit,
) {
    when (state) {
        DevicesUiState.Loading -> LoadingMessage(stringResource(Res.string.loading))
        DevicesUiState.Empty -> Text(stringResource(Res.string.no_devices), textAlign = TextAlign.Center)
        DevicesUiState.Failed -> {
            ErrorMessage(stringResource(Res.string.list_failed))
            SecondaryButton(stringResource(Res.string.try_again), onRetry)
        }
        is DevicesUiState.Paired -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
            // By key and not by name, because two devices can have the same name.
            state.devices.forEach { device ->
                key(device.key) {
                    // Without an address, only the other device can connect.
                    val addresses = state.addressesOf(device)
                    val sendTo = onSendTo?.takeIf { addresses.isNotEmpty() }
                    DeviceRow(device, state.isNearby(device), sendTo?.let { { it(device, addresses) } }, onRemove)
                }
            }
            if (state.hasRemoveFailed) ErrorMessage(stringResource(Res.string.remove_failed))
        }
    }
}

@Composable
private fun DeviceRow(
    device: PairedDevice,
    isNearby: Boolean,
    onSend: (() -> Unit)?,
    onRemove: (PairedDevice) -> Unit,
) {
    // Merged, so a screen reader reads the whole row at once. The remove button stays separate.
    val modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}
    if (onSend != null) {
        Card(onClick = onSend, modifier = modifier) {
            val action = if (isNearby) Res.string.tap_to_send_nearby else Res.string.tap_to_send
            DeviceInfo(device, action = stringResource(action), onRemove)
        }
    } else {
        Card(modifier) { DeviceInfo(device, action = null, onRemove) }
    }
}

@Composable
private fun DeviceInfo(device: PairedDevice, action: String?, onRemove: (PairedDevice) -> Unit) {
    val (icon, kind) = when (device.kind) {
        DeviceKind.Phone -> Res.drawable.phone to Res.string.kind_phone
        DeviceKind.Laptop -> Res.drawable.laptop to Res.string.kind_laptop
    }
    Row(
        modifier = Modifier.padding(start = Spacing.medium, top = Spacing.small, bottom = Spacing.small, end = Spacing.small),
        horizontalArrangement = Arrangement.spacedBy(Spacing.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null)
        Column(Modifier.weight(1f)) {
            Text(device.name, style = MaterialTheme.typography.titleMedium)
            Text(action ?: stringResource(kind), style = MaterialTheme.typography.bodySmall)
        }
        IconButton(onClick = { onRemove(device) }) {
            Icon(
                painter = painterResource(Res.drawable.remove),
                contentDescription = stringResource(Res.string.remove_device, device.name),
            )
        }
    }
}

@Composable
private fun RemoveQuestion(device: PairedDevice, onKeep: () -> Unit, onRemove: () -> Unit) = QuestionDialog(onKeep) {
    Text(
        text = stringResource(Res.string.remove_question, device.name),
        style = MaterialTheme.typography.titleMedium,
        textAlign = TextAlign.Center,
    )
    Text(stringResource(Res.string.remove_help), textAlign = TextAlign.Center)
    ChoiceButtons(
        noText = stringResource(Res.string.keep),
        onNo = onKeep,
        yesText = stringResource(Res.string.remove),
        onYes = onRemove,
    )
}
