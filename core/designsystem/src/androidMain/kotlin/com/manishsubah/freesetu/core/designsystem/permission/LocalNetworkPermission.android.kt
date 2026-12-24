package com.manishsubah.freesetu.core.designsystem.permission

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.runtime.Composable

@Composable
actual fun rememberLocalNetworkPermission(onResult: (isGranted: Boolean) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(RequestPermission(), onResult)
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            // Answers at once, without a dialog, when the user has already allowed it.
            launcher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        } else {
            onResult(true)
        }
    }
}
