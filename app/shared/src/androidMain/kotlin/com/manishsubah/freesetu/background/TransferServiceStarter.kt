package com.manishsubah.freesetu.background

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.manishsubah.freesetu.feature.transfer.RunningTransfers
import com.manishsubah.freesetu.withPermissionToRead
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/** Runs the [TransferService] while files are moving. */
internal class TransferServiceStarter(
    private val transfers: RunningTransfers,
    private val scope: CoroutineScope,
    private val context: () -> Context,
) {
    private var pickedFiles: List<Uri> = emptyList()
    private var isRunning = false

    /** Call once, when the app starts. */
    fun followTransfers() {
        transfers.isAnyRunning
            .onEach {
                isRunning = it
                if (it) startService()
            }
            .launchIn(scope)
    }

    /**
     * The permission to read a file ends with the screen that received it. So the service gets it too.
     * Call this before the transfer starts.
     */
    fun keepReadable(files: List<Uri>) {
        pickedFiles = files
        // Files can already be moving in the other direction.
        if (isRunning) startService()
    }

    private fun startService() {
        val service = Intent(context(), TransferService::class.java)
        try {
            start(service.withPermissionToRead(pickedFiles))
        } catch (_: SecurityException) {
            // The permission has already ended, for example when the user tries again much later.
            start(service)
        }
    }

    private fun start(service: Intent) {
        try {
            context().startForegroundService(service)
        } catch (_: IllegalStateException) {
            // The user has already left the app. The transfer goes on for as long as Android allows.
        }
    }
}
