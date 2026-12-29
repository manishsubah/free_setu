package com.manishsubah.freesetu

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.manishsubah.freesetu.core.domain.APP_NAME
import com.manishsubah.freesetu.desktop.resources.Res
import com.manishsubah.freesetu.desktop.resources.freesetu_icon
import com.manishsubah.freesetu.di.startDependencies
import org.jetbrains.compose.resources.painterResource
import java.awt.Taskbar
import javax.imageio.ImageIO

fun main() {
    startDependencies()
    setDockIcon()
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = APP_NAME,
            icon = painterResource(Res.drawable.freesetu_icon),
            // Tall enough to show the whole QR code without scrolling.
            state = rememberWindowState(size = DpSize(840.dp, 760.dp)),
        ) {
            DesktopApp()
        }
    }
}

/**
 * Runs started from the IDE may not use the packaged .icns, and would show the Java icon in the Mac Dock.
 * macOS does not round this image, so the PNG already has the rounded shape and clear margin.
 */
private fun setDockIcon() {
    val stream = Thread.currentThread().contextClassLoader.getResourceAsStream("freesetu-256.png") ?: return
    val image = stream.use(ImageIO::read) ?: return
    if (!Taskbar.isTaskbarSupported()) return
    val taskbar = Taskbar.getTaskbar()
    if (taskbar.isSupported(Taskbar.Feature.ICON_IMAGE)) {
        taskbar.iconImage = image
    }
}
