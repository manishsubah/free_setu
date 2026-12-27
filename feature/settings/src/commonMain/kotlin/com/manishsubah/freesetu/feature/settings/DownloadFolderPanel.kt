package com.manishsubah.freesetu.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manishsubah.freesetu.core.designsystem.component.ErrorMessage
import com.manishsubah.freesetu.core.designsystem.component.Panel
import com.manishsubah.freesetu.core.designsystem.component.PanelTitle
import com.manishsubah.freesetu.core.designsystem.component.keyboardFocusRing
import com.manishsubah.freesetu.core.designsystem.theme.Spacing
import com.manishsubah.freesetu.feature.settings.resources.*
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun DownloadFolderPanel(model: DownloadFolderViewModel = koinViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val choose = stringResource(Res.string.choose_folder)
    Panel {
        PanelTitle(stringResource(Res.string.folder_title))
        state.choice?.let { Text(it.path, textAlign = TextAlign.Center) }
        if (state.failed) ErrorMessage(stringResource(Res.string.folder_failed))
        Text(stringResource(Res.string.folder_help), textAlign = TextAlign.Center)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.small, Alignment.CenterHorizontally)) {
            Button(modifier = Modifier.keyboardFocusRing(), onClick = { model.choose(choose) }, enabled = !state.busy) { Text(choose) }
            if (state.choice != null) {
                TextButton(modifier = Modifier.keyboardFocusRing(), onClick = model::open, enabled = !state.busy) { Text(stringResource(Res.string.open_folder)) }
            }
            if (state.choice?.custom == true || state.failed) {
                TextButton(modifier = Modifier.keyboardFocusRing(), onClick = model::reset, enabled = !state.busy) { Text(stringResource(Res.string.default_folder)) }
            }
            if (state.failed) {
                TextButton(modifier = Modifier.keyboardFocusRing(), onClick = model::reload, enabled = !state.busy) { Text(stringResource(Res.string.retry)) }
            }
        }
    }
}
