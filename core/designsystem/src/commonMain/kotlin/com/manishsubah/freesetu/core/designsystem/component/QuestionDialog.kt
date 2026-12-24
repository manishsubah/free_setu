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
 * Normally only the buttons inside close it. A click next to it could be an accident, and must not count as an answer.
 * Set [onDismiss] when closing the question changes nothing.
 */
@Composable
fun QuestionDialog(onDismiss: () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Panel(modifier = Modifier.verticalScroll(rememberScrollState()), content = content)
    }
}
