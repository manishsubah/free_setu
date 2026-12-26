package com.manishsubah.freesetu.background

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import com.manishsubah.freesetu.app.shared.R
import com.manishsubah.freesetu.core.domain.TransferProgress
import com.manishsubah.freesetu.feature.transfer.RunningTransfer
import com.manishsubah.freesetu.feature.transfer.TransferDirection
import com.manishsubah.freesetu.feature.transfer.TransferResult

private const val CHANNEL = "transfers"
private const val PERCENT = 100

/** Draws what the user sees outside the app. If they have not allowed notifications, Android hides all of them. */
internal class TransferNotifications(private val context: Context) {

    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        // Low: visible in the status bar, but without a sound for every update.
        val channel = NotificationChannel(
            CHANNEL, context.getString(R.string.transfer_channel), NotificationManager.IMPORTANCE_LOW,
        )
        manager.createNotificationChannel(channel)
    }

    fun show(transfer: RunningTransfer) = manager.notify(runningId(transfer.direction), running(transfer))

    fun show(result: TransferResult) = manager.notify(resultId(result.direction), finished(result))

    fun hideRunning(direction: TransferDirection) = manager.cancel(runningId(direction))

    fun hideResult(direction: TransferDirection) = manager.cancel(resultId(direction))

    fun runningId(direction: TransferDirection) = if (direction == TransferDirection.Sending) 1 else 2

    private fun resultId(direction: TransferDirection) = if (direction == TransferDirection.Sending) 3 else 4

    fun running(transfer: RunningTransfer): Notification {
        val isSending = transfer.direction == TransferDirection.Sending
        val title = if (isSending) R.string.transfer_sending else R.string.transfer_receiving
        val progress = transfer.progress
        val detail = when {
            transfer.reconnecting && isSending -> context.getString(R.string.transfer_reconnecting)
            transfer.reconnecting -> context.getString(R.string.transfer_waiting_resume)
            else -> progress?.let(::fileText) ?: context.getString(R.string.transfer_waiting)
        }
        return ongoing()
            .setContentTitle(context.getString(title, transfer.deviceName))
            .setContentText(detail)
            .setProgress(PERCENT, ((progress?.fraction ?: 0f) * PERCENT).toInt(), progress == null)
            .apply { if (isSending || !transfer.reconnecting) addAction(cancelAction(transfer.direction)) }
            .build()
    }

    /** For the short moment in which the service runs, but no transfer does. */
    fun empty(): Notification = ongoing().setContentTitle(context.getString(R.string.transfer_running)).build()

    private fun ongoing() = base().setOngoing(true).apply {
        // Otherwise Android waits up to 10 seconds before it shows the notification.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
    }

    private fun base() = Notification.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_transfer)
        .setOnlyAlertOnce(true)
        .setContentIntent(openApp())

    private fun fileText(progress: TransferProgress) = if (progress.fileCount == 1) {
        progress.fileName
    } else {
        context.getString(R.string.transfer_file, progress.fileNumber, progress.fileCount, progress.fileName)
    }

    private fun finished(result: TransferResult): Notification {
        val isSending = result.direction == TransferDirection.Sending
        val (deviceName, done, all) = Triple(result.deviceName, result.doneCount, result.fileCount)
        val title = when (done) {
            0 -> context.getString(if (isSending) R.string.transfer_sent_none else R.string.transfer_saved_none, deviceName)
            all -> context.resources.getQuantityString(
                if (isSending) R.plurals.transfer_sent else R.plurals.transfer_saved, done, done, deviceName,
            )
            else -> context.getString(
                if (isSending) R.string.transfer_sent_some else R.string.transfer_saved_some, done, all, deviceName,
            )
        }
        val isComplete = done > 0 && done == all
        return base()
            .setContentTitle(title)
            .setContentText(if (isComplete) null else context.getString(R.string.transfer_details))
            .setAutoCancel(true)
            .build()
    }

    private fun cancelAction(direction: TransferDirection): Notification.Action {
        val intent = Intent(context, TransferService::class.java).setAction(direction.cancelAction)
        val pending = PendingIntent.getService(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        val icon = Icon.createWithResource(context, R.drawable.ic_transfer)
        return Notification.Action.Builder(icon, context.getString(R.string.transfer_cancel), pending).build()
    }

    /** Brings back the open app, or starts it. */
    private fun openApp(): PendingIntent? {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }
}

internal val TransferDirection.cancelAction get() = "com.manishsubah.freesetu.CANCEL_$name"
