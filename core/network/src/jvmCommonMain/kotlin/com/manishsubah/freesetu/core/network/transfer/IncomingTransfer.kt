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
import com.manishsubah.freesetu.core.protocol.Message
import com.manishsubah.freesetu.core.protocol.Offer
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** On Android, creating a file takes some milliseconds. This many are ready before their data arrives. */
private const val FILES_CREATED_AHEAD = 4

/** Receives the files of one accepted offer. A file that fails does not stop the others. */
internal class IncomingTransfer(
    private val offer: Offer,
    private val channel: TransferChannel,
    private val sink: FileSink,
    private val onEvent: suspend (ListenerEvent) -> Unit,
) {
    private val files = mutableListOf<SavingFile>()
    private val complete = Channel<SavingFile>(Channel.UNLIMITED)
    private val throttle = ProgressThrottle()
    private var bytesBefore = 0L

    /** Whether [cancel] was called. */
    @Volatile var isCancelled = false
        private set

    /** Tells the sender to stop. After that, [receive] accepts no more data. */
    fun cancel() {
        isCancelled = true
        channel.cancel()
    }

    /**
     * Returns what happened to every file of the offer, in the same order. The first message comes from
     * [awaitFirstMessage], because somebody has already started to read it.
     */
    suspend fun receive(firstFile: IncomingFile, awaitFirstMessage: suspend () -> Message): List<ReceivedFile> = coroutineScope {
        launch { confirmFiles() }
        val reasonForTheRest = try {
            channel.send(Answer(Decision.Accepted))
            prepareFiles(firstFile, untilIndex = FILES_CREATED_AHEAD)
            receiveFiles(firstFile, awaitFirstMessage())
            ReceiveFailure.Interrupted
        } catch (_: CancelledBySenderException) {
            ReceiveFailure.CancelledBySender
        } catch (_: SinkException) {
            ReceiveFailure.CannotSave
        } catch (_: IOException) {
            if (isCancelled) ReceiveFailure.CancelledByReceiver else ReceiveFailure.Interrupted
        }
        complete.close()
        // Complete files have already ended, so this only stops the others.
        files.forEach { it.end(reasonForTheRest) }
        files.map { it.awaitResult() } +
            offer.files.drop(files.size).map { ReceivedFile(it.name.value, reasonForTheRest) }
    }

    private fun CoroutineScope.prepareFiles(firstFile: IncomingFile, untilIndex: Int) {
        for (index in files.size..untilIndex.coerceAtMost(offer.files.lastIndex)) {
            val name = offer.files[index].name
            files += SavingFile(this, name.value) { if (index == 0) firstFile else sink.create(name) }
        }
    }

    /** Runs next to [receiveFiles], so a file that is slow to save does not hold up the next ones. */
    private suspend fun confirmFiles() {
        for (file in complete) {
            val result = file.awaitResult()
            try {
                channel.send(FileResult(isSaved = result.failure == null))
            } catch (_: IOException) {
                // The transfer is over. That does not change what happened to this file, and the next read will notice.
            }
        }
    }

    private suspend fun CoroutineScope.receiveFiles(firstFile: IncomingFile, firstMessage: Message) {
        var message = firstMessage
        while (true) {
            when (message) {
                is FileStart -> {
                    prepareFiles(firstFile, untilIndex = message.index + FILES_CREATED_AHEAD)
                    receiveFile(message.index)
                    bytesBefore += offer.files[message.index].size
                }
                Complete -> return
                Cancel -> throw CancelledBySenderException()
                else -> throw IOException("Unexpected message")
            }
            message = channel.receiveMessage()
        }
    }

    private suspend fun receiveFile(index: Int) {
        val file = saving { files[index].awaitOpened() }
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
                    is FileEnd -> {
                        files[index].end(if (message.sha256 == hash.finish()) null else ReceiveFailure.Damaged)
                        complete.send(files[index])
                        return
                    }
                    FileUnreadable -> return files[index].end(ReceiveFailure.Unreadable)
                    Cancel -> throw CancelledBySenderException()
                    else -> throw IOException("Unexpected message")
                }
            }
        }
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
