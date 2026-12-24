package com.manishsubah.freesetu.core.network.transfer

import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.IncomingOffer
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.ListenerEvent
import com.manishsubah.freesetu.core.domain.ReceiveFailure
import com.manishsubah.freesetu.core.domain.ReceivedFile
import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.protocol.Answer
import com.manishsubah.freesetu.core.protocol.Decision
import com.manishsubah.freesetu.core.protocol.Offer
import com.manishsubah.freesetu.core.protocol.Side
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull

internal val DECISION_TIMEOUT = 2.minutes

/**
 * Decides about offers, one at a time. Writes nothing to [sink] before the user accepts.
 *
 * A device that leaves [trustedKeys] loses its connection at once.
 */
internal class FileReceiver(
    private val sink: FileSink,
    private val trustedKeys: StateFlow<Set<KeyFingerprint>>,
    private val shouldAccept: suspend (IncomingOffer) -> Boolean,
    private val onEvent: suspend (ListenerEvent) -> Unit,
    private val decisionTimeout: Duration = DECISION_TIMEOUT,
) {
    private val oneAtATime = Mutex()

    suspend fun receiveFrom(connection: SecureConnection) = coroutineScope {
        val removal = launch {
            untilRemoved(connection.peer)
            // Not a cancellation: that would also stop us from telling the user what happened to the files.
            connection.abort()
        }
        try {
            answerOffer(connection)
        } finally {
            removal.cancel()
        }
    }

    private suspend fun answerOffer(connection: SecureConnection) {
        val channel = TransferChannel(connection, Side.Receiver)
        val offer = channel.receiveMessageOrNull() as? Offer ?: return
        if (!oneAtATime.tryLock()) return channel.send(Answer(Decision.Busy))
        try {
            if (isAccepted(offer, connection.peer)) receive(offer, channel) else channel.send(Answer(Decision.Declined))
        } finally {
            oneAtATime.unlock()
        }
    }

    /** Whatever comes first: the user's answer, the end of the time, or the removal of the device. */
    private suspend fun isAccepted(offer: Offer, peer: KeyFingerprint): Boolean =
        withTimeoutOrNull(decisionTimeout) {
            merge(
                flow { emit(shouldAccept(IncomingOffer(peer, offer.files))) },
                flow { untilRemoved(peer); emit(false) },
            ).first()
        } ?: false

    private suspend fun untilRemoved(peer: KeyFingerprint) {
        trustedKeys.first { peer !in it }
    }

    private suspend fun receive(offer: Offer, channel: TransferChannel) {
        val firstFile = try {
            if (!sink.hasSpaceFor(offer.totalSize)) {
                return refuse(offer, channel, ReceiveFailure.NotEnoughSpace, Decision.NotEnoughSpace)
            }
            // Created before the answer, so a folder that cannot be written is found while we can still refuse.
            sink.create(offer.files.first().name)
        } catch (_: IOException) {
            return refuse(offer, channel, ReceiveFailure.CannotSave, Decision.CannotSave)
        }
        val files = firstFile.use { IncomingTransfer(offer, channel, sink, onEvent).receive(it) }
        onEvent(ListenerEvent.Finished(files))
    }

    private suspend fun refuse(offer: Offer, channel: TransferChannel, reason: ReceiveFailure, decision: Decision) {
        onEvent(ListenerEvent.Finished(offer.files.map { ReceivedFile(it.name.value, reason) }))
        channel.send(Answer(decision))
    }
}
