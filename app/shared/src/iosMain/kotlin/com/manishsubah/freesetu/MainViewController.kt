package com.manishsubah.freesetu

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.window.ComposeUIViewController
import com.manishsubah.freesetu.core.storage.keepAppFoldersOutOfBackups
import com.manishsubah.freesetu.feature.transfer.receive.LocalReceiveInFilesApp
import platform.UIKit.UIViewController

fun MainViewController(): UIViewController {
    keepAppFoldersOutOfBackups()
    return ComposeUIViewController {
        CompositionLocalProvider(LocalReceiveInFilesApp provides true) { App() }
    }
}
