package com.manishsubah.freesetu.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.manishsubah.freesetu.core.designsystem.theme.Spacing

/** Width left after navigation and system insets. Leave more room for enlarged labels. */
internal fun fitsTwoPanes(width: Dp, fontScale: Float): Boolean =
    width >= Spacing.large * 3 + 640.dp * fontScale.coerceAtLeast(1f)

fun pagePadding(width: Dp, height: Dp): Dp =
    if (width < 400.dp || height < 480.dp) Spacing.medium else Spacing.large

internal val MaxContentWidth = 560.dp
private val MaxPageWidth = 1040.dp

/** Keep both groups in the same composition and scroll container as the window changes shape. */
@Composable
fun AdaptiveScreen(
    title: String,
    primary: @Composable ColumnScope.() -> Unit,
    secondary: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(
        Modifier.fillMaxSize().safeDrawingPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        val split = fitsTwoPanes(minOf(maxWidth, MaxPageWidth), LocalDensity.current.fontScale)
        val gutter = pagePadding(maxWidth, maxHeight)
        Column(
            Modifier.widthIn(max = if (split) MaxPageWidth else MaxContentWidth)
                .fillMaxWidth().verticalScroll(rememberScrollState()).padding(gutter),
            verticalArrangement = Arrangement.spacedBy(Spacing.medium),
        ) {
            ScreenTitle(title)
            Layout(content = {
                Pane(primary)
                Pane(secondary)
            }) { children, constraints ->
                val gap = (if (split) Spacing.large else Spacing.medium).roundToPx()
                val width = constraints.maxWidth
                val firstWidth = if (split) (width - gap) / 2 else width
                val secondWidth = if (split) width - gap - firstWidth else width
                val first = children[0].measure(constraints.copy(minWidth = 0, maxWidth = firstWidth))
                val second = children[1].measure(constraints.copy(minWidth = 0, maxWidth = secondWidth))
                val height = if (split) maxOf(first.height, second.height) else first.height + gap + second.height
                layout(width, height) {
                    first.placeRelative(0, 0)
                    if (split) second.placeRelative(firstWidth + gap, 0)
                    else second.placeRelative(0, first.height + gap)
                }
            }
        }
    }
}

@Composable
private fun Pane(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Spacing.medium),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}
