package com.manishsubah.freesetu.core.designsystem.component

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** [fraction] goes from 0 to 1. */
@Composable
fun LabeledProgressBar(fraction: Float, label: String, modifier: Modifier = Modifier) {
    LinearProgressIndicator(progress = { fraction }, modifier = modifier.fillMaxWidth())
    Text(label)
}
