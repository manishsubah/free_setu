package com.manishsubah.freesetu.core.designsystem.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** [fraction] goes from 0 to 1. The bar glides to it. */
@Composable
fun LabeledProgressBar(fraction: Float, label: String, modifier: Modifier = Modifier, percent: Int = (fraction * 100).toInt()) {
    val target = fraction.coerceIn(0f, 1f)
    // Match the 100 ms reporting cadence without a spring that trails a fast transfer.
    val shown by animateFloatAsState(target, tween(100, easing = LinearEasing), label = "Transfer progress")
    // Read inside the lambda, so every frame only draws the bar again and does not recompose.
    LinearProgressIndicator(progress = { shown }, modifier = modifier.fillMaxWidth().height(8.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text("${percent.coerceIn(0, 100)}%", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    }
}
