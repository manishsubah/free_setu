package com.manishsubah.freesetu.feature.transfer.receive

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manishsubah.freesetu.core.designsystem.component.ChoiceButtons
import com.manishsubah.freesetu.core.designsystem.component.PanelTitle
import com.manishsubah.freesetu.core.designsystem.component.QuestionDialog
import com.manishsubah.freesetu.feature.transfer.resources.Res
import com.manishsubah.freesetu.feature.transfer.resources.accept
import com.manishsubah.freesetu.feature.transfer.resources.decline
import com.manishsubah.freesetu.feature.transfer.resources.files_offered
import com.manishsubah.freesetu.feature.transfer.resources.total_size
import com.manishsubah.freesetu.feature.transfer.ui.FileList
import com.manishsubah.freesetu.feature.transfer.ui.FileRow
import com.manishsubah.freesetu.feature.transfer.ui.fileSizeText
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Asks the user about new files, on top of whatever screen is open. */
@Composable
fun ReceiveQuestions(viewModel: ReceiveViewModel, onFilesAccepted: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val question = (state as? ReceiveUiState.Listening)?.question ?: return
    FilesQuestion(
        question = question,
        onAccept = {
            viewModel.onAccept(question)
            onFilesAccepted()
        },
        onDecline = { viewModel.onDecline(question) },
    )
}

@Composable
private fun FilesQuestion(question: ReceiveQuestion, onAccept: () -> Unit, onDecline: () -> Unit) = QuestionDialog {
    val files = question.files
    PanelTitle(pluralStringResource(Res.plurals.files_offered, files.size, question.senderName, files.size))
    val onlyFile = files.singleOrNull()
    if (onlyFile != null) {
        Text(onlyFile.name.value, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(fileSizeText(onlyFile.size))
    } else {
        FileList(files) { FileRow(name = it.name.value, detail = fileSizeText(it.size)) }
        Text(stringResource(Res.string.total_size, fileSizeText(files.sumOf { it.size })))
    }
    ChoiceButtons(
        noText = stringResource(Res.string.decline),
        onNo = onDecline,
        yesText = stringResource(Res.string.accept),
        onYes = onAccept,
    )
}
