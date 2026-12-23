package com.manishsubah.freesetu.core.designsystem.component

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog

/**
 * A question on top of every screen.
 *
 * Only the buttons inside close it. A click next to it could be an accident, and must not count as an answer.
 */
@Composable
fun QuestionDialog(content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = {}) {
        Panel(modifier = Modifier.verticalScroll(rememberScrollState()), content = content)
    }
}
