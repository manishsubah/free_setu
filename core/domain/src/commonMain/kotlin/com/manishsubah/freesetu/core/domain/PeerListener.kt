package com.manishsubah.freesetu.core.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Waits for other devices to connect to this one. */
interface PeerListener {
    /**
     * Listens while the flow is collected.
     *
     * Only devices in [trustedKeys] can connect. Others are refused without asking the user. When a key leaves the
     * set, its connections close at once.
     *
     * Nothing is saved until [shouldAccept] returns true. It is asked about one transfer at a time, with all its
     * files, and is cancelled when the user takes too long, the sender leaves, or the device is no longer trusted.
     */
    fun listen(
        trustedKeys: StateFlow<Set<KeyFingerprint>>,
        shouldAccept: suspend (IncomingOffer) -> Boolean,
    ): Flow<ListenerEvent>

    /** Stops the transfer that this device is receiving, if there is one. Files that are already saved stay. */
    fun cancelReceiving()
}

/** The [sender] is one of the trusted keys, and has proved it. */
data class IncomingOffer(val sender: KeyFingerprint, val files: List<FileOffer>)

data class FileOffer(val name: SafeFileName, val size: Long)

sealed interface ListenerEvent {
    /** The user must first allow this app to use the local network. [Ready] follows as soon as that happens. */
    data object NotAllowed : ListenerEvent

    /** The [port] is open, even without a network. */
    data class Ready(val port: Int) : ListenerEvent

    /** Sent once after [Ready], and again when this device joins or leaves a network. */
    data class NetworkChanged(val isOnNetwork: Boolean) : ListenerEvent

    data class Receiving(val progress: TransferProgress, val resumedSender: KeyFingerprint? = null) : ListenerEvent

    /**
     * An accepted transfer is over, or the sender left before the user answered. Lists every file that was offered.
     */
    data class Finished(val files: List<ReceivedFile>, val awaitingResume: Boolean = false) : ListenerEvent
}

/** Without a [failure] the file was saved as [name]. An interrupted attempt may retain a private partial file. */
data class ReceivedFile(val name: String, val failure: ReceiveFailure? = null)

enum class ReceiveFailure {
    Interrupted,
    CancelledBySender,

    /** The user of this device stopped it. */
    CancelledByReceiver,
    Damaged,
    NotEnoughSpace,
    CannotSave,

    /** The sender could not read its own file. */
    Unreadable,
}
