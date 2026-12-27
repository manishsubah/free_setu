package com.manishsubah.freesetu.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
fun SuccessMessage(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier.announced(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompletionMark()
        Text(text, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
fun ErrorMessage(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.announced(),
        color = MaterialTheme.colorScheme.error,
        textAlign = TextAlign.Center,
    )
}

@Composable
fun LoadingMessage(text: String, modifier: Modifier = Modifier) {
    CircularProgressIndicator()
    Text(text = text, modifier = modifier.announced(), textAlign = TextAlign.Center)
}

/** Draw the two strokes once. The surrounding text and controls are available immediately. */
@Composable
private fun CompletionMark() {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(300)) }
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.size(36.dp)) {
        drawCircle(colors.primaryContainer)
        val p = progress.value
        val start = Offset(size.width * .25f, center.y)
        val joint = Offset(size.width * .43f, size.height * .68f)
        val end = Offset(size.width * .76f, size.height * .34f)
        fun segment(a: Offset, b: Offset, t: Float) {
            drawLine(colors.onPrimaryContainer, a, a + (b - a) * t, 2.6.dp.toPx(), StrokeCap.Round)
        }
        segment(start, joint, (p * 3f).coerceAtMost(1f))
        if (p > 1f / 3f) segment(joint, end, (p * 3f - 1f) / 2f)
    }
}

/** Screen readers announce the text when it changes, so a user who cannot see the screen knows what happened. */
private fun Modifier.announced() = semantics { liveRegion = LiveRegionMode.Polite }
