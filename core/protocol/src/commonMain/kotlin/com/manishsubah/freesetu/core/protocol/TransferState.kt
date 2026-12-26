package com.manishsubah.freesetu.core.protocol

enum class Side { Sender, Receiver }

/**
 * How many complete files may wait for their confirmation while the sender goes on. Waiting after every file would
 * cost a round trip each time. Without a limit, a sender could give the receiver endless work.
 */
const val MAX_UNCONFIRMED_FILES = 8

/**
 * How far a transfer has come. It decides which message may come next.
 *
 * Both devices apply the same rules to everything they send and receive, so they always agree.
 */
sealed interface TransferState {
    data object BeforeOffer : TransferState
    data class WaitingForAnswer(val offer: Offer) : TransferState
    data class BetweenFiles(
        val offer: Offer,
        val nextFile: Int,
        val unconfirmed: Int = 0,
        val offsets: List<Long?>? = null,
    ) : TransferState
    data class InFile(
        val offer: Offer,
        val file: Int,
        val doneBytes: Long,
        val unconfirmed: Int = 0,
        val offsets: List<Long?>? = null,
    ) : TransferState
    data object Ended : TransferState
}

/** Returns the next state, or throws a [ProtocolException] when [message] is not allowed now. */
fun TransferState.after(message: Message, from: Side): TransferState {
    if (message == Cancel) return if (canBeCancelledBy(from)) TransferState.Ended else outOfOrder()
    if (from != message.allowedSide) outOfOrder()
    if (message is FileResult) return afterConfirmation()
    return when (this) {
        TransferState.BeforeOffer -> if (message is Offer) TransferState.WaitingForAnswer(message) else outOfOrder()
        is TransferState.WaitingForAnswer -> when {
            message !is Answer -> outOfOrder()
            message.decision == Decision.Accepted -> offer.accept(message.offsets)
            else -> TransferState.Ended
        }
        is TransferState.BetweenFiles -> when {
            nextFile == offer.files.size ->
                if (message == Complete && unconfirmed == 0) TransferState.Ended else outOfOrder()
            message == FileStart(nextFile) && unconfirmed < MAX_UNCONFIRMED_FILES ->
                TransferState.InFile(offer, nextFile, offsets?.get(nextFile) ?: 0, unconfirmed, offsets)
            else -> outOfOrder()
        }
        is TransferState.InFile -> when {
            message == FileUnreadable -> next(unconfirmed)
            message is FileEnd && doneBytes == offer.files[file].size ->
                next(unconfirmed + 1)
            else -> outOfOrder()
        }
        TransferState.Ended -> outOfOrder()
    }
}

private fun Offer.accept(offsets: List<Long?>?): TransferState {
    if (resume != (offsets != null)) outOfOrder()
    if (offsets != null) {
        if (offsets.size != files.size) outOfOrder()
        offsets.forEachIndexed { index, bytes ->
            if (bytes != null && bytes !in 0..files[index].size) outOfOrder()
        }
    }
    return TransferState.BetweenFiles(this, offsets.nextPending(0), offsets = offsets)
}

private fun List<Long?>?.nextPending(start: Int): Int {
    var index = start
    if (this != null) while (index < size && this[index] == null) index++
    return index
}

private fun TransferState.InFile.next(waiting: Int) =
    TransferState.BetweenFiles(offer, offsets.nextPending(file + 1), waiting, offsets)

/** The same for [length] bytes of file data. A file can never become larger than the size the user accepted. */
fun TransferState.afterFileData(length: Int): TransferState {
    if (this !is TransferState.InFile || length <= 0 || length > offer.files[file].size - doneBytes) outOfOrder()
    return copy(doneBytes = doneBytes + length)
}

/** Confirmations come in the order of the files, also while a later file is on its way. */
private fun TransferState.afterConfirmation(): TransferState = when {
    this is TransferState.BetweenFiles && unconfirmed > 0 -> copy(unconfirmed = unconfirmed - 1)
    this is TransferState.InFile && unconfirmed > 0 -> copy(unconfirmed = unconfirmed - 1)
    else -> outOfOrder()
}

private fun TransferState.canBeCancelledBy(side: Side): Boolean = when (this) {
    TransferState.BeforeOffer, TransferState.Ended -> false
    // The receiver says no with an answer.
    is TransferState.WaitingForAnswer -> side == Side.Sender
    is TransferState.BetweenFiles, is TransferState.InFile -> true
}

/** Null when both sides may send it. */
private val Message.allowedSide: Side?
    get() = when (this) {
        is Offer, is FileStart, is FileEnd, FileUnreadable, Complete -> Side.Sender
        is Answer, is FileResult -> Side.Receiver
        Cancel -> null
    }

private fun outOfOrder(): Nothing = throw ProtocolException("This message is not allowed now")
