package com.manishsubah.freesetu.feature.transfer.send

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manishsubah.freesetu.core.designsystem.component.ChoiceButtons
import com.manishsubah.freesetu.core.designsystem.component.ErrorMessage
import com.manishsubah.freesetu.core.designsystem.component.LoadingMessage
import com.manishsubah.freesetu.core.designsystem.component.PrimaryButton
import com.manishsubah.freesetu.core.designsystem.component.ScreenColumn
import com.manishsubah.freesetu.core.designsystem.component.ScreenTitle
import com.manishsubah.freesetu.core.designsystem.component.SecondaryButton
import com.manishsubah.freesetu.core.designsystem.permission.rememberLocalNetworkPermission
import com.manishsubah.freesetu.core.domain.MAX_FILES_PER_TRANSFER
import com.manishsubah.freesetu.core.domain.SendOutcome
import com.manishsubah.freesetu.feature.transfer.FilePicker
import com.manishsubah.freesetu.feature.transfer.resources.Res
import com.manishsubah.freesetu.feature.transfer.resources.cancel
import com.manishsubah.freesetu.feature.transfer.resources.choose_files
import com.manishsubah.freesetu.feature.transfer.resources.new_send
import com.manishsubah.freesetu.feature.transfer.resources.opening_files
import com.manishsubah.freesetu.feature.transfer.resources.permission_needed
import com.manishsubah.freesetu.feature.transfer.resources.repair_file
import com.manishsubah.freesetu.feature.transfer.resources.resume_unavailable
import com.manishsubah.freesetu.feature.transfer.resources.retry_number
import com.manishsubah.freesetu.feature.transfer.resources.send_cancelled
import com.manishsubah.freesetu.feature.transfer.resources.send_title
import com.manishsubah.freesetu.feature.transfer.resources.sending
import com.manishsubah.freesetu.feature.transfer.resources.too_many_files
import com.manishsubah.freesetu.feature.transfer.resources.try_again
import com.manishsubah.freesetu.feature.transfer.resources.waiting_for_answer
import com.manishsubah.freesetu.feature.transfer.resources.waiting_for_answer_files
import com.manishsubah.freesetu.feature.transfer.resources.checking_selection
import com.manishsubah.freesetu.feature.transfer.resources.confirm_send
import com.manishsubah.freesetu.feature.transfer.resources.selection_unavailable
import com.manishsubah.freesetu.feature.transfer.resources.total_size
import com.manishsubah.freesetu.feature.transfer.ui.FileList
import com.manishsubah.freesetu.feature.transfer.ui.FileRow
import com.manishsubah.freesetu.feature.transfer.ui.TransferProgressBar
import com.manishsubah.freesetu.feature.transfer.ui.fileSizeText
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

@Composable
fun SendScreen(viewModel: SendViewModel, onBack: () -> Unit, filePicker: FilePicker = koinInject()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val target = state.target
    if (target == null) {
        // Android can stop the app and later reopen it on this screen, without the chosen device.
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val pending by viewModel.pending.collectAsStateWithLifecycle()
    LaunchedEffect(target.key) { viewModel.refresh() }
    val batches = remember(pending, target.key) { pending.filter { it.peer == target.key } }
    val chooseFiles = filePicker.rememberLauncher(viewModel::onFilesPicked)

    val sendKnownFiles = rememberLocalNetworkPermission { isGranted ->
        if (isGranted) viewModel.onTryAgain() else viewModel.onPermissionDenied()
    }

    val step = state.step
    ScreenColumn {
        ScreenTitle(stringResource(Res.string.send_title, target.name), onBack = {
            if (step is SendStep.Review || step == SendStep.CheckingSelection) viewModel.onDiscardSelection()
            onBack()
        })
        if (batches.isNotEmpty() && step !is SendStep.Running && step !is SendStep.Review &&
            step != SendStep.CheckingSelection
        ) {
            ResumeList(batches, step, viewModel, filePicker)
            if (step is SendStep.Ready && step.lastResult == null ||
                step is SendStep.NeedsOriginals
            ) {
                SecondaryButton(stringResource(Res.string.new_send), chooseFiles)
                return@ScreenColumn
            }
        }
        SendContent(step, chooseFiles, sendKnownFiles, viewModel::onCancel, viewModel::onDiscardSelection)
    }
}

@Composable
private fun SendContent(
    step: SendStep,
    onChooseFiles: () -> Unit,
    onTryAgain: () -> Unit,
    onCancel: () -> Unit,
    onDiscard: () -> Unit,
) {
    when (step) {
        is SendStep.Running -> {
            RunningTransfer(step)
            SecondaryButton(stringResource(Res.string.cancel), onCancel)
            return
        }
        SendStep.CheckingSelection -> {
            LoadingMessage(stringResource(Res.string.checking_selection))
            SecondaryButton(stringResource(Res.string.cancel), onDiscard)
            return
        }
        is SendStep.Review -> {
            FileList(step.files) { FileRow(it.name.value, fileSizeText(it.size)) }
            Text(stringResource(Res.string.total_size, fileSizeText(step.totalBytes)))
            ChoiceButtons(
                noText = stringResource(Res.string.cancel), onNo = onDiscard,
                yesText = stringResource(Res.string.confirm_send), onYes = onTryAgain,
            )
            return
        }
        SendStep.SelectionUnavailable -> ErrorMessage(stringResource(Res.string.selection_unavailable))
        is SendStep.Ready -> SendResult(step.lastResult)
        is SendStep.PermissionNeeded -> ErrorMessage(stringResource(Res.string.permission_needed))
        SendStep.TooManyFiles -> ErrorMessage(stringResource(Res.string.too_many_files, MAX_FILES_PER_TRANSFER))
        is SendStep.NeedsOriginals, SendStep.ResumeUnavailable -> ErrorMessage(stringResource(Res.string.resume_unavailable))
        SendStep.Cancelled -> ErrorMessage(stringResource(Res.string.send_cancelled))
    }
    val canTryAgain = when (step) {
        is SendStep.Ready -> step.lastResult is SendOutcome.NotConnected
        is SendStep.PermissionNeeded -> step.hasFiles
        else -> false
    }
    if (canTryAgain) {
        PrimaryButton(stringResource(Res.string.try_again), onTryAgain)
        SecondaryButton(stringResource(Res.string.choose_files), onChooseFiles)
    } else {
        PrimaryButton(stringResource(Res.string.choose_files), onChooseFiles)
    }
}

@Composable
private fun RunningTransfer(step: SendStep.Running) {
    when (step) {
        SendStep.OpeningFiles -> LoadingMessage(stringResource(Res.string.opening_files))
        is SendStep.WaitingForAnswer -> LoadingMessage(waitingText(step.fileNames))
        is SendStep.Reconnecting -> {
            LoadingMessage(stringResource(Res.string.retry_number, step.attempt, step.limit))
            if (step.repairing) Text(stringResource(Res.string.repair_file), textAlign = TextAlign.Center)
            step.progress?.let {
                Text(it.fileName, textAlign = TextAlign.Center)
                TransferProgressBar(it, null)
            }
        }
        is SendStep.Sending -> {
            Text(stringResource(Res.string.sending, step.progress.fileName), textAlign = TextAlign.Center)
            TransferProgressBar(step.progress, step.speed)
        }
    }
}

@Composable
private fun waitingText(fileNames: List<String>): String =
    fileNames.singleOrNull()?.let { stringResource(Res.string.waiting_for_answer, it) }
        ?: pluralStringResource(Res.plurals.waiting_for_answer_files, fileNames.size, fileNames.size)
