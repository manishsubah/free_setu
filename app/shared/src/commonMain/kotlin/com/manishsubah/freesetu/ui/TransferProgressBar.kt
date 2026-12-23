package com.manishsubah.freesetu.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.manishsubah.freesetu.core.domain.TransferProgress
import com.manishsubah.freesetu.resources.Res
import com.manishsubah.freesetu.resources.progress
import org.jetbrains.compose.resources.stringResource

@Composable
fun TransferProgressBar(progress: TransferProgress) {
    LinearProgressIndicator(
        progress = { progress.fraction },
        modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
    )
    Text(
        stringResource(Res.string.progress, fileSizeText(progress.doneBytes), fileSizeText(progress.totalBytes)),
    )
}
