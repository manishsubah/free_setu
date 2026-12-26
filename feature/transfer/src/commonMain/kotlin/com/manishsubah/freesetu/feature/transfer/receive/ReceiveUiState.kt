package com.manishsubah.freesetu.feature.transfer.receive

import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.ReceivedFile
import com.manishsubah.freesetu.core.domain.TransferProgress
import com.manishsubah.freesetu.feature.transfer.speed.TransferSpeed

sealed interface ReceiveUiState {
    data object Starting : ReceiveUiState
    data object Failed : ReceiveUiState

    /** The user must first allow this app to use the local network. */
    data object NotAllowed : ReceiveUiState

    /** [senderName] is the device whose files the user accepted last. */
    data class Listening(
        val port: Int,
        val isOnNetwork: Boolean = true,
        val question: ReceiveQuestion? = null,
        val transfer: ReceiveStatus? = null,
        val senderName: String? = null,
    ) : ReceiveUiState
}

internal val ReceiveUiState.isReceiving
    get() = this is ReceiveUiState.Listening && (transfer is ReceiveStatus.Receiving || transfer is ReceiveStatus.Waiting)

/** Asks whether to accept the [files] from the device with this name. */
data class ReceiveQuestion(val senderName: String, val files: List<FileOffer>)

sealed interface ReceiveStatus {
    data class Receiving(val progress: TransferProgress, val speed: TransferSpeed? = null) : ReceiveStatus
    data class Waiting(val fileName: String) : ReceiveStatus
    data class Finished(val files: List<ReceivedFile>) : ReceiveStatus
}
