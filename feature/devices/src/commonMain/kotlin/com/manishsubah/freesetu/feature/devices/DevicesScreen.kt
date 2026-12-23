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
import com.manishsubah.freesetu.core.domain.NearbyDevice
import com.manishsubah.freesetu.feature.devices.resources.Res
import com.manishsubah.freesetu.feature.devices.resources.devices_title
import com.manishsubah.freesetu.feature.devices.resources.kind_laptop
import com.manishsubah.freesetu.feature.devices.resources.kind_phone
import com.manishsubah.freesetu.feature.devices.resources.laptop
import com.manishsubah.freesetu.feature.devices.resources.no_devices
import com.manishsubah.freesetu.feature.devices.resources.phone
import com.manishsubah.freesetu.feature.devices.resources.sample_notice
import com.manishsubah.freesetu.feature.devices.resources.search_failed
import com.manishsubah.freesetu.feature.devices.resources.searching
import com.manishsubah.freesetu.feature.devices.resources.try_again
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** [belowDevices] lets the app add content from other features, which this module does not know. */
@Composable
fun DevicesScreen(
    viewModel: DevicesViewModel = koinViewModel(),
    belowDevices: @Composable ColumnScope.() -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ScreenColumn {
        ScreenTitle(stringResource(Res.string.devices_title))
        DeviceList(state, onRetry = viewModel::onRetry)
        belowDevices()
    }
}

@Composable
private fun DeviceList(state: DevicesUiState, onRetry: () -> Unit) {
    when (state) {
        DevicesUiState.Searching -> LoadingMessage(stringResource(Res.string.searching))
        DevicesUiState.Empty -> Text(stringResource(Res.string.no_devices), textAlign = TextAlign.Center)
        DevicesUiState.Failed -> {
            ErrorMessage(stringResource(Res.string.search_failed))
            SecondaryButton(stringResource(Res.string.try_again), onRetry)
        }
        is DevicesUiState.Found -> {
            Text(
                text = stringResource(Res.string.sample_notice),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
            )
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
                state.devices.forEach { device -> key(device.id) { DeviceRow(device) } }
            }
        }
    }
}

@Composable
private fun DeviceRow(device: NearbyDevice) {
    val (icon, kind) = when (device.kind) {
        DeviceKind.Phone -> Res.drawable.phone to Res.string.kind_phone
        DeviceKind.Laptop -> Res.drawable.laptop to Res.string.kind_laptop
    }
    // Merged, so a screen reader reads the name and the kind together.
    Card(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Row(
            modifier = Modifier.padding(Spacing.medium),
            horizontalArrangement = Arrangement.spacedBy(Spacing.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(icon), contentDescription = null)
            Column {
                Text(device.name, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(kind), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
