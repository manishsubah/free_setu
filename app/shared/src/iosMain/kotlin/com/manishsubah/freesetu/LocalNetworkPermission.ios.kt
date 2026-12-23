package com.manishsubah.freesetu

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

@Composable
actual fun rememberLocalNetworkPermission(): LocalNetworkPermission =
    remember { LocalNetworkPermission { onResult -> onResult(true) } }
