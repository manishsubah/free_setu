package com.manishsubah.freesetu.core.domain

import kotlinx.coroutines.flow.Flow

/** Sends files to a device whose key the user has already accepted. */
fun interface FileSender {
    /** Sends while the flow is collected, and ends with [SendEvent.Finished]. Stop collecting to cancel. */
    fun send(address: PeerAddress, trustedPeer: KeyFingerprint, file: FileSource): Flow<SendEvent>
}

data class TransferProgress(val fileName: String, val doneBytes: Long, val totalBytes: Long) {
    val fraction: Float get() = if (totalBytes == 0L) 1f else (doneBytes.toDouble() / totalBytes).toFloat()
}

sealed interface SendEvent {
    /** The user of the other device has not answered yet. */
    data class WaitingForAnswer(val fileName: String) : SendEvent
    data class Sending(val progress: TransferProgress) : SendEvent
    data class Finished(val outcome: SendOutcome) : SendEvent
}

sealed interface SendOutcome {
    /** The other device checked the SHA-256 and saved the file. */
    data class Sent(val fileName: String) : SendOutcome
    data class Refused(val reason: Refusal) : SendOutcome

    /** The chosen file could not be read, or changed while it was being sent. */
    data object FileUnreadable : SendOutcome

    /** The other device received everything, but the file was damaged or could not be saved. */
    data object NotSaved : SendOutcome
    data object Interrupted : SendOutcome
    data class NotConnected(val problem: ConnectOutcome.Problem) : SendOutcome
}

enum class Refusal { Declined, Busy, NotEnoughSpace }
