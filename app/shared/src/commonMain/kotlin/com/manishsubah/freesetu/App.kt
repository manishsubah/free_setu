package com.manishsubah.freesetu

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.manishsubah.freesetu.core.designsystem.component.ScreenColumn
import com.manishsubah.freesetu.core.designsystem.theme.FreeSetuTheme
import com.manishsubah.freesetu.navigation.ReceiverNavigation
import com.manishsubah.freesetu.navigation.SenderNavigation
import com.manishsubah.freesetu.resources.Res
import com.manishsubah.freesetu.resources.unsupported
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

@Composable
fun App() {
    val role = koinInject<DeviceRole>()
    FreeSetuTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            when (role) {
                DeviceRole.Sends -> SenderNavigation()
                DeviceRole.Receives -> ReceiverNavigation()
                DeviceRole.Unsupported -> ScreenColumn {
                    Text(stringResource(Res.string.unsupported, getPlatform().name))
                }
            }
        }
    }
}
