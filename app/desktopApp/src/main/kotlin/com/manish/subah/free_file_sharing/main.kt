package com.manish.subah.free_file_sharing

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "Free_file_sharing",
    ) {
        App()
    }
}
