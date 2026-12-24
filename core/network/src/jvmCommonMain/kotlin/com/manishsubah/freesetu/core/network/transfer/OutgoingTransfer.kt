package com.manishsubah.freesetu.core.network.transfer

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
import com.manishsubah.freesetu.core.network.tls.IDLE_TIMEOUT
import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.protocol.Answer
import com.manishsubah.freesetu.core.protocol.Complete
import com.manishsubah.freesetu.core.protocol.Decision
import com.manishsubah.freesetu.core.protocol.FileEnd
import com.manishsubah.freesetu.core.protocol.FileResult
import com.manishsubah.freesetu.core.protocol.FileStart
import com.manishsubah.freesetu.core.protocol.FileUnreadable
import com.manishsubah.freesetu.core.protocol.Offer
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Longer than the receiver waits for its user, so the sender hears the answer and does not give up first. */
private val ANSWER_TIMEOUT = DECISION_TIMEOUT + 15.seconds

/** On Android, opening a file mostly means waiting for another app. */
private const val FILES_OPENED_AT_ONCE = 8

/** Sends one group of files. A file that cannot be read is left out, and does not stop the others. */
internal class OutgoingTransfer private constructor(
    private val items: List<Item>,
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

    val isEmpty: Boolean get() = readable.isEmpty()

    /** What happened to each file. The ones that did not get their turn have the problem [unfinished]. */
    fun results(unfinished: SendProblem): List<SentFile> =
        items.map { SentFile(it.name, if (it.isDone) it.problem else unfinished) }

    suspend fun sendOver(channel: TransferChannel, connection: SecureConnection): SendOutcome {
        channel.send(Offer(readable.map { FileOffer(SafeFileName.from(it.name.orEmpty()), it.size ?: 0) }))
        onEvent(SendEvent.WaitingForAnswer(readable.map { it.name.orEmpty() }))
        connection.setIdleTimeout(ANSWER_TIMEOUT)
        val answer = channel.receiveMessage() as? Answer ?: throw IOException("Expected an answer")
        answer.decision.toRefusal()?.let { return SendOutcome.Refused(it) }
        connection.setIdleTimeout(IDLE_TIMEOUT)

        var bytesBefore = 0L
        readable.forEachIndexed { index, item ->
            channel.send(FileStart(index))
            item.finish(sendFile(channel, item, index, bytesBefore))
            bytesBefore += item.size ?: 0
        }
        channel.send(Complete)
        return SendOutcome.Done(results(SendProblem.Interrupted))
    }

    /** Returns null when the other device saved the file. */
    private suspend fun sendFile(channel: TransferChannel, item: Item, index: Int, bytesBefore: Long): SendProblem? {
        val hash = try {
            reading { item.source.open() }.use { copy(channel, it, item, index, bytesBefore) }
        } catch (_: UnreadableFileException) {
            channel.send(FileUnreadable)
            return SendProblem.Unreadable
        }
        channel.send(FileEnd(hash))
        val result = channel.receiveMessage() as? FileResult ?: throw IOException("Expected a result")
        return if (result.isSaved) null else SendProblem.NotSaved
    }

    /** Returns the SHA-256 of everything it sent, which is exactly the size that was offered. */
    private suspend fun copy(
        channel: TransferChannel,
        file: OpenFile,
        item: Item,
        index: Int,
        bytesBefore: Long,
    ): String {
        val size = item.size ?: 0
        val hash = FileHash()
        var sent = 0L
        report(item, index, bytesBefore, isFirst = index == 0)
        while (true) {
            val count = reading { file.read(buffer) }
            if (count == -1) break
            if (count > size - sent) throw UnreadableFileException("The file grew after it was offered")
            if (count == 0) continue
            sent += count
            hash.add(buffer, count)
            channel.sendData(buffer, count)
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
        suspend fun prepare(files: List<FileSource>, onEvent: suspend (SendEvent) -> Unit): OutgoingTransfer {
            val limit = Semaphore(FILES_OPENED_AT_ONCE)
            val items = coroutineScope {
                files.map { async { limit.withPermit { inspect(it) } } }.awaitAll()
            }
            return OutgoingTransfer(items, onEvent)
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
