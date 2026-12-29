@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)

package com.manishsubah.freesetu.core.network.transfer

import kotlin.concurrent.Volatile
import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.domain.OpenFile
import com.manishsubah.freesetu.core.domain.Refusal
import com.manishsubah.freesetu.core.domain.SafeFileName
import com.manishsubah.freesetu.core.domain.SendEvent
import com.manishsubah.freesetu.core.domain.SendOutcome
import com.manishsubah.freesetu.core.domain.SendProblem
import com.manishsubah.freesetu.core.domain.SentFile
import com.manishsubah.freesetu.core.domain.TransferProgress
import com.manishsubah.freesetu.core.domain.UnfinishedTransfers
import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.protocol.Answer
import com.manishsubah.freesetu.core.protocol.Cancel
import com.manishsubah.freesetu.core.protocol.Complete
import com.manishsubah.freesetu.core.protocol.Decision
import com.manishsubah.freesetu.core.protocol.FileEnd
import com.manishsubah.freesetu.core.protocol.FileResult
import com.manishsubah.freesetu.core.protocol.FileStart
import com.manishsubah.freesetu.core.protocol.FileUnreadable
import com.manishsubah.freesetu.core.protocol.MAX_UNCONFIRMED_FILES
import com.manishsubah.freesetu.core.protocol.Offer
import com.manishsubah.freesetu.core.domain.FileIOException as IOException
import kotlin.uuid.Uuid
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/** Longer than the receiver waits for its user, so the sender hears the answer and does not give up first. */
private val ANSWER_TIMEOUT = DECISION_TIMEOUT + 15.seconds

/** On Android, opening a file mostly means waiting for another app. */
private const val FILES_OPENED_AT_ONCE = 8

/** Sends one group of files. A file that cannot be read is left out, and does not stop the others. */
internal class OutgoingTransfer private constructor(
    private val items: List<Item>,
    private val idleTimeout: Duration,
    private val onEvent: suspend (SendEvent) -> Unit,
) {
    private class Item(val source: FileSource, val name: String?, val size: Long?) {
        var isDone = false
        var problem: SendProblem? = null

        fun finish(problem: SendProblem?) {
            isDone = true
            this.problem = problem
        }
    }

    private val readable = items.filter { it.size != null }
    private val totalBytes = readable.sumOf { it.size ?: 0 }
    private val buffer = ByteArray(CHUNK_SIZE)
    private val throttle = ProgressThrottle()
    private var checkpoint: Checkpoint? = null
    private val unconfirmed = ArrayDeque<Int>()
    private val confirmations = Channel<FileResult>(Channel.BUFFERED)
    @Volatile private var isCancelledByReceiver = false

    var acceptedId: String? = null
        private set
    var retryFromZero = false
        private set
    private val resized = mutableSetOf<Int>()
    val resizedIndices: List<Int> get() = resized.toList()
    val offeredIndices: List<Int> get() = items.indices.filter { items[it].size != null }

    val isEmpty: Boolean get() = readable.isEmpty()

    /** What happened to each file. The ones that did not get their turn have the problem [unfinished]. */
    fun results(unfinished: SendProblem): List<SentFile> =
        items.map { SentFile(it.name, if (it.isDone) it.problem else unfinished) }

    suspend fun sendOver(
        channel: TransferChannel,
        connection: SecureConnection,
        transfers: UnfinishedTransfers?,
        resumeId: String?,
    ): SendOutcome {
        val files = readable.map { FileOffer(SafeFileName.from(it.name.orEmpty()), it.size ?: 0) }
        val sources = readable.map { it.source.reference() }
        val saved = resumeId?.let { transfers?.lookup(connection.peer, it, incoming = false) }
        val offer = if (resumeId == null) {
            Offer(files, Uuid.random().toString())
        } else {
            if (saved == null || items.size != readable.size || saved.files.size != files.size ||
                saved.files.map { it.source } != sources ||
                files.indices.any { saved.files[it].offer.name != files[it].name }
            ) return SendOutcome.Refused(Refusal.Declined)
            // Consent covers only the old sizes. Changed entries need a separate, fresh offer.
            Offer(saved.files.map { it.offer }, resumeId, resume = true)
        }
        channel.send(offer)
        if (resumeId == null) onEvent(SendEvent.WaitingForAnswer(readable.map { it.name.orEmpty() }))
        connection.setIdleTimeout(ANSWER_TIMEOUT)
        val answer = channel.receiveMessage() as? Answer ?: throw IOException("Expected an answer")
        answer.decision.toRefusal()?.let { return SendOutcome.Refused(it) }

        checkpoint = if (resumeId == null) transfers.begin(offer.transferId, connection.peer, files, sources)
        else transfers?.let { Checkpoint(it, resumeId) }
        if (checkpoint != null) acceptedId = offer.transferId
        val offsets = answer.offsets
        if (offsets != null) {
            // Reconcile lost acknowledgements without rewriting already confirmed files.
            saved?.files?.forEachIndexed { index, entry ->
                if (offsets[index] == null && !entry.completed) checkpoint?.completed(index)
            }
            files.indices.filterTo(resized) { offsets[it] != null && files[it].size != offer.files[it].size }
        }
        return try {
            sendFiles(channel, connection, offsets)
            // Protocol 4 reports a failed save with a single bit. Only a receiver retaining the
            // accepted batch after a bad prefix will allow the repair attempt.
            retryFromZero = offsets != null && readable.indices.any {
                (offsets[it] ?: 0) > 0 && readable[it].problem == SendProblem.NotSaved
            }
            if (!retryFromZero) checkpoint?.discard()
            SendOutcome.Done(results(SendProblem.Interrupted))
        } catch (e: CancellationException) {
            checkpoint?.discard()
            throw e
        } catch (e: IOException) {
            if (!isCancelledByReceiver) throw e
            checkpoint?.discard()
            SendOutcome.Done(results(SendProblem.CancelledByReceiver))
        }
    }

    private suspend fun sendFiles(
        channel: TransferChannel,
        connection: SecureConnection,
        offsets: List<Long?>?,
    ) = coroutineScope {
        // The receiver is silent during a long file. Only a missing confirmation has a time limit.
        connection.setIdleTimeout(Duration.ZERO)
        launch { listen(channel, connection) }
        try {
            var bytesBefore = 0L
            val files = ArrayDeque<OpeningFile>()
            readable.forEachIndexed { index, item ->
                if (offsets != null && offsets[index] == null) {
                    item.finish(null)
                    bytesBefore += item.size ?: 0
                    return@forEachIndexed
                }
                if (index in resized) {
                    if (unconfirmed.size == MAX_UNCONFIRMED_FILES) awaitConfirmation()
                    channel.send(FileStart(index))
                    channel.send(FileUnreadable)
                    item.finish(SendProblem.Unreadable)
                    bytesBefore += item.size ?: 0
                    return@forEachIndexed
                }
                while (files.size < (if (offsets == null) FILES_OPENED_AT_ONCE else 1) && index + files.size < readable.size) {
                    files += OpeningFile(this, readable[index + files.size].source)
                }
                if (unconfirmed.size == MAX_UNCONFIRMED_FILES) awaitConfirmation()
                channel.send(FileStart(index))
                sendFile(channel, files.removeFirst(), item, index, bytesBefore, offsets?.get(index) ?: 0)
                bytesBefore += item.size ?: 0
            }
            while (unconfirmed.isNotEmpty()) awaitConfirmation()
            channel.send(Complete)
        } finally {
            // Only this ends the listening.
            connection.abort()
            // They arrived before the end, so the user should hear about them.
            while (true) onConfirmation(confirmations.tryReceive().getOrNull() ?: break)
        }
    }

    private suspend fun awaitConfirmation() {
        val result = withTimeoutOrNull(idleTimeout) { confirmations.receive() } ?: throw IOException("No confirmation")
        onConfirmation(result)
    }

    /** They come in the order of the files. */
    private suspend fun onConfirmation(result: FileResult) {
        val index = unconfirmed.removeFirst()
        readable[index].finish(if (result.isSaved) null else SendProblem.NotSaved)
        if (result.isSaved) checkpoint?.completed(index)
    }

    /** Listens while the files are sent, because the receiver can cancel at any moment. */
    private suspend fun listen(channel: TransferChannel, connection: SecureConnection) {
        try {
            while (true) {
                when (val message = channel.receiveMessage()) {
                    is FileResult -> confirmations.send(message)
                    Cancel -> {
                        isCancelledByReceiver = true
                        throw IOException("Cancelled by the receiver")
                    }
                    else -> throw IOException("Unexpected message")
                }
            }
        } catch (e: IOException) {
            confirmations.close(e)
            // Wakes a thread that is stuck writing.
            connection.abort()
        }
    }

    private suspend fun sendFile(
        channel: TransferChannel,
        file: OpeningFile,
        item: Item,
        index: Int,
        bytesBefore: Long,
        offset: Long,
    ) {
        val hash = try {
            copy(channel, reading { file.awaitOpened() }, item, index, bytesBefore, offset)
        } catch (_: UnreadableFileException) {
            channel.send(FileUnreadable)
            return item.finish(SendProblem.Unreadable)
        } finally {
            file.close()
        }
        unconfirmed += index
        channel.send(FileEnd(hash))
    }

    /** Returns the SHA-256 of everything it sent, which is exactly the size that was offered. */
    private suspend fun copy(
        channel: TransferChannel,
        file: OpenFile,
        item: Item,
        index: Int,
        bytesBefore: Long,
        offset: Long,
    ): String {
        val size = item.size ?: 0
        val hash = FileHash()
        var sent = 0L
        report(item, index, bytesBefore + offset, isFirst = index == 0)
        while (true) {
            val count = reading { file.read(buffer) }
            if (count == -1) break
            if (count > size - sent) throw UnreadableFileException("The file grew after it was offered")
            if (count == 0) continue
            sent += count
            hash.add(buffer, count)
            // Hash the whole source, sending only the suffix, even for a non-seekable URI.
            if (sent <= offset) continue
            val length = minOf(count.toLong(), sent - offset).toInt()
            if (length != count) buffer.copyInto(buffer, startIndex = count - length, endIndex = count)
            channel.sendData(buffer, length)
            report(item, index, bytesBefore + sent)
        }
        if (sent < size) throw UnreadableFileException("The file became shorter after it was offered")
        return hash.finish()
    }

    private suspend fun report(item: Item, index: Int, doneBytes: Long, isFirst: Boolean = false) {
        if (!isFirst && !throttle.isDue()) return
        val progress = TransferProgress(item.name.orEmpty(), index + 1, readable.size, doneBytes, totalBytes)
        onEvent(SendEvent.Sending(progress))
    }

    private fun Decision.toRefusal(): Refusal? = when (this) {
        Decision.Accepted -> null
        Decision.Declined -> Refusal.Declined
        Decision.Busy -> Refusal.Busy
        Decision.NotEnoughSpace -> Refusal.NotEnoughSpace
        Decision.CannotSave -> Refusal.CannotSave
    }

    /** Tells an unreadable file apart from a lost connection: both throw an IOException. */
    private inline fun <T> reading(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw UnreadableFileException("The file could not be read", e)
    }

    private class UnreadableFileException(message: String, cause: Exception? = null) : Exception(message, cause)

    companion object {
        /** Opens every file for a moment, because the offer needs all names and sizes. */
        suspend fun prepare(
            files: List<FileSource>,
            idleTimeout: Duration,
            onEvent: suspend (SendEvent) -> Unit,
        ): OutgoingTransfer {
            val limit = Semaphore(FILES_OPENED_AT_ONCE)
            val items = coroutineScope {
                files.map { async { limit.withPermit { inspect(it) } } }.awaitAll()
            }
            return OutgoingTransfer(items, idleTimeout, onEvent)
        }

        private fun inspect(source: FileSource): Item = try {
            source.open().use { file ->
                if (file.size < 0) unreadable(source, file.name) else Item(source, file.name, file.size)
            }
        } catch (_: IOException) {
            unreadable(source, name = null)
        }

        private fun unreadable(source: FileSource, name: String?) =
            Item(source, name, size = null).apply { finish(SendProblem.Unreadable) }
    }
}
