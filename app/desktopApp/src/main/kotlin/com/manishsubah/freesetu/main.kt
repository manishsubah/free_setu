package com.manishsubah.freesetu

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.manishsubah.freesetu.core.domain.APP_NAME

fun main() {
    val mode = desktopAppMode()
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = APP_NAME,
        ) {
            App(mode)
        }
    }
}
