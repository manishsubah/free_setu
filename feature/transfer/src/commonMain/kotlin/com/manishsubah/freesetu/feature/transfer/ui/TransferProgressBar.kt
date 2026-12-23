package com.manishsubah.freesetu.feature.transfer.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.manishsubah.freesetu.core.designsystem.component.LabeledProgressBar
import com.manishsubah.freesetu.core.domain.TransferProgress
import com.manishsubah.freesetu.feature.transfer.resources.Res
import com.manishsubah.freesetu.feature.transfer.resources.file_number
import com.manishsubah.freesetu.feature.transfer.resources.progress
import org.jetbrains.compose.resources.stringResource

/** The progress of all files together. */
@Composable
fun TransferProgressBar(progress: TransferProgress) {
    if (progress.fileCount > 1) {
        Text(stringResource(Res.string.file_number, progress.fileNumber, progress.fileCount))
    }
    LabeledProgressBar(
        fraction = progress.fraction,
        label = stringResource(
            Res.string.progress,
            fileSizeText(progress.doneBytes),
            fileSizeText(progress.totalBytes),
        ),
    )
}
