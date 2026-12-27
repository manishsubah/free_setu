package com.manishsubah.freesetu.feature.transfer.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.style.TextAlign
import com.manishsubah.freesetu.core.designsystem.component.LabeledProgressBar
import com.manishsubah.freesetu.core.domain.TransferProgress
import com.manishsubah.freesetu.feature.transfer.resources.Res
import com.manishsubah.freesetu.feature.transfer.resources.file_number
import com.manishsubah.freesetu.feature.transfer.resources.finishing_transfer
import com.manishsubah.freesetu.feature.transfer.resources.progress
import com.manishsubah.freesetu.feature.transfer.speed.TransferSpeed
import com.manishsubah.freesetu.feature.transfer.speed.speedText
import org.jetbrains.compose.resources.stringResource

/** The progress of all files together. */
@Composable
fun TransferProgressBar(progress: TransferProgress, speed: TransferSpeed?) {
    if (progress.fileCount > 1) {
        Text(stringResource(Res.string.file_number, progress.fileNumber, progress.fileCount))
    }
    LabeledProgressBar(
        fraction = progress.fraction,
        percent = progressPercent(progress.doneBytes, progress.totalBytes),
        label = stringResource(
            Res.string.progress,
            fileSizeText(progress.doneBytes),
            fileSizeText(progress.totalBytes),
        ),
    )
    // Takes its place before there is a speed, so the Cancel button does not jump.
    val detail = when {
        speed == null -> ""
        progress.doneBytes >= progress.totalBytes -> stringResource(Res.string.finishing_transfer)
        else -> speedText(speed)
    }
    Text(detail, textAlign = TextAlign.Center)
}

/** Float fractions can round up to 1 before the last byte of a large file. */
internal fun progressPercent(done: Long, total: Long): Int = when {
    total <= 0 || done >= total -> 100
    done <= 0 -> 0
    else -> (done.toDouble() * 100 / total).toInt().coerceAtMost(99)
}
