package com.manishsubah.freesetu.core.domain

import kotlinx.coroutines.flow.Flow

/** Waits for other devices to connect to this one. */
interface PeerListener {
    /**
     * Listens while the flow is collected.
     *
     * Only devices accepted by [isTrusted] can connect. Nothing is saved until [shouldAccept] returns true.
     * It is asked about one transfer at a time, with all its files, and is cancelled when the user takes too long.
     */
    fun listen(
        isTrusted: (KeyFingerprint) -> Boolean,
        shouldAccept: suspend (List<FileOffer>) -> Boolean,
    ): Flow<ListenerEvent>
}

data class FileOffer(val name: SafeFileName, val size: Long)

sealed interface ListenerEvent {
    /** [addresses] is empty without a network. The [port] is open anyway. */
    data class Ready(val ownKey: KeyFingerprint, val port: Int, val addresses: List<PeerAddress>) : ListenerEvent

    /** A device was refused because its key is not trusted. The user may choose to trust it. */
    data class Refused(val key: KeyFingerprint) : ListenerEvent

    data class Connected(val peer: KeyFingerprint) : ListenerEvent

    data class Receiving(val progress: TransferProgress) : ListenerEvent

    /** An accepted transfer is over. Lists every file that was offered. */
    data class Finished(val files: List<ReceivedFile>) : ListenerEvent
}

/** Without a [failure] the file was saved as [name]. Otherwise nothing is left of it. */
data class ReceivedFile(val name: String, val failure: ReceiveFailure? = null)

enum class ReceiveFailure {
    Interrupted,
    Cancelled,
    Damaged,
    NotEnoughSpace,
    CannotSave,

    /** The sender could not read its own file. */
    Unreadable,
}
