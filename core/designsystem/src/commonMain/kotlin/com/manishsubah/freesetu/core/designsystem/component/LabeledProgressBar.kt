package com.manishsubah.freesetu.core.designsystem.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier

/** [fraction] goes from 0 to 1. The bar glides to it. */
@Composable
fun LabeledProgressBar(fraction: Float, label: String, modifier: Modifier = Modifier) {
    val shown by animateFloatAsState(fraction, ProgressIndicatorDefaults.ProgressAnimationSpec)
    // Read inside the lambda, so every frame only draws the bar again and does not recompose.
    LinearProgressIndicator(progress = { shown }, modifier = modifier.fillMaxWidth())
    Text(label)
}
