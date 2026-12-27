package com.manishsubah.freesetu.feature.devices

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manishsubah.freesetu.core.designsystem.component.AdaptiveScreen
import com.manishsubah.freesetu.core.designsystem.component.ChoiceButtons
import com.manishsubah.freesetu.core.designsystem.component.EmptyMessage
import com.manishsubah.freesetu.core.designsystem.component.ErrorMessage
import com.manishsubah.freesetu.core.designsystem.component.LoadingMessage
import com.manishsubah.freesetu.core.designsystem.component.QuestionDialog
import com.manishsubah.freesetu.core.designsystem.component.SecondaryButton
import com.manishsubah.freesetu.core.designsystem.component.keyboardFocusRing
import com.manishsubah.freesetu.core.designsystem.permission.rememberLocalNetworkPermission
import com.manishsubah.freesetu.core.designsystem.theme.Spacing
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.feature.devices.resources.Res
import com.manishsubah.freesetu.feature.devices.resources.devices_title
import com.manishsubah.freesetu.feature.devices.resources.empty_title
import com.manishsubah.freesetu.feature.devices.resources.find_devices
import com.manishsubah.freesetu.feature.devices.resources.keep
import com.manishsubah.freesetu.feature.devices.resources.kind_laptop
import com.manishsubah.freesetu.feature.devices.resources.kind_phone
import com.manishsubah.freesetu.feature.devices.resources.laptop
import com.manishsubah.freesetu.feature.devices.resources.list_failed
import com.manishsubah.freesetu.feature.devices.resources.loading
import com.manishsubah.freesetu.feature.devices.resources.nearby
import com.manishsubah.freesetu.feature.devices.resources.no_devices
import com.manishsubah.freesetu.feature.devices.resources.phone
import com.manishsubah.freesetu.feature.devices.resources.remove
import com.manishsubah.freesetu.feature.devices.resources.remove_device
import com.manishsubah.freesetu.feature.devices.resources.remove_failed
import com.manishsubah.freesetu.feature.devices.resources.remove_help
import com.manishsubah.freesetu.feature.devices.resources.remove_question
import com.manishsubah.freesetu.feature.devices.resources.resume_action
import com.manishsubah.freesetu.feature.devices.resources.search_failed
import com.manishsubah.freesetu.feature.devices.resources.search_refused
import com.manishsubah.freesetu.feature.devices.resources.send_action
import com.manishsubah.freesetu.feature.devices.resources.tap_to_resume
import com.manishsubah.freesetu.feature.devices.resources.tap_to_send
import com.manishsubah.freesetu.feature.devices.resources.try_again
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/**
 * [onSendTo] receives every address where the device may be. [aboveDevices] and [belowDevices] let the app add
 * content from other features, which this module does not know.
 */
@Composable
fun DevicesScreen(
    onSendTo: (PairedDevice, List<PeerAddress>) -> Unit,
    viewModel: DevicesViewModel = koinViewModel(),
    resumable: Set<KeyFingerprint> = emptySet(),
    aboveDevices: @Composable ColumnScope.() -> Unit,
    belowDevices: @Composable ColumnScope.() -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val askForLocalNetwork = rememberLocalNetworkPermission(viewModel::onLocalNetworkAnswer)
    AdaptiveScreen(
        title = stringResource(Res.string.devices_title),
        primary = {
            aboveDevices()
            DeviceList(state, resumable, onSendTo, onRemove = viewModel::onRemove, onRetry = viewModel::onRetry)
            val search = (state as? DevicesUiState.Paired)?.search
            if (search == Search.Failed) {
                ErrorMessage(stringResource(Res.string.search_failed))
                SecondaryButton(stringResource(Res.string.try_again), viewModel::retrySearch)
            }
            (search as? Search.NotAllowed)?.let {
                if (it.isRefused) ErrorMessage(stringResource(Res.string.search_refused))
                SecondaryButton(stringResource(Res.string.find_devices), askForLocalNetwork)
            }
        },
    ) {
        belowDevices()
    }
    (state as? DevicesUiState.Paired)?.toRemove?.let {
        RemoveQuestion(it, onKeep = viewModel::onKeep, onRemove = viewModel::onConfirmRemove)
    }
}

@Composable
private fun DeviceList(
    state: DevicesUiState,
    resumable: Set<KeyFingerprint>,
    onSendTo: (PairedDevice, List<PeerAddress>) -> Unit,
    onRemove: (PairedDevice) -> Unit,
    onRetry: () -> Unit,
) {
    when (state) {
        DevicesUiState.Loading -> LoadingMessage(stringResource(Res.string.loading))
        DevicesUiState.Empty -> {
            PairingBridge()
            EmptyMessage(stringResource(Res.string.empty_title), stringResource(Res.string.no_devices))
        }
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
                    val onSend = if (addresses.isEmpty()) null else ({ onSendTo(device, addresses) })
                    DeviceRow(device, state.isNearby(device), device.key in resumable, onSend, onRemove)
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
    canResume: Boolean,
    onSend: (() -> Unit)?,
    onRemove: (PairedDevice) -> Unit,
) {
    val kind = stringResource(
        when (device.kind) {
            DeviceKind.Phone -> Res.string.kind_phone
            DeviceKind.Laptop -> Res.string.kind_laptop
        },
    )
    // Merged, so a screen reader reads the whole row at once. The remove button stays separate.
    val modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}
    val colors = MaterialTheme.colorScheme
    val cardColors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLowest)
    val border = BorderStroke(1.dp, colors.outlineVariant)
    val shape = MaterialTheme.shapes.large
    if (onSend != null) {
        val action = stringResource(if (canResume) Res.string.resume_action else Res.string.send_action)
        val interactive = modifier.keyboardFocusRing().semantics {
            role = Role.Button
            onClick(label = action, action = null)
        }
        Card(onClick = onSend, modifier = interactive, colors = cardColors, shape = shape, border = border) {
            val status = if (isNearby) stringResource(Res.string.nearby) else kind
            val hint = if (canResume) Res.string.tap_to_resume else Res.string.tap_to_send
            DeviceInfo(device, stringResource(hint, status), isNearby, onRemove)
        }
    } else {
        Card(modifier, colors = cardColors, shape = shape, border = border) {
            DeviceInfo(device, kind, isNearby, onRemove)
        }
    }
}

@Composable
private fun DeviceInfo(device: PairedDevice, details: String, isNearby: Boolean, onRemove: (PairedDevice) -> Unit) {
    // Give enlarged text the space otherwise used by the decorative icon.
    val colors = MaterialTheme.colorScheme
    val largeText = LocalDensity.current.fontScale >= 1.5f
    Row(
        modifier = Modifier.padding(start = Spacing.medium, top = Spacing.medium, bottom = Spacing.medium, end = Spacing.small),
        horizontalArrangement = Arrangement.spacedBy(Spacing.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!largeText) DeviceIcon(device.kind, isNearby)
        Column(Modifier.weight(1f)) {
            Text(device.name, style = MaterialTheme.typography.titleMedium)
            Text(details, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        IconButton(modifier = Modifier.keyboardFocusRing(), onClick = { onRemove(device) }) {
            Icon(
                painter = painterResource(Res.drawable.remove),
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
                contentDescription = stringResource(Res.string.remove_device, device.name),
            )
        }
    }
}

@Composable
private fun DeviceIcon(kind: DeviceKind, isNearby: Boolean) {
    val icon = when (kind) {
        DeviceKind.Phone -> Res.drawable.phone
        DeviceKind.Laptop -> Res.drawable.laptop
    }
    val colors = MaterialTheme.colorScheme
    val background by animateColorAsState(
        if (isNearby) colors.primaryContainer else colors.surfaceContainerHigh,
        tween(180), label = "Device availability",
    )
    Box(Modifier.size(48.dp).background(background, CircleShape), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), contentDescription = null, tint = colors.primary)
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
