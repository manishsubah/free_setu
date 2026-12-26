package com.manishsubah.freesetu.background

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.manishsubah.freesetu.feature.transfer.RunningTransfers
import kotlinx.coroutines.flow.first
import org.koin.compose.koinInject

/**
 * Asks during the first transfer, because only then does the user see what the notification is for. The transfer does
 * not wait for the answer. After two refusals, Android does not ask any more.
 */
@Composable
fun AskForNotifications() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val transfers = koinInject<RunningTransfers>()
    val launcher = rememberLauncherForActivityResult(RequestPermission()) {}
    var wasAsked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (wasAsked) return@LaunchedEffect
        transfers.isAnyRunning.first { it }
        wasAsked = true
        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
