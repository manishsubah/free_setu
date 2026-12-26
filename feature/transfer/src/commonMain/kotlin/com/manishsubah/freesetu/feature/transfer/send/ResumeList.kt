package com.manishsubah.freesetu.feature.transfer.send

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextAlign
import com.manishsubah.freesetu.core.designsystem.component.ChoiceButtons
import com.manishsubah.freesetu.core.designsystem.component.ErrorMessage
import com.manishsubah.freesetu.core.designsystem.component.Panel
import com.manishsubah.freesetu.core.designsystem.component.PanelTitle
import com.manishsubah.freesetu.core.designsystem.component.QuestionDialog
import com.manishsubah.freesetu.core.designsystem.permission.rememberLocalNetworkPermission
import com.manishsubah.freesetu.feature.transfer.FilePicker
import com.manishsubah.freesetu.feature.transfer.resources.Res
import com.manishsubah.freesetu.feature.transfer.resources.cancel
import com.manishsubah.freesetu.feature.transfer.resources.forget_help
import com.manishsubah.freesetu.feature.transfer.resources.forget_question
import com.manishsubah.freesetu.feature.transfer.resources.forget_send
import com.manishsubah.freesetu.feature.transfer.resources.need_originals
import com.manishsubah.freesetu.feature.transfer.resources.resume_action
import com.manishsubah.freesetu.feature.transfer.resources.resume_count
import com.manishsubah.freesetu.feature.transfer.resources.resume_title
import com.manishsubah.freesetu.feature.transfer.resources.select_originals
import com.manishsubah.freesetu.feature.transfer.resources.wrong_originals
import com.manishsubah.freesetu.feature.transfer.ui.FileList
import com.manishsubah.freesetu.feature.transfer.ui.fileSizeText
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ResumeList(batches: List<PendingSend>, step: SendStep, viewModel: SendViewModel, picker: FilePicker) {
    Text(stringResource(Res.string.resume_title), style = MaterialTheme.typography.titleLarge)
    batches.forEach { batch ->
        key(batch.id) {
            var confirming by remember { mutableStateOf(false) }
            val needsFiles = (step as? SendStep.NeedsOriginals)?.takeIf { it.id == batch.id }
            val pick = picker.rememberLauncher { viewModel.onResume(batch.id, it) }
            val resume = rememberLocalNetworkPermission { granted ->
                when {
                    !granted -> viewModel.onPermissionDenied()
                    needsFiles != null -> pick()
                    else -> viewModel.onResume(batch.id)
                }
            }
            Panel {
                if (batch.names.size == 1) {
                    PanelTitle(batch.names.single())
                    Text(fileSizeText(batch.totalBytes))
                } else {
                    PanelTitle(stringResource(Res.string.resume_count, batch.completed, batch.names.size, fileSizeText(batch.totalBytes)))
                    FileList(batch.names) { Text(it) }
                }
                if (needsFiles != null) {
                    ErrorMessage(stringResource(if (needsFiles.mismatch) Res.string.wrong_originals else Res.string.need_originals))
                }
                ChoiceButtons(
                    noText = stringResource(Res.string.forget_send),
                    onNo = { confirming = true },
                    yesText = stringResource(if (needsFiles != null) Res.string.select_originals else Res.string.resume_action),
                    onYes = resume,
                )
            }
            if (confirming) QuestionDialog(onDismiss = { confirming = false }) {
                PanelTitle(stringResource(Res.string.forget_question))
                Text(stringResource(Res.string.forget_help), textAlign = TextAlign.Center)
                ChoiceButtons(
                    noText = stringResource(Res.string.cancel),
                    onNo = { confirming = false },
                    yesText = stringResource(Res.string.forget_send),
                    onYes = { confirming = false; viewModel.onForget(batch.id) },
                )
            }
        }
    }
}
