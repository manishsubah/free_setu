package com.manishsubah.freesetu.core.designsystem.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.unit.dp

/** [fraction] goes from 0 to 1. The bar glides to it. */
@Composable
fun LabeledProgressBar(fraction: Float, label: String, modifier: Modifier = Modifier, percent: Int = (fraction * 100).toInt()) {
    val target = fraction.coerceIn(0f, 1f)
    // Match the 100 ms reporting cadence without a spring that trails a fast transfer.
    val shown by animateFloatAsState(target, tween(100, easing = LinearEasing), label = "Transfer progress")
    val completed = percent.coerceIn(0, 100)
    // Expose one progress node based on measured bytes, independent of animation frames.
    Column(
        modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = label
            progressBarRangeInfo = ProgressBarRangeInfo(completed.toFloat(), 0f..100f)
        },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LinearProgressIndicator(progress = { shown }, modifier = Modifier.fillMaxWidth().height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text("$completed%", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}
