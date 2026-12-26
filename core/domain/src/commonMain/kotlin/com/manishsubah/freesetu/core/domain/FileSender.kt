package com.manishsubah.freesetu.core.domain

import kotlinx.coroutines.flow.Flow

const val MAX_FILES_PER_TRANSFER = 1000

/** Sends files to a device whose key the user has already accepted. */
fun interface FileSender {
    /**
     * Sends 1 to [MAX_FILES_PER_TRANSFER] files while the flow is collected, and ends with [SendEvent.Finished].
     * Stop collecting to cancel.
     *
     * Tries the [addresses] in this order until the device with the key [trustedPeer] answers.
     */
    fun send(addresses: List<PeerAddress>, trustedPeer: KeyFingerprint, files: List<FileSource>): Flow<SendEvent>
}

/** Resume is explicit. Selecting the same file again is still a new transfer. */
interface ResumableFileSender : FileSender {
    fun resume(
        addresses: List<PeerAddress>,
        trustedPeer: KeyFingerprint,
        transferId: String,
        files: List<FileSource>,
    ): Flow<SendEvent>
}

/** [doneBytes] and [totalBytes] count all files together. [fileNumber] starts at 1. */
data class TransferProgress(
    val fileName: String,
    val fileNumber: Int,
    val fileCount: Int,
    val doneBytes: Long,
    val totalBytes: Long,
) {
    val fraction: Float get() = if (totalBytes == 0L) 1f else (doneBytes.toDouble() / totalBytes).toFloat()
}

sealed interface SendEvent {
    /** The user of the other device has not answered yet. */
    data class WaitingForAnswer(val fileNames: List<String>) : SendEvent
    data class Reconnecting(val attempt: Int, val limit: Int, val repairing: Boolean) : SendEvent
    data class Sending(val progress: TransferProgress) : SendEvent
    data class Finished(val outcome: SendOutcome) : SendEvent
}

sealed interface SendOutcome {
    /** The transfer is over. Each file tells for itself whether it arrived. */
    data class Done(val files: List<SentFile>) : SendOutcome
    data class Refused(val reason: Refusal) : SendOutcome
    data class NotConnected(val problem: ConnectOutcome.Problem) : SendOutcome
}

/**
 * [name] is null when the file could not even be opened. Without a [problem], the other device has checked the
 * SHA-256 and saved the file.
 */
data class SentFile(val name: String?, val problem: SendProblem? = null)

enum class SendProblem {
    /** The file could not be read, or changed while it was being sent. */
    Unreadable,

    /** The other device received the file, but it was damaged or could not be saved. */
    NotSaved,

    /** The connection was lost first. */
    Interrupted,

    /** The user of the other device stopped the transfer first. */
    CancelledByReceiver,
}

enum class Refusal { Declined, Busy, NotEnoughSpace, CannotSave }
