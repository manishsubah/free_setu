package com.manishsubah.freesetu.feature.transfer.connect

import androidx.compose.runtime.Composable
import com.manishsubah.freesetu.core.designsystem.component.ErrorMessage
import com.manishsubah.freesetu.core.designsystem.component.Panel
import com.manishsubah.freesetu.core.designsystem.component.SuccessMessage
import com.manishsubah.freesetu.core.domain.Refusal
import com.manishsubah.freesetu.core.domain.SendOutcome
import com.manishsubah.freesetu.core.domain.SendProblem
import com.manishsubah.freesetu.core.domain.SentFile
import com.manishsubah.freesetu.feature.transfer.resources.Res
import com.manishsubah.freesetu.feature.transfer.resources.connected
import com.manishsubah.freesetu.feature.transfer.resources.file_interrupted
import com.manishsubah.freesetu.feature.transfer.resources.file_sent
import com.manishsubah.freesetu.feature.transfer.resources.nothing_sent
import com.manishsubah.freesetu.feature.transfer.resources.send_busy
import com.manishsubah.freesetu.feature.transfer.resources.send_declined
import com.manishsubah.freesetu.feature.transfer.resources.send_interrupted
import com.manishsubah.freesetu.feature.transfer.resources.send_no_space
import com.manishsubah.freesetu.feature.transfer.resources.send_not_saved
import com.manishsubah.freesetu.feature.transfer.resources.send_unreadable
import com.manishsubah.freesetu.feature.transfer.resources.sent
import com.manishsubah.freesetu.feature.transfer.resources.sent_files
import com.manishsubah.freesetu.feature.transfer.resources.sent_some
import com.manishsubah.freesetu.feature.transfer.resources.unknown_file
import com.manishsubah.freesetu.feature.transfer.ui.FileList
import com.manishsubah.freesetu.feature.transfer.ui.FileRow
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** What happened to the last transfer, or that everything is ready for the first one. */
@Composable
internal fun SendResult(outcome: SendOutcome?) {
    when (outcome) {
        null -> SuccessMessage(stringResource(Res.string.connected))
        is SendOutcome.Done -> SentFiles(outcome.files)
        is SendOutcome.NotConnected -> ErrorMessage(stringResource(Res.string.send_interrupted))
        is SendOutcome.Refused -> ErrorMessage(
            stringResource(
                when (outcome.reason) {
                    Refusal.Declined -> Res.string.send_declined
                    Refusal.Busy -> Res.string.send_busy
                    Refusal.NotEnoughSpace -> Res.string.send_no_space
                    Refusal.CannotSave -> Res.string.send_not_saved
                },
            ),
        )
    }
}

@Composable
private fun SentFiles(files: List<SentFile>) {
    val sentCount = files.count { it.problem == null }
    when (sentCount) {
        0 -> ErrorMessage(stringResource(Res.string.nothing_sent))
        files.size -> {
            val onlyName = files.singleOrNull()?.name
            SuccessMessage(
                if (onlyName != null) {
                    stringResource(Res.string.sent, onlyName)
                } else {
                    pluralStringResource(Res.plurals.sent_files, sentCount, sentCount)
                },
            )
            if (onlyName != null) return
        }
        else -> ErrorMessage(stringResource(Res.string.sent_some, sentCount, files.size))
    }
    Panel {
        FileList(files) { file ->
            FileRow(
                name = file.name ?: stringResource(Res.string.unknown_file),
                detail = stringResource(
                    when (file.problem) {
                        null -> Res.string.file_sent
                        SendProblem.Unreadable -> Res.string.send_unreadable
                        SendProblem.NotSaved -> Res.string.send_not_saved
                        SendProblem.Interrupted -> Res.string.file_interrupted
                    },
                ),
                isProblem = file.problem != null,
            )
        }
    }
}
