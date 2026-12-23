package com.manishsubah.freesetu.core.network.transfer

import com.manishsubah.freesetu.core.domain.FileSender
import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.SendEvent
import com.manishsubah.freesetu.core.domain.SendOutcome
import com.manishsubah.freesetu.core.domain.SendProblem
import com.manishsubah.freesetu.core.network.tls.TlsPeerConnector
import com.manishsubah.freesetu.core.protocol.Side
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import java.io.IOException

class TlsFileSender(
    private val connector: TlsPeerConnector,
    private val ioDispatcher: CoroutineDispatcher,
) : FileSender {

    override fun send(address: PeerAddress, trustedPeer: KeyFingerprint, files: List<FileSource>): Flow<SendEvent> =
        channelFlow {
            val transfer = OutgoingTransfer(files, onEvent = { send(it) })
            val outcome = if (transfer.isEmpty) {
                SendOutcome.Done(transfer.results(SendProblem.Unreadable))
            } else {
                try {
                    connector.withPeer(address, trustedPeer, onProblem = { SendOutcome.NotConnected(it) }) { connection ->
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
}
