package com.manishsubah.freesetu.core.designsystem.component

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp

private const val CHARACTERS_IN_GROUP = 4
private const val GROUPS_IN_LINE = 4

/**
 * Shows a key in small groups, laid out the same on every device so two screens are easy to compare.
 * With very large text it shrinks, because a wrapped line would break the layout.
 */
@Composable
fun KeyText(hex: String, modifier: Modifier = Modifier) {
    val lines = hex.uppercase().chunked(CHARACTERS_IN_GROUP).chunked(GROUPS_IN_LINE)
    val style = MaterialTheme.typography.titleMedium
    SelectionContainer(modifier) {
        Text(
            text = lines.joinToString("\n") { it.joinToString(" ") },
            autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = style.fontSize),
            fontFamily = FontFamily.Monospace,
            style = style,
            softWrap = false,
            maxLines = lines.size,
            textAlign = TextAlign.Center,
        )
    }
}
