package com.manishsubah.freesetu.core.protocol

enum class Side { Sender, Receiver }

/**
 * How far a transfer has come. It decides which message may come next.
 *
 * Both devices apply the same rules to everything they send and receive, so they always agree.
 */
sealed interface TransferState {
    data object BeforeOffer : TransferState
    data class WaitingForAnswer(val offer: Offer) : TransferState
    data class BetweenFiles(val offer: Offer, val nextFile: Int) : TransferState
    data class InFile(val offer: Offer, val file: Int, val doneBytes: Long) : TransferState
    data class WaitingForResult(val offer: Offer, val file: Int) : TransferState
    data object Ended : TransferState
}

/** Returns the next state, or throws a [ProtocolException] when [message] is not allowed now. */
fun TransferState.after(message: Message, from: Side): TransferState {
    if (from != message.allowedSide) outOfOrder()
    if (message == Cancel) return if (isRunning) TransferState.Ended else outOfOrder()
    return when (this) {
        TransferState.BeforeOffer -> if (message is Offer) TransferState.WaitingForAnswer(message) else outOfOrder()
        is TransferState.WaitingForAnswer -> when {
            message !is Answer -> outOfOrder()
            message.decision == Decision.Accepted -> TransferState.BetweenFiles(offer, nextFile = 0)
            else -> TransferState.Ended
        }
        is TransferState.BetweenFiles -> when {
            nextFile == offer.files.size -> if (message == Complete) TransferState.Ended else outOfOrder()
            message == FileStart(nextFile) -> TransferState.InFile(offer, nextFile, doneBytes = 0)
            else -> outOfOrder()
        }
        is TransferState.InFile -> when {
            message == FileUnreadable -> TransferState.BetweenFiles(offer, file + 1)
            message is FileEnd && doneBytes == offer.files[file].size -> TransferState.WaitingForResult(offer, file)
            else -> outOfOrder()
        }
        is TransferState.WaitingForResult ->
            if (message is FileResult) TransferState.BetweenFiles(offer, file + 1) else outOfOrder()
        TransferState.Ended -> outOfOrder()
    }
}

/** The same for [length] bytes of file data. A file can never become larger than the size the user accepted. */
fun TransferState.afterFileData(length: Int): TransferState {
    if (this !is TransferState.InFile || length > offer.files[file].size - doneBytes) outOfOrder()
    return copy(doneBytes = doneBytes + length)
}

private val TransferState.isRunning: Boolean
    get() = this != TransferState.BeforeOffer && this != TransferState.Ended

/** Only the sender can cancel for now. */
private val Message.allowedSide: Side
    get() = when (this) {
        is Offer, is FileStart, is FileEnd, FileUnreadable, Complete, Cancel -> Side.Sender
        is Answer, is FileResult -> Side.Receiver
    }

private fun outOfOrder(): Nothing = throw ProtocolException("This message is not allowed now")
