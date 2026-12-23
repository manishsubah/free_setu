package com.manishsubah.freesetu.core.network.transfer

import com.manishsubah.freesetu.core.domain.FileSender
import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.OpenFile
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.Refusal
import com.manishsubah.freesetu.core.domain.SendEvent
import com.manishsubah.freesetu.core.domain.SendOutcome
import com.manishsubah.freesetu.core.domain.TransferProgress
import com.manishsubah.freesetu.core.network.tls.IDLE_TIMEOUT
import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.network.tls.TlsPeerConnector
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

/** Longer than the receiver waits for its user, so the sender hears the answer and does not give up first. */
private val ANSWER_TIMEOUT = DECISION_TIMEOUT + 15.seconds

class TlsFileSender(
    private val connector: TlsPeerConnector,
    private val ioDispatcher: CoroutineDispatcher,
) : FileSender {

    override fun send(address: PeerAddress, trustedPeer: KeyFingerprint, file: FileSource): Flow<SendEvent> =
        channelFlow {
            val outcome = try {
                reading { file.open() }.use { openFile ->
                    connector.withPeer(address, trustedPeer, onProblem = { SendOutcome.NotConnected(it) }) {
                        sendOver(it, openFile, onEvent = { event -> send(event) })
                    }
                }
            } catch (_: UnreadableFileException) {
                SendOutcome.FileUnreadable
            } catch (_: IOException) {
                SendOutcome.Interrupted
            }
            send(SendEvent.Finished(outcome))
        }.flowOn(ioDispatcher)

    private suspend fun sendOver(
        connection: SecureConnection,
        file: OpenFile,
        onEvent: suspend (SendEvent) -> Unit,
    ): SendOutcome {
        connection.output.writeOffer(file.name, file.size)
        onEvent(SendEvent.WaitingForAnswer(file.name))
        connection.setIdleTimeout(ANSWER_TIMEOUT)
        when (connection.input.readAnswer()) {
            Answer.Accepted -> Unit
            Answer.Declined -> return SendOutcome.Refused(Refusal.Declined)
            Answer.Busy -> return SendOutcome.Refused(Refusal.Busy)
            Answer.NotEnoughSpace -> return SendOutcome.Refused(Refusal.NotEnoughSpace)
            Answer.CannotSave -> return SendOutcome.NotSaved
        }
        connection.setIdleTimeout(IDLE_TIMEOUT)

        connection.output.write(copy(file, connection, onEvent))
        return when (connection.input.readResult()) {
            TransferResult.Saved -> SendOutcome.Sent(file.name)
            TransferResult.NotSaved -> SendOutcome.NotSaved
        }
    }

    /** Returns the SHA-256 of everything it sent. */
    private suspend fun copy(
        file: OpenFile,
        connection: SecureConnection,
        onEvent: suspend (SendEvent) -> Unit,
    ): ByteArray {
        val hash = newFileHash()
        val buffer = ByteArray(CHUNK_SIZE)
        val throttle = ProgressThrottle()
        var sent = 0L
        onEvent(SendEvent.Sending(TransferProgress(file.name, 0, file.size)))
        while (true) {
            val count = reading { file.read(buffer) }
            if (count == -1) break
            sent += count
            if (sent > file.size) throw UnreadableFileException("The file grew while it was being sent")
            hash.update(buffer, 0, count)
            connection.output.write(buffer, 0, count)
            if (throttle.isDue()) onEvent(SendEvent.Sending(TransferProgress(file.name, sent, file.size)))
        }
        if (sent < file.size) throw UnreadableFileException("The file became shorter while it was being sent")
        return hash.digest()
    }

    /** Tells an unreadable file apart from a lost connection: both throw an IOException. */
    private inline fun <T> reading(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw UnreadableFileException("The file could not be read", e)
    }

    private class UnreadableFileException(message: String, cause: Exception? = null) : Exception(message, cause)
}
