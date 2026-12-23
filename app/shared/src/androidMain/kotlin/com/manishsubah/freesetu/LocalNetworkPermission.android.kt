package com.manishsubah.freesetu

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

@Composable
actual fun rememberLocalNetworkPermission(): LocalNetworkPermission {
    var pendingResult by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(RequestPermission()) { isGranted ->
        pendingResult?.invoke(isGranted)
        pendingResult = null
    }
    return remember(launcher) {
        LocalNetworkPermission { onResult ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
                pendingResult = onResult
                // Answers at once, without a dialog, when the user has already allowed it.
                launcher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
            } else {
                onResult(true)
            }
        }
    }
}
