package com.manishsubah.freesetu.feature.devices

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp

/** The file travels along the bridge in the app mark once, when the empty state appears. */
@Composable
internal fun PairingBridge() {
    val colors = MaterialTheme.colorScheme
    val path = remember { Path().apply { moveTo(34f, 57f); quadraticTo(100f, -12f, 166f, 57f) } }
    val travel = remember { Animatable(0f) }
    LaunchedEffect(Unit) { travel.animateTo(.5f, tween(480, easing = LinearOutSlowInEasing)) }
    Canvas(Modifier.size(200.dp, 120.dp)) {
        scale(size.width / 200f, pivot = Offset.Zero) {
            val ink = colors.primary
            val paper = colors.surface
            val edge = Stroke(3f, cap = StrokeCap.Round)
            drawPath(path, colors.outlineVariant, style = edge)
            drawRoundRect(colors.primaryContainer, Offset(14f, 43f), Size(40f, 68f), CornerRadius(8f))
            drawRoundRect(ink, Offset(14f, 43f), Size(40f, 68f), CornerRadius(8f), edge)
            drawLine(ink, Offset(29f, 104f), Offset(39f, 104f), 3f, StrokeCap.Round)
            drawRoundRect(colors.tertiaryContainer, Offset(118f, 54f), Size(72f, 48f), CornerRadius(5f))
            drawRoundRect(ink, Offset(118f, 54f), Size(72f, 48f), CornerRadius(5f), edge)
            drawLine(ink, Offset(112f, 109f), Offset(196f, 109f), 5f, StrokeCap.Round)
            val t = travel.value
            val file = Offset(34f + 132f * t, 57f - 138f * t * (1f - t))
            drawRoundRect(paper, file - Offset(17f, 21f), Size(34f, 42f), CornerRadius(7f))
            drawRoundRect(ink, file - Offset(13f, 17f), Size(26f, 34f), CornerRadius(4f))
            drawLine(colors.onPrimary, file - Offset(6f, 3f), file + Offset(6f, -3f), 2f, StrokeCap.Round)
            drawLine(colors.onPrimary, file + Offset(-6f, 4f), file + Offset(2f, 4f), 2f, StrokeCap.Round)
        }
    }
}
