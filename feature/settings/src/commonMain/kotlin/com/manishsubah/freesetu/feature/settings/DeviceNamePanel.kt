package com.manishsubah.freesetu.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manishsubah.freesetu.core.designsystem.component.ErrorMessage
import com.manishsubah.freesetu.core.designsystem.component.LoadingMessage
import com.manishsubah.freesetu.core.designsystem.component.Panel
import com.manishsubah.freesetu.core.designsystem.component.PanelTitle
import com.manishsubah.freesetu.core.designsystem.component.initialKeyboardFocus
import com.manishsubah.freesetu.core.designsystem.component.keyboardFocusRing
import com.manishsubah.freesetu.core.designsystem.theme.Spacing
import com.manishsubah.freesetu.core.domain.DeviceName
import com.manishsubah.freesetu.feature.settings.resources.*
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun DeviceNamePanel(model: DeviceNameViewModel = koinViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    Panel {
        PanelTitle(stringResource(Res.string.device_name))
        when (val current = state) {
            NameUiState.Loading -> LoadingMessage(stringResource(Res.string.name_loading))
            NameUiState.Failed -> {
                ErrorMessage(stringResource(Res.string.name_failed))
                TextButton(modifier = Modifier.keyboardFocusRing(), onClick = model::load) { Text(stringResource(Res.string.retry)) }
            }
            is NameUiState.Ready -> NameContent(current, model)
        }
    }
}

@Composable
private fun NameContent(state: NameUiState.Ready, model: DeviceNameViewModel) {
    val editing = state.draft != null || state.resetTo != null
    val input = LocalInputModeManager.current
    val editButton = remember { FocusRequester() }
    var wasEditing by remember { mutableStateOf(false) }
    LaunchedEffect(editing) {
        if (wasEditing && !editing && input.inputMode == InputMode.Keyboard) editButton.requestFocus()
        wasEditing = editing
    }
    when {
        state.draft != null -> OutlinedTextField(
            value = state.draft,
            onValueChange = model::change,
            singleLine = true,
            enabled = !state.busy,
            modifier = Modifier.fillMaxWidth().initialKeyboardFocus(),
            label = { Text(stringResource(Res.string.device_name)) },
            isError = state.candidate == null,
            supportingText = {
                if (state.candidate == null) Text(stringResource(Res.string.name_invalid, DeviceName.MAX_LENGTH))
                else Text("${state.draft.length}/${DeviceName.MAX_LENGTH}")
            },
        )
        state.resetTo != null -> Text(
            stringResource(Res.string.reset_preview, state.resetTo.value), textAlign = TextAlign.Center,
        )
        else -> Text(state.current.value, textAlign = TextAlign.Center)
    }
    Text(stringResource(Res.string.name_help), textAlign = TextAlign.Center)
    if (state.failed) ErrorMessage(stringResource(Res.string.name_change_failed))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.small, Alignment.CenterHorizontally)) {
        if (editing) {
            TextButton(modifier = Modifier.keyboardFocusRing(), onClick = model::cancel, enabled = !state.busy) { Text(stringResource(Res.string.cancel)) }
            Button(modifier = Modifier.keyboardFocusRing(), onClick = model::save, enabled = !state.busy && (state.resetTo != null || state.canSave)) {
                Text(stringResource(if (state.resetTo == null) Res.string.save else Res.string.confirm_reset))
            }
        } else {
            if (state.custom) {
                TextButton(modifier = Modifier.keyboardFocusRing(), onClick = model::previewReset, enabled = !state.busy) { Text(stringResource(Res.string.reset)) }
            }
            Button(
                modifier = Modifier.focusRequester(editButton).keyboardFocusRing(),
                onClick = model::edit,
                enabled = !state.busy,
            ) { Text(stringResource(Res.string.edit_name)) }
        }
    }
}
