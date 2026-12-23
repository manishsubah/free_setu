package com.manishsubah.freesetu.core.domain

import kotlinx.coroutines.flow.Flow

/** Waits for other devices to connect to this one. */
interface PeerListener {
    /**
     * Listens while the flow is collected.
     *
     * Only devices accepted by [isTrusted] can connect. Nothing is saved until [shouldAccept] returns true.
     * It is asked about one file at a time, and is cancelled when the user takes too long.
     */
    fun listen(
        isTrusted: (KeyFingerprint) -> Boolean,
        shouldAccept: suspend (FileOffer) -> Boolean,
    ): Flow<ListenerEvent>
}

data class FileOffer(val name: SafeFileName, val size: Long)

sealed interface ListenerEvent {
    data class Ready(val ownKey: KeyFingerprint, val addresses: List<PeerAddress>) : ListenerEvent

    /** A device was refused because its key is not trusted. The user may choose to trust it. */
    data class Refused(val key: KeyFingerprint) : ListenerEvent

    data class Connected(val peer: KeyFingerprint) : ListenerEvent

    data class Receiving(val progress: TransferProgress) : ListenerEvent
    data class Received(val fileName: String) : ListenerEvent

    /** An accepted file was not saved. Nothing is left of it. */
    data class ReceiveFailed(val fileName: String, val reason: ReceiveFailure) : ListenerEvent
}

enum class ReceiveFailure { Interrupted, Damaged, NotEnoughSpace, CannotSave }
