package com.manishsubah.freesetu.core.network.transfer

import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.IncomingFile
import com.manishsubah.freesetu.core.domain.ListenerEvent
import com.manishsubah.freesetu.core.domain.ReceiveFailure
import com.manishsubah.freesetu.core.domain.ReceivedFile
import com.manishsubah.freesetu.core.domain.TransferProgress
import com.manishsubah.freesetu.core.protocol.Answer
import com.manishsubah.freesetu.core.protocol.Cancel
import com.manishsubah.freesetu.core.protocol.Complete
import com.manishsubah.freesetu.core.protocol.Decision
import com.manishsubah.freesetu.core.protocol.FileEnd
import com.manishsubah.freesetu.core.protocol.FileResult
import com.manishsubah.freesetu.core.protocol.FileStart
import com.manishsubah.freesetu.core.protocol.FileUnreadable
import com.manishsubah.freesetu.core.protocol.Offer
import java.io.IOException

/** Receives the files of one accepted offer. A file that fails does not stop the others. */
internal class IncomingTransfer(
    private val offer: Offer,
    private val channel: TransferChannel,
    private val sink: FileSink,
    private val onEvent: suspend (ListenerEvent) -> Unit,
) {
    private val finished = mutableListOf<ReceivedFile>()
    private val throttle = ProgressThrottle()
    private var bytesBefore = 0L

    /** Returns what happened to every file of the offer, in the same order. */
    suspend fun receive(firstFile: IncomingFile): List<ReceivedFile> {
        val reasonForTheRest = try {
            channel.send(Answer(Decision.Accepted))
            receiveFiles(firstFile)
            ReceiveFailure.Interrupted
        } catch (_: CancelledBySenderException) {
            ReceiveFailure.Cancelled
        } catch (_: SinkException) {
            ReceiveFailure.CannotSave
        } catch (_: IOException) {
            ReceiveFailure.Interrupted
        }
        return finished + offer.files.drop(finished.size).map { ReceivedFile(it.name.value, reasonForTheRest) }
    }

    private suspend fun receiveFiles(firstFile: IncomingFile) {
        while (true) {
            when (val message = channel.receiveMessage()) {
                is FileStart -> {
                    val offered = offer.files[message.index]
                    val file = if (message.index == 0) firstFile else saving { sink.create(offered.name) }
                    finished += file.use { receiveFile(it, message.index) }
                    bytesBefore += offered.size
                }
                Complete -> return
                Cancel -> throw CancelledBySenderException()
                else -> throw IOException("Unexpected message")
            }
        }
    }

    private suspend fun receiveFile(file: IncomingFile, index: Int): ReceivedFile {
        val name = offer.files[index].name.value
        val hash = FileHash()
        var received = 0L
        report(index, received, isFirst = index == 0)
        while (true) {
            when (val incoming = channel.receive()) {
                is Incoming.Data -> {
                    hash.add(incoming.bytes, incoming.length)
                    saving { file.write(incoming.bytes, incoming.length) }
                    received += incoming.length
                    report(index, received)
                }
                is Incoming.Control -> when (val message = incoming.message) {
                    is FileEnd -> return finish(file, name, isIntact = message.sha256 == hash.finish())
                    FileUnreadable -> return ReceivedFile(name, ReceiveFailure.Unreadable)
                    Cancel -> throw CancelledBySenderException()
                    else -> throw IOException("Unexpected message")
                }
            }
        }
    }

    private fun finish(file: IncomingFile, name: String, isIntact: Boolean): ReceivedFile {
        val result = if (isIntact) {
            try {
                ReceivedFile(file.finish().value)
            } catch (_: IOException) {
                ReceivedFile(name, ReceiveFailure.CannotSave)
            }
        } else {
            ReceivedFile(name, ReceiveFailure.Damaged)
        }
        try {
            channel.send(FileResult(isSaved = result.failure == null))
        } catch (_: IOException) {
            // The sender left early. That does not change what happened to this file, and the next read will notice.
        }
        return result
    }

    private suspend fun report(index: Int, received: Long, isFirst: Boolean = false) {
        if (!isFirst && !throttle.isDue()) return
        val progress = TransferProgress(
            fileName = offer.files[index].name.value,
            fileNumber = index + 1,
            fileCount = offer.files.size,
            doneBytes = bytesBefore + received,
            totalBytes = offer.totalSize,
        )
        onEvent(ListenerEvent.Receiving(progress))
    }

    /** Tells a full disk apart from a lost connection: both throw an IOException. */
    private inline fun <T> saving(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw SinkException(e)
    }

    private class SinkException(cause: IOException) : Exception(cause)

    private class CancelledBySenderException : Exception()
}
