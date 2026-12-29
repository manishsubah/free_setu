package com.manishsubah.freesetu.core.network.transfer

import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.Refusal
import com.manishsubah.freesetu.core.domain.ResumableFileSender
import com.manishsubah.freesetu.core.domain.SendEvent
import com.manishsubah.freesetu.core.domain.SendOutcome
import com.manishsubah.freesetu.core.domain.SendProblem
import com.manishsubah.freesetu.core.domain.SentFile
import com.manishsubah.freesetu.core.domain.UnfinishedTransfers
import com.manishsubah.freesetu.core.network.tls.IDLE_TIMEOUT
import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.network.tls.TlsPeerConnector
import com.manishsubah.freesetu.core.protocol.Side
import com.manishsubah.freesetu.core.domain.FileIOException as IOException
import kotlin.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn

private val RECONNECT_DELAYS_MS = listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L)

class TlsFileSender(
    private val connector: TlsPeerConnector,
    private val ioDispatcher: CoroutineDispatcher,
    private val idleTimeout: Duration = IDLE_TIMEOUT,
    private val transfers: UnfinishedTransfers? = null,
) : ResumableFileSender {
    override fun resume(
        addresses: List<PeerAddress>,
        trustedPeer: KeyFingerprint,
        transferId: String,
        files: List<FileSource>,
    ) = transmit(addresses, trustedPeer, files, transferId)

    override fun send(addresses: List<PeerAddress>, trustedPeer: KeyFingerprint, files: List<FileSource>): Flow<SendEvent> =
        transmit(addresses, trustedPeer, files, null)

    private fun transmit(
        addresses: List<PeerAddress>,
        trustedPeer: KeyFingerprint,
        files: List<FileSource>,
        resumeId: String?,
    ): Flow<SendEvent> =
        channelFlow {
            val outcome = sendBatch(addresses, trustedPeer, files, resumeId) { send(it) }
            send(SendEvent.Finished(outcome))
        }.flowOn(ioDispatcher)

    /** A new socket needs fresh streams, a fresh protocol state and the same accepted transfer ID. */
    private suspend fun sendBatch(
        addresses: List<PeerAddress>,
        peer: KeyFingerprint,
        files: List<FileSource>,
        resumeId: String?,
        onEvent: suspend (SendEvent) -> Unit,
    ): SendOutcome {
        var id = resumeId
        var indices = files.indices.toList()
        val results = MutableList(files.size) { SentFile(null, SendProblem.Interrupted) }
        var retries = 0
        var replacement = false
        var repairing = false
        var accepted: String? = null
        try {
            while (true) {
                val transfer = OutgoingTransfer.prepare(indices.map(files::get), idleTimeout, onEvent)
                if (transfer.isEmpty) {
                    transfer.results(SendProblem.Unreadable).forEachIndexed { i, file -> results[indices[i]] = file }
                    break
                }
                val outcome = try {
                    sendToFirstMatch(addresses, peer) { connection ->
                        val channel = TransferChannel(connection, Side.Sender)
                        connection.beforeAbort = channel::cancel
                        transfer.sendOver(channel, connection, transfers, id)
                    }
                } catch (_: IOException) {
                    null
                }
                if (outcome is SendOutcome.Done || transfer.acceptedId != null || id == null && outcome == null) {
                    val attempt = (outcome as? SendOutcome.Done)?.files ?: transfer.results(SendProblem.Interrupted)
                    attempt.forEachIndexed { i, file -> results[indices[i]] = file }
                }

                if (outcome is SendOutcome.Done && !transfer.retryFromZero) {
                    val changed = transfer.resizedIndices
                    if (changed.isEmpty() || outcome.files.any { it.problem == SendProblem.CancelledByReceiver }) break
                    // Never send a different size under the old acceptance. Re-offer only changed files.
                    indices = changed.map(indices::get)
                    replacement = true
                    id = null
                    accepted = null
                    repairing = false
                    continue
                }

                if (transfer.acceptedId != null) {
                    id = transfer.acceptedId
                    accepted = id
                    indices = transfer.offeredIndices.map(indices::get)
                }
                val busy = outcome == SendOutcome.Refused(Refusal.Busy)
                // The receiver may still be closing the original batch. A Busy answer guarantees
                // nobody saw the replacement prompt, so it is safe to offer it again.
                if (id == null && !(replacement && busy)) {
                    return outcome ?: SendOutcome.Done(results)
                }
                val transient = outcome == null || busy ||
                    outcome == SendOutcome.NotConnected(ConnectOutcome.Unreachable) ||
                    outcome == SendOutcome.NotConnected(ConnectOutcome.Failed)
                when {
                    transfer.retryFromZero && !repairing -> repairing = true
                    transfer.retryFromZero -> break
                    !transient -> {
                        if (repairing && outcome == SendOutcome.Refused(Refusal.Declined)) {
                            id?.let { transfers?.remove(it) }
                            break
                        }
                        return requireNotNull(outcome)
                    }
                }
                if (retries >= RECONNECT_DELAYS_MS.size) {
                    if (busy && outcome != null) return outcome
                    break
                }
                onEvent(SendEvent.Reconnecting(retries + 1, RECONNECT_DELAYS_MS.size, repairing))
                delay(RECONNECT_DELAYS_MS[retries++])
            }
            return SendOutcome.Done(results)
        } catch (e: CancellationException) {
            accepted?.let { active -> transfers?.let { Checkpoint(it, active).discard() } }
            throw e
        }
    }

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
