package com.manishsubah.freesetu.ui

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import com.manishsubah.freesetu.core.domain.KeyFingerprint

private const val CHARACTERS_IN_GROUP = 4
private const val GROUPS_IN_LINE = 4

/** Shows a key in small groups, laid out the same on every device so two screens are easy to compare. */
@Composable
fun KeyText(key: KeyFingerprint) {
    val lines = key.hex.uppercase().chunked(CHARACTERS_IN_GROUP).chunked(GROUPS_IN_LINE)
    SelectionContainer {
        Text(
            text = lines.joinToString("\n") { it.joinToString(" ") },
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
    }
}
