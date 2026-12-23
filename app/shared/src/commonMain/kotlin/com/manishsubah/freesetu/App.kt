package com.manishsubah.freesetu

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.manishsubah.freesetu.connect.ConnectScreen
import com.manishsubah.freesetu.connect.ConnectViewModel
import com.manishsubah.freesetu.receive.ReceiveScreen
import com.manishsubah.freesetu.receive.ReceiveViewModel
import com.manishsubah.freesetu.resources.Res
import com.manishsubah.freesetu.resources.unsupported
import org.jetbrains.compose.resources.stringResource

@Composable
fun App(mode: AppMode) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .safeDrawingPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when (mode) {
                    is AppMode.Connect -> ConnectScreen(
                        viewModel = viewModel { ConnectViewModel(mode.connector, mode.sender) },
                        filePicker = mode.filePicker,
                    )
                    is AppMode.Receive -> ReceiveScreen(viewModel { ReceiveViewModel(mode.listener) })
                    AppMode.Unsupported -> Text(stringResource(Res.string.unsupported, getPlatform().name))
                }
            }
        }
    }
}
