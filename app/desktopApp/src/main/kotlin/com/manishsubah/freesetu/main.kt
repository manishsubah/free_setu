package com.manishsubah.freesetu

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.manishsubah.freesetu.core.domain.APP_NAME
import com.manishsubah.freesetu.di.startDependencies

fun main() {
    startDependencies()
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = APP_NAME,
            // Tall enough to show the whole key without scrolling, because the user must compare all of it.
            state = rememberWindowState(size = DpSize(840.dp, 760.dp)),
        ) {
            App()
        }
    }
}
