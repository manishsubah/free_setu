package com.manishsubah.freesetu.core.network.transfer

import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.IncomingOffer
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.ListenerEvent
import com.manishsubah.freesetu.core.domain.ReceiveFailure
import com.manishsubah.freesetu.core.domain.ReceivedFile
import com.manishsubah.freesetu.core.network.tls.IDLE_TIMEOUT
import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.protocol.Answer
import com.manishsubah.freesetu.core.protocol.Cancel
import com.manishsubah.freesetu.core.protocol.Decision
import com.manishsubah.freesetu.core.protocol.Message
import com.manishsubah.freesetu.core.protocol.Offer
import com.manishsubah.freesetu.core.protocol.Side
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull

internal val DECISION_TIMEOUT = 2.minutes

/** How long a sender may take to stop after a cancel. Then the connection is closed without it. */
private val TIME_TO_STOP = 1.seconds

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
    private val idleTimeout: Duration = IDLE_TIMEOUT,
) {
    private val oneAtATime = Mutex()

    /** Completed when the user cancels. It belongs to the last transfer, and does nothing after that one has ended. */
    @Volatile private var cancelRequest: CompletableDeferred<Unit>? = null

    /** Stops the running transfer, if there is one. Returns at once, so it is safe on the main thread. */
    fun cancel() {
        cancelRequest?.complete(Unit)
    }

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
            decide(offer, channel, connection)
        } finally {
            oneAtATime.unlock()
        }
    }

    /**
     * Reads the next message while the user decides. Before the answer, it can only mean that the sender leaves. After
     * a yes, the same read delivers the first file, because a blocked read cannot be taken back.
     */
    private suspend fun decide(offer: Offer, channel: TransferChannel, connection: SecureConnection) = coroutineScope {
        connection.setIdleTimeout(decisionTimeout + 10.seconds)
        val nextMessage = async { channel.receiveMessageOrNullWhenLost() }
        try {
            val isAccepted = isAccepted(offer, connection.peer, nextMessage)
            when {
                connection.peer !in trustedKeys.value -> Unit
                nextMessage.isCompleted ->
                    reportNothingSaved(offer, if (nextMessage.await() == Cancel) ReceiveFailure.CancelledBySender else ReceiveFailure.Interrupted)
                isAccepted -> receive(offer, channel, connection, nextMessage)
                else -> channel.send(Answer(Decision.Declined))
            }
        } finally {
            // Only this ends a read that is still waiting.
            if (!nextMessage.isCompleted) connection.abort()
        }
    }

    /** Whatever comes first: the user's answer, the end of the time, the removal of the device, or the sender leaving. */
    private suspend fun isAccepted(offer: Offer, peer: KeyFingerprint, nextMessage: Deferred<Message?>): Boolean =
        withTimeoutOrNull(decisionTimeout) {
            merge(
                flow { emit(shouldAccept(IncomingOffer(peer, offer.files))) },
                flow { untilRemoved(peer); emit(false) },
                flow { nextMessage.await(); emit(false) },
            ).first()
        } ?: false

    /** The read began with the long timeout for the user, so the shorter one is checked here. */
    private suspend fun awaitStart(firstMessage: Deferred<Message?>, connection: SecureConnection): Message {
        val message = withTimeoutOrNull(idleTimeout) { firstMessage.await() } ?: throw IOException("The sender does not start")
        connection.setIdleTimeout(idleTimeout)
        return message
    }

    private suspend fun untilRemoved(peer: KeyFingerprint) {
        trustedKeys.first { peer !in it }
    }

    private suspend fun receive(
        offer: Offer,
        channel: TransferChannel,
        connection: SecureConnection,
        firstMessage: Deferred<Message?>,
    ) {
        val firstFile = try {
            if (!sink.hasSpaceFor(offer.totalSize)) {
                return refuse(offer, channel, ReceiveFailure.NotEnoughSpace, Decision.NotEnoughSpace)
            }
            // Created before the answer, so a folder that cannot be written is found while we can still refuse.
            sink.create(offer.files.first().name)
        } catch (_: IOException) {
            return refuse(offer, channel, ReceiveFailure.CannotSave, Decision.CannotSave)
        }
        val transfer = IncomingTransfer(offer, channel, sink, onEvent)
        cancellable(transfer, connection) {
            val files = firstFile.use { file -> transfer.receive(file) { awaitStart(firstMessage, connection) } }
            onEvent(ListenerEvent.Finished(files))
            if (transfer.isCancelled) channel.skipUntilClosed()
        }
    }

    /** Runs [block]. If the user cancels, the [transfer] stops, and [block] ends early because of that. */
    private suspend fun cancellable(
        transfer: IncomingTransfer,
        connection: SecureConnection,
        block: suspend () -> Unit,
    ) = coroutineScope {
        val request = CompletableDeferred<Unit>()
        val cancelling = launch {
            request.await()
            transfer.cancel()
            delay(TIME_TO_STOP)
            connection.abort()
        }
        cancelRequest = request
        try {
            block()
        } finally {
            cancelling.cancel()
        }
    }

    private suspend fun refuse(offer: Offer, channel: TransferChannel, reason: ReceiveFailure, decision: Decision) {
        reportNothingSaved(offer, reason)
        channel.send(Answer(decision))
    }

    private suspend fun reportNothingSaved(offer: Offer, reason: ReceiveFailure) =
        onEvent(ListenerEvent.Finished(offer.files.map { ReceivedFile(it.name.value, reason) }))

    private fun TransferChannel.receiveMessageOrNullWhenLost(): Message? = try {
        receiveMessage()
    } catch (_: IOException) {
        null
    }
}
