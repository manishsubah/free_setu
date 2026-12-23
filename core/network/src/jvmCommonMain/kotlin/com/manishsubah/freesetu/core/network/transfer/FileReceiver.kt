package com.manishsubah.freesetu.core.network.transfer

import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.IncomingFile
import com.manishsubah.freesetu.core.domain.ListenerEvent
import com.manishsubah.freesetu.core.domain.ReceiveFailure
import com.manishsubah.freesetu.core.domain.TransferProgress
import com.manishsubah.freesetu.core.network.tls.SecureConnection
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import java.io.EOFException
import java.io.IOException
import java.security.MessageDigest
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

internal val DECISION_TIMEOUT = 2.minutes

/** Receives one file at a time. Writes nothing to [sink] before the user accepts. */
internal class FileReceiver(
    private val sink: FileSink,
    private val shouldAccept: suspend (FileOffer) -> Boolean,
    private val onEvent: suspend (ListenerEvent) -> Unit,
    private val decisionTimeout: Duration = DECISION_TIMEOUT,
) {
    private val oneAtATime = Mutex()

    suspend fun receiveFrom(connection: SecureConnection) {
        val offer = connection.input.readOffer() ?: return
        if (!oneAtATime.tryLock()) return connection.output.writeAnswer(Answer.Busy)
        try {
            val isAccepted = withTimeoutOrNull(decisionTimeout) { shouldAccept(offer) } ?: false
            if (isAccepted) receive(offer, connection) else connection.output.writeAnswer(Answer.Declined)
        } finally {
            oneAtATime.unlock()
        }
    }

    private suspend fun receive(offer: FileOffer, connection: SecureConnection) {
        val file = try {
            if (!sink.hasSpaceFor(offer.size)) {
                return refuse(offer, connection, ReceiveFailure.NotEnoughSpace, Answer.NotEnoughSpace)
            }
            sink.create(offer.name)
        } catch (_: IOException) {
            return refuse(offer, connection, ReceiveFailure.CannotSave, Answer.CannotSave)
        }
        val failure = try {
            file.use {
                connection.output.writeAnswer(Answer.Accepted)
                receiveInto(it, offer, connection)
            }
        } catch (_: SinkException) {
            ReceiveFailure.CannotSave
        } catch (_: IOException) {
            ReceiveFailure.Interrupted
        }
        failure?.let { onEvent(ListenerEvent.ReceiveFailed(offer.name.value, it)) }
    }

    private suspend fun refuse(offer: FileOffer, connection: SecureConnection, reason: ReceiveFailure, answer: Answer) {
        onEvent(ListenerEvent.ReceiveFailed(offer.name.value, reason))
        connection.output.writeAnswer(answer)
    }

    /** Returns null when the file was saved. */
    private suspend fun receiveInto(
        file: IncomingFile,
        offer: FileOffer,
        connection: SecureConnection,
    ): ReceiveFailure? {
        val actualHash = copy(offer, file, connection)
        val failure = if (MessageDigest.isEqual(connection.input.readHash(), actualHash)) {
            save(file)
        } else {
            ReceiveFailure.Damaged
        }
        try {
            connection.output.writeResult(if (failure == null) TransferResult.Saved else TransferResult.NotSaved)
        } catch (_: IOException) {
            // The sender left early. That does not change what happened to the file.
        }
        return failure
    }

    private suspend fun save(file: IncomingFile): ReceiveFailure? {
        val savedName = try {
            file.finish()
        } catch (_: IOException) {
            return ReceiveFailure.CannotSave
        }
        onEvent(ListenerEvent.Received(savedName.value))
        return null
    }

    private suspend fun copy(offer: FileOffer, file: IncomingFile, connection: SecureConnection): ByteArray {
        val hash = newFileHash()
        val buffer = ByteArray(CHUNK_SIZE)
        val throttle = ProgressThrottle()
        var received = 0L
        onEvent(ListenerEvent.Receiving(TransferProgress(offer.name.value, 0, offer.size)))
        while (received < offer.size) {
            val count = connection.input.read(buffer, 0, minOf(buffer.size.toLong(), offer.size - received).toInt())
            if (count == -1) throw EOFException()
            hash.update(buffer, 0, count)
            try {
                file.write(buffer, count)
            } catch (e: IOException) {
                throw SinkException(e)
            }
            received += count
            if (throttle.isDue()) {
                onEvent(ListenerEvent.Receiving(TransferProgress(offer.name.value, received, offer.size)))
            }
        }
        return hash.digest()
    }

    /** Tells a full disk apart from a lost connection: both throw an IOException. */
    private class SinkException(cause: IOException) : Exception(cause)
}
