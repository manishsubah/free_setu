package com.manishsubah.freesetu.feature.transfer.send

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manishsubah.freesetu.core.designsystem.component.SecondaryButton
import com.manishsubah.freesetu.feature.transfer.resources.Res
import com.manishsubah.freesetu.feature.transfer.resources.sending_to
import com.manishsubah.freesetu.feature.transfer.resources.show_sending
import com.manishsubah.freesetu.feature.transfer.ui.TransferProgressBar
import org.jetbrains.compose.resources.stringResource

/** Shows a running transfer outside its own screen, because this device can receive files at the same time. */
@Composable
fun SendSection(viewModel: SendViewModel, onOpen: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val target = state.target ?: return
    val step = state.step as? SendStep.Sending ?: return

    Text(
        text = stringResource(Res.string.sending_to, target.name),
        style = MaterialTheme.typography.titleMedium,
        textAlign = TextAlign.Center,
    )
    TransferProgressBar(step.progress, step.speed)
    SecondaryButton(stringResource(Res.string.show_sending), onOpen)
}
