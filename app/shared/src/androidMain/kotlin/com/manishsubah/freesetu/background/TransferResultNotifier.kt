package com.manishsubah.freesetu.background

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import com.manishsubah.freesetu.feature.transfer.RunningTransfers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

/** Tells the user how a transfer ended when the app is not on the screen. */
internal class TransferResultNotifier(
    private val transfers: RunningTransfers,
    private val scope: CoroutineScope,
    private val notifications: TransferNotifications,
) {
    /** Call once, when the app starts. */
    fun followTransfers() {
        transfers.results
            .onEach { if (!isAppOnScreen()) notifications.show(it) }
            .launchIn(scope)
        // The old result would be misleading next to a new transfer.
        transfers.running
            .map { running -> running.map { it.direction } }
            // Not for every step of the progress: Android ignores an app that calls too often.
            .distinctUntilChanged()
            .onEach { it.forEach(notifications::hideResult) }
            .launchIn(scope)
    }

    /** A running service or a locked screen makes the app less important than one that the user looks at. */
    private fun isAppOnScreen(): Boolean {
        val process = RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(process)
        return process.importance == RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }
}
