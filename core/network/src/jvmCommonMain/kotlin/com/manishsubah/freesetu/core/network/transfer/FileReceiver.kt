package com.manishsubah.freesetu.core.network.transfer

import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.ListenerEvent
import com.manishsubah.freesetu.core.domain.ReceiveFailure
import com.manishsubah.freesetu.core.domain.ReceivedFile
import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.protocol.Answer
import com.manishsubah.freesetu.core.protocol.Decision
import com.manishsubah.freesetu.core.protocol.Offer
import com.manishsubah.freesetu.core.protocol.Side
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

internal val DECISION_TIMEOUT = 2.minutes

/** Decides about offers, one at a time. Writes nothing to [sink] before the user accepts. */
internal class FileReceiver(
    private val sink: FileSink,
    private val shouldAccept: suspend (List<FileOffer>) -> Boolean,
    private val onEvent: suspend (ListenerEvent) -> Unit,
    private val decisionTimeout: Duration = DECISION_TIMEOUT,
) {
    private val oneAtATime = Mutex()

    suspend fun receiveFrom(connection: SecureConnection) {
        val channel = TransferChannel(connection, Side.Receiver)
        val offer = channel.receiveMessageOrNull() as? Offer ?: return
        if (!oneAtATime.tryLock()) return channel.send(Answer(Decision.Busy))
        try {
            val isAccepted = withTimeoutOrNull(decisionTimeout) { shouldAccept(offer.files) } ?: false
            if (isAccepted) receive(offer, channel) else channel.send(Answer(Decision.Declined))
        } finally {
            oneAtATime.unlock()
        }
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
