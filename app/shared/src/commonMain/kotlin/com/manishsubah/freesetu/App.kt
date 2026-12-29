package com.manishsubah.freesetu

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.manishsubah.freesetu.core.designsystem.theme.FreeSetuTheme
import com.manishsubah.freesetu.navigation.AppNavigation

@Composable
fun App() = AppTheme { AppNavigation() }

@Composable
internal fun AppTheme(content: @Composable () -> Unit) = FreeSetuTheme {
    Surface(modifier = Modifier.fillMaxSize(), content = content)
}
