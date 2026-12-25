package com.manishsubah.freesetu.core.network.transfer

import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.FileSender
import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.SendEvent
import com.manishsubah.freesetu.core.domain.SendOutcome
import com.manishsubah.freesetu.core.domain.SendProblem
import com.manishsubah.freesetu.core.network.tls.IDLE_TIMEOUT
import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.network.tls.TlsPeerConnector
import com.manishsubah.freesetu.core.protocol.Side
import java.io.IOException
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn

class TlsFileSender(
    private val connector: TlsPeerConnector,
    private val ioDispatcher: CoroutineDispatcher,
    private val idleTimeout: Duration = IDLE_TIMEOUT,
) : FileSender {

    override fun send(addresses: List<PeerAddress>, trustedPeer: KeyFingerprint, files: List<FileSource>): Flow<SendEvent> =
        channelFlow {
            val transfer = OutgoingTransfer.prepare(files, idleTimeout, onEvent = { send(it) })
            val outcome = if (transfer.isEmpty) {
                SendOutcome.Done(transfer.results(SendProblem.Unreadable))
            } else {
                try {
                    sendToFirstMatch(addresses, trustedPeer) { connection ->
                        val channel = TransferChannel(connection, Side.Sender)
                        connection.beforeAbort = channel::cancel
                        transfer.sendOver(channel, connection)
                    }
                } catch (_: IOException) {
                    SendOutcome.Done(transfer.results(SendProblem.Interrupted))
                }
            }
            send(SendEvent.Finished(outcome))
        }.flowOn(ioDispatcher)

    /** Only the device with the key [trustedPeer] gets a connection. Whatever another one answers, the search goes on. */
    private suspend fun sendToFirstMatch(
        addresses: List<PeerAddress>,
        trustedPeer: KeyFingerprint,
        send: suspend (SecureConnection) -> SendOutcome,
    ): SendOutcome {
        val problems = mutableListOf<ConnectOutcome.Problem>()
        for (address in addresses) {
            val outcome = connector.withPeer(address, trustedPeer, onProblem = { problems += it; null }, block = send)
            if (outcome != null) return outcome
        }
        // An answer tells the user more than no answer.
        return SendOutcome.NotConnected(problems.find { it != ConnectOutcome.Unreachable } ?: ConnectOutcome.Unreachable)
    }
}
