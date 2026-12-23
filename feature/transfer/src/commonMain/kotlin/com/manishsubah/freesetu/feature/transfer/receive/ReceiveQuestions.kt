package com.manishsubah.freesetu.feature.transfer.receive

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manishsubah.freesetu.core.designsystem.component.ChoiceButtons
import com.manishsubah.freesetu.core.designsystem.component.KeyText
import com.manishsubah.freesetu.core.designsystem.component.PanelTitle
import com.manishsubah.freesetu.core.designsystem.component.QuestionDialog
import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.feature.transfer.resources.Res
import com.manishsubah.freesetu.feature.transfer.resources.accept
import com.manishsubah.freesetu.feature.transfer.resources.allow
import com.manishsubah.freesetu.feature.transfer.resources.check_phone_key
import com.manishsubah.freesetu.feature.transfer.resources.decline
import com.manishsubah.freesetu.feature.transfer.resources.files_offered
import com.manishsubah.freesetu.feature.transfer.resources.refuse
import com.manishsubah.freesetu.feature.transfer.resources.total_size
import com.manishsubah.freesetu.feature.transfer.ui.FileList
import com.manishsubah.freesetu.feature.transfer.ui.FileRow
import com.manishsubah.freesetu.feature.transfer.ui.fileSizeText
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Asks the user about new phones and files, on top of whatever screen is open. One question at a time. */
@Composable
fun ReceiveQuestions(viewModel: ReceiveViewModel, onFilesAccepted: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val listening = state as? ReceiveUiState.Listening ?: return
    val keyToCheck = listening.keyToCheck
    val offer = listening.offer

    if (keyToCheck != null) {
        KeyQuestion(keyToCheck, onAllow = { viewModel.onAllow(keyToCheck) }, onRefuse = viewModel::onRefuse)
    } else if (offer != null) {
        FilesQuestion(
            offer = offer,
            onAccept = {
                viewModel.onAcceptFiles(offer)
                onFilesAccepted()
            },
            onDecline = { viewModel.onDeclineFiles(offer) },
        )
    }
}

@Composable
private fun KeyQuestion(key: KeyFingerprint, onAllow: () -> Unit, onRefuse: () -> Unit) = QuestionDialog {
    PanelTitle(stringResource(Res.string.check_phone_key))
    KeyText(key.hex)
    ChoiceButtons(
        noText = stringResource(Res.string.refuse),
        onNo = onRefuse,
        yesText = stringResource(Res.string.allow),
        onYes = onAllow,
    )
}

@Composable
private fun FilesQuestion(offer: List<FileOffer>, onAccept: () -> Unit, onDecline: () -> Unit) = QuestionDialog {
    PanelTitle(pluralStringResource(Res.plurals.files_offered, offer.size, offer.size))
    val onlyFile = offer.singleOrNull()
    if (onlyFile != null) {
        Text(onlyFile.name.value, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(fileSizeText(onlyFile.size))
    } else {
        FileList(offer) { FileRow(name = it.name.value, detail = fileSizeText(it.size)) }
        Text(stringResource(Res.string.total_size, fileSizeText(offer.sumOf { it.size })))
    }
    ChoiceButtons(
        noText = stringResource(Res.string.decline),
        onNo = onDecline,
        yesText = stringResource(Res.string.accept),
        onYes = onAccept,
    )
}
