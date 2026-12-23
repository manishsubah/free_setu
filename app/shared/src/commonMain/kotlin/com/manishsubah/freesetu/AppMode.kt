package com.manishsubah.freesetu

import com.manishsubah.freesetu.core.domain.FileSender
import com.manishsubah.freesetu.core.domain.PeerConnector
import com.manishsubah.freesetu.core.domain.PeerListener

/** What this device does in Phase 1: phones send, laptops receive. */
sealed interface AppMode {
    class Connect(
        val connector: PeerConnector,
        val sender: FileSender,
        val filePicker: FilePicker,
    ) : AppMode

    class Receive(val listener: PeerListener) : AppMode
    data object Unsupported : AppMode
}
