package com.manishsubah.freesetu.feature.transfer

import com.manishsubah.freesetu.core.domain.ReceiveFailure
import com.manishsubah.freesetu.core.domain.SendOutcome
import com.manishsubah.freesetu.core.domain.TransferProgress
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveStatus
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveUiState
import com.manishsubah.freesetu.feature.transfer.receive.isReceiving
import com.manishsubah.freesetu.feature.transfer.send.SendStep
import com.manishsubah.freesetu.feature.transfer.send.SendUiState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge

enum class TransferDirection { Sending, Receiving }

/** [progress] is null until the first file moves. */
data class RunningTransfer(
    val direction: TransferDirection,
    val deviceName: String,
    val progress: TransferProgress?,
    val reconnecting: Boolean = false,
)

/** When no file could even be offered, both counts are 0. */
data class TransferResult(
    val direction: TransferDirection,
    val deviceName: String,
    val doneCount: Int,
    val fileCount: Int,
)

/** Both directions together, for a platform that has to do something while files are moving. */
class RunningTransfers(private val sending: StateFlow<SendUiState>, private val receiving: StateFlow<ReceiveUiState>) {

    val current: List<RunningTransfer> get() = listOfNotNull(sending.value.running(), receiving.value.running())

    val running: Flow<List<RunningTransfer>> =
        combine(sending, receiving) { send, receive -> listOfNotNull(send.running(), receive.running()) }
            .distinctUntilChanged()

    val isAnyRunning: Flow<Boolean> = running.map { it.isNotEmpty() }.distinctUntilChanged()

    /** How each transfer ended, unless the user of this device cancelled it. */
    val results: Flow<TransferResult> = merge(
        sending.map { it.result() }.distinctUntilChanged(),
        receiving.map { it.result() }.distinctUntilChanged(),
    ).filterNotNull()
}

private fun SendUiState.running(): RunningTransfer? {
    if (step !is SendStep.Running) return null
    val retry = step as? SendStep.Reconnecting
    return RunningTransfer(
        TransferDirection.Sending, target?.name.orEmpty(),
        retry?.progress ?: (step as? SendStep.Sending)?.progress, reconnecting = retry != null,
    )
}

private fun SendUiState.result(): TransferResult? {
    val outcome = (step as? SendStep.Ready)?.lastResult ?: return null
    val files = (outcome as? SendOutcome.Done)?.files.orEmpty()
    val sentCount = files.count { it.problem == null }
    return TransferResult(TransferDirection.Sending, target?.name.orEmpty(), sentCount, files.size)
}

private fun ReceiveUiState.running(): RunningTransfer? {
    if (this !is ReceiveUiState.Listening || !isReceiving) return null
    return RunningTransfer(
        TransferDirection.Receiving, senderName.orEmpty(),
        (transfer as? ReceiveStatus.Receiving)?.progress, reconnecting = transfer is ReceiveStatus.Waiting,
    )
}

private fun ReceiveUiState.result(): TransferResult? {
    val files = ((this as? ReceiveUiState.Listening)?.transfer as? ReceiveStatus.Finished)?.files ?: return null
    if (files.any { it.failure == ReceiveFailure.CancelledByReceiver }) return null
    val savedCount = files.count { it.failure == null }
    return TransferResult(TransferDirection.Receiving, senderName.orEmpty(), savedCount, files.size)
}
