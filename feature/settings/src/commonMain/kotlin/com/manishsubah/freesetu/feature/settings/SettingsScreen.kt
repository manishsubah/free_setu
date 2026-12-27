package com.manishsubah.freesetu.feature.settings

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manishsubah.freesetu.core.designsystem.component.AdaptiveScreen
import com.manishsubah.freesetu.core.designsystem.component.ErrorMessage
import com.manishsubah.freesetu.core.designsystem.component.KeyText
import com.manishsubah.freesetu.core.designsystem.component.LoadingMessage
import com.manishsubah.freesetu.core.designsystem.component.Panel
import com.manishsubah.freesetu.core.designsystem.component.PanelTitle
import com.manishsubah.freesetu.core.designsystem.component.SecondaryButton
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.feature.settings.resources.Res
import com.manishsubah.freesetu.feature.settings.resources.key_failed
import com.manishsubah.freesetu.feature.settings.resources.loading_key
import com.manishsubah.freesetu.feature.settings.resources.own_key
import com.manishsubah.freesetu.feature.settings.resources.own_key_help
import com.manishsubah.freesetu.feature.settings.resources.retry
import com.manishsubah.freesetu.feature.settings.resources.settings_title
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun SettingsScreen(viewModel: SettingsViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AdaptiveScreen(
        title = stringResource(Res.string.settings_title),
        primary = {
            DeviceNamePanel()
            if (koinInject<DeviceKind>() == DeviceKind.Laptop) DownloadFolderPanel()
        },
    ) {
        when (val current = state) {
            SettingsUiState.Loading -> LoadingMessage(stringResource(Res.string.loading_key))
            SettingsUiState.Failed -> {
                ErrorMessage(stringResource(Res.string.key_failed))
                SecondaryButton(stringResource(Res.string.retry), viewModel::retry)
            }
            is SettingsUiState.Ready -> Panel {
                PanelTitle(stringResource(Res.string.own_key))
                KeyText(current.ownKey.hex)
                Text(stringResource(Res.string.own_key_help), textAlign = TextAlign.Center)
            }
        }
    }
}
