package com.manishsubah.freesetu.feature.transfer.send

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manishsubah.freesetu.core.designsystem.component.Panel
import com.manishsubah.freesetu.core.designsystem.component.PanelTitle
import com.manishsubah.freesetu.core.designsystem.component.SecondaryButton
import com.manishsubah.freesetu.feature.transfer.resources.Res
import com.manishsubah.freesetu.feature.transfer.resources.choose_device_for_shared
import com.manishsubah.freesetu.feature.transfer.resources.do_not_send
import com.manishsubah.freesetu.feature.transfer.resources.resume_device
import com.manishsubah.freesetu.feature.transfer.resources.sending_to
import com.manishsubah.freesetu.feature.transfer.resources.shared_must_wait
import com.manishsubah.freesetu.feature.transfer.resources.show_last_sent
import com.manishsubah.freesetu.feature.transfer.resources.show_sending
import com.manishsubah.freesetu.feature.transfer.ui.TransferProgressBar
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Files from another app, which need a device. Show it above the devices. */
@Composable
fun SharedFilesSection(viewModel: SendViewModel) {
    val shared by remember(viewModel) {
        viewModel.state.map { it.sharedFiles.size to (it.step is SendStep.Running) }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = 0 to false)
    val (fileCount, running) = shared
    if (fileCount == 0) return
    Panel {
        if (running) {
            Text(stringResource(Res.string.shared_must_wait), textAlign = TextAlign.Center)
        } else {
            PanelTitle(pluralStringResource(Res.plurals.choose_device_for_shared, fileCount, fileCount))
        }
        SecondaryButton(stringResource(Res.string.do_not_send), viewModel::onForgetShared)
    }
}

/**
 * Shows the transfer outside its own screen, because this device can receive files at the same time. The user may
 * also have left the app during the transfer, and want to know how it ended.
 */
@Composable
fun SendSection(viewModel: SendViewModel, onOpen: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val target = state.target ?: return
    val step = state.step
    if (step is SendStep.Ready && step.lastResult != null) {
        SecondaryButton(stringResource(Res.string.show_last_sent, target.name), onOpen)
    }
    if (step is SendStep.Reconnecting) {
        Text(stringResource(Res.string.resume_device, target.name), textAlign = TextAlign.Center)
        SecondaryButton(stringResource(Res.string.show_sending), onOpen)
        return
    }
    if (step !is SendStep.Sending) return

    Text(
        text = stringResource(Res.string.sending_to, target.name),
        style = MaterialTheme.typography.titleMedium,
        textAlign = TextAlign.Center,
    )
    TransferProgressBar(step.progress, step.speed)
    SecondaryButton(stringResource(Res.string.show_sending), onOpen)
}
