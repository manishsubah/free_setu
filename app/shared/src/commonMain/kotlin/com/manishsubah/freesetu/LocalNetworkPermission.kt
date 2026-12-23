package com.manishsubah.freesetu

import androidx.compose.runtime.Composable

/** Asks the user for local network access where the system requires it, then reports the answer. */
fun interface LocalNetworkPermission {
    fun request(onResult: (isGranted: Boolean) -> Unit)
}

@Composable
expect fun rememberLocalNetworkPermission(): LocalNetworkPermission
