package com.manishsubah.freesetu.background

import android.annotation.SuppressLint
import android.app.Notification
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import com.manishsubah.freesetu.feature.transfer.RunningTransfer
import com.manishsubah.freesetu.feature.transfer.RunningTransfers
import com.manishsubah.freesetu.feature.transfer.TransferDirection
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveController
import com.manishsubah.freesetu.feature.transfer.send.SendController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import kotlin.time.Duration.Companion.milliseconds

/** Android ignores updates of a notification that come much faster. */
private val PAUSE_BETWEEN_UPDATES = 500.milliseconds

/**
 * Tells Android that files are moving, so it neither blocks the network nor stops the app when the user leaves.
 *
 * It moves no files itself. It shows the running transfers, and stops as soon as there are none.
 */
class TransferService : Service(), KoinComponent {

    private val transfers: RunningTransfers by inject()
    private val sending: SendController by inject()
    private val receiving: ReceiveController by inject()
    private val notifications: TransferNotifications by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var waitingForTheEnd: Job? = null
    private var updating: Job? = null

    /** Android ties the service to one notification. A second direction gets an ordinary one. */
    private var mainDirection: TransferDirection? = null
    private var shown = emptyList<RunningTransfer>()
    private val wakeLock by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FreeSetu:transfer")
    }

    /** Called for every start, also when the service already runs. */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            TransferDirection.Sending.cancelAction -> sending.cancelTransfer()
            TransferDirection.Receiving.cancelAction -> receiving.cancelTransfer()
        }
        show(transfers.current)
        // Android stops the app when a new service does not do this within seconds, even with nothing to show.
        if (mainDirection == null) startForeground(TransferDirection.Sending, notifications.empty())
        if (updating == null) updating = scope.launch { keepUpdating() }
        stayAwake()
        waitingForTheEnd?.cancel()
        waitingForTheEnd = scope.launch {
            transfers.isAnyRunning.first { !it }
            // With the id, Android ignores this when another start is already on its way.
            stopSelf(startId)
        }
        // Android then takes back the permission to read the files when the service stops, and not only at the next
        // restart of the phone. After a crash it starts the service again, which finds nothing running and stops.
        return START_REDELIVER_INTENT
    }

    /** Needs no time limit: a transfer in which nothing moves ends by itself, and the service with it. */
    @SuppressLint("WakelockTimeout")
    private fun stayAwake() {
        if (!wakeLock.isHeld) wakeLock.acquire()
    }

    private suspend fun keepUpdating() = transfers.running.conflate().collect {
        show(it)
        delay(PAUSE_BETWEEN_UPDATES)
    }

    private fun show(running: List<RunningTransfer>) {
        val main = running.find { it.direction == mainDirection } ?: running.firstOrNull() ?: return
        // Only what has changed: Android ignores an app that calls too often.
        val changed = running - shown.toSet()
        if (main.direction != mainDirection) {
            startForeground(main.direction, notifications.running(main))
            (changed - main).forEach(notifications::show)
        } else {
            changed.forEach(notifications::show)
        }
        (shown.map { it.direction } - running.map { it.direction }.toSet()).forEach(notifications::hideRunning)
        shown = running
    }

    private fun startForeground(direction: TransferDirection, notification: Notification) {
        mainDirection = direction
        startForeground(
            notifications.runningId(direction), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
    }

    override fun onDestroy() {
        scope.cancel()
        shown.forEach { notifications.hideRunning(it.direction) }
        if (wakeLock.isHeld) wakeLock.release()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
