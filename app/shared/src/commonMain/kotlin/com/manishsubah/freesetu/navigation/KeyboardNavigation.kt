package com.manishsubah.freesetu.navigation

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

/** Leave text input, screen reader chords and activation keys to the focused control. */
internal fun tabShortcut(key: Key, ctrl: Boolean, meta: Boolean, alt: Boolean, shift: Boolean): Tab? {
    if (ctrl == meta || alt || shift) return null
    return when (key) {
        Key.One -> Tab.Devices
        Key.Two -> Tab.History
        Key.Three -> Tab.Settings
        else -> null
    }
}

internal fun Modifier.tabShortcuts(select: (Tab) -> Unit) = onPreviewKeyEvent { event ->
    val tab = tabShortcut(event.key, event.isCtrlPressed, event.isMetaPressed, event.isAltPressed, event.isShiftPressed)
        ?: return@onPreviewKeyEvent false
    if (event.type == KeyEventType.KeyDown) select(tab)
    true
}
