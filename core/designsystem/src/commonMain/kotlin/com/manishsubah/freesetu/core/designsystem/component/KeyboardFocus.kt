package com.manishsubah.freesetu.core.designsystem.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.dp

/** Move keyboard focus when a new screen or editor replaces the control that opened it. */
@Composable
fun Modifier.initialKeyboardFocus(): Modifier {
    val input = LocalInputModeManager.current
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (input.inputMode == InputMode.Keyboard) requester.requestFocus()
    }
    return focusRequester(requester)
}

/** Observe the control's own focus target. No extra Tab stop or layout change. */
@Composable
fun Modifier.keyboardFocusRing(): Modifier {
    val focused = remember { mutableStateOf(false) }
    return onFocusChanged { focused.value = it.isFocused }.drawWithContent {
        drawContent()
        if (focused.value) {
            // Two tones stay visible on filled buttons, outlined controls and both themes.
            inset(2.dp.toPx()) {
                val radius = CornerRadius(10.dp.toPx())
                drawRoundRect(Color.White, cornerRadius = radius, style = Stroke(4.dp.toPx()))
                drawRoundRect(Color.Black, cornerRadius = radius, style = Stroke(2.dp.toPx()))
            }
        }
    }
}
