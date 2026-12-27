package com.manishsubah.freesetu

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.manishsubah.freesetu.core.designsystem.component.ScreenColumn
import com.manishsubah.freesetu.core.designsystem.theme.FreeSetuTheme
import com.manishsubah.freesetu.navigation.AppNavigation
import com.manishsubah.freesetu.resources.Res
import com.manishsubah.freesetu.resources.unsupported
import org.jetbrains.compose.resources.stringResource

@Composable
fun App() = AppTheme { AppNavigation() }

/** For systems that can show the app, but cannot send files yet. */
@Composable
internal fun UnsupportedApp() = AppTheme {
    ScreenColumn { Text(stringResource(Res.string.unsupported, getPlatform().name)) }
}

@Composable
internal fun AppTheme(content: @Composable () -> Unit) = FreeSetuTheme {
    Surface(modifier = Modifier.fillMaxSize(), content = content)
}
