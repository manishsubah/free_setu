package com.manishsubah.freesetu.core.network.transfer

import kotlin.concurrent.Volatile
import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.IncomingFile
import com.manishsubah.freesetu.core.domain.IncomingOffer
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.ListenerEvent
import com.manishsubah.freesetu.core.domain.PartialFiles
import com.manishsubah.freesetu.core.domain.ReceiveDestination
import com.manishsubah.freesetu.core.domain.ReceiveFailure
import com.manishsubah.freesetu.core.domain.ReceivedFile
import com.manishsubah.freesetu.core.domain.UnfinishedTransfer
import com.manishsubah.freesetu.core.domain.UnfinishedTransfers
import com.manishsubah.freesetu.core.network.tls.IDLE_TIMEOUT
import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.protocol.Answer
import com.manishsubah.freesetu.core.protocol.Cancel
import com.manishsubah.freesetu.core.protocol.Decision
import com.manishsubah.freesetu.core.protocol.Message
import com.manishsubah.freesetu.core.protocol.Offer
import com.manishsubah.freesetu.core.protocol.Side
import com.manishsubah.freesetu.core.domain.FileIOException as IOException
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
    private val sink: ReceiveDestination,
    private val trustedKeys: StateFlow<Set<KeyFingerprint>>,
    private val shouldAccept: suspend (IncomingOffer) -> Boolean,
    private val onEvent: suspend (ListenerEvent) -> Unit,
    private val decisionTimeout: Duration = DECISION_TIMEOUT,
    private val idleTimeout: Duration = IDLE_TIMEOUT,
    private val transfers: UnfinishedTransfers? = null,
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
            if (offer.resume) resume(offer, channel, connection)
            else decide(offer, channel, connection)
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

    private suspend fun resume(offer: Offer, channel: TransferChannel, connection: SecureConnection) {
        val id = requireNotNull(offer.transferId)
        val saved = transfers?.lookup(connection.peer, id, incoming = true)
        if (saved == null || saved.files.map { it.offer } != offer.files ||
            connection.peer !in trustedKeys.value
        ) return channel.send(Answer(Decision.Declined))

        val destination: FileSink
        val plan: ResumePlan
        val hasSpace: Boolean
        try {
            destination = sink.forTransfer(saved)
            if (destination !is PartialFiles) return channel.send(Answer(Decision.Declined))
            plan = ResumePlan(saved, destination)
            hasSpace = destination.hasSpaceFor(plan.remaining)
        } catch (_: IOException) {
            return refuseResume(saved, channel, ReceiveFailure.CannotSave, Decision.CannotSave)
        }
        if (!hasSpace) return refuseResume(saved, channel, ReceiveFailure.NotEnoughSpace, Decision.NotEnoughSpace)
        connection.setIdleTimeout(idleTimeout)
        val checkpoint = Checkpoint(transfers, id)
        runTransfer(offer, channel, connection, destination, checkpoint, plan, null) { channel.receiveMessage() }
    }

    private suspend fun receive(
        offer: Offer,
        channel: TransferChannel,
        connection: SecureConnection,
        firstMessage: Deferred<Message?>,
    ) {
        val destination: FileSink
        val firstFile = try {
            destination = sink.forTransfer(null)
            if (!destination.hasSpaceFor(offer.totalSize)) {
                return refuse(offer, channel, ReceiveFailure.NotEnoughSpace, Decision.NotEnoughSpace)
            }
            // Created before the answer, so a folder that cannot be written is found while we can still refuse.
            destination.create(offer.files.first().name)
        } catch (_: IOException) {
            return refuse(offer, channel, ReceiveFailure.CannotSave, Decision.CannotSave)
        }
        firstFile.use { file ->
            val checkpoint = transfers.begin(offer.transferId, connection.peer, offer.files, customFolder = destination.customFolder)
            runTransfer(offer, channel, connection, destination, checkpoint, null, file) { awaitStart(firstMessage, connection) }
        }
    }

    private suspend fun runTransfer(
        offer: Offer,
        channel: TransferChannel,
        connection: SecureConnection,
        destination: FileSink,
        checkpoint: Checkpoint?,
        plan: ResumePlan?,
        firstFile: IncomingFile?,
        awaitStart: suspend () -> Message,
    ) {
        val transfer = IncomingTransfer(offer, channel, destination, onEvent, checkpoint, plan, plan?.let { connection.peer }) {
            connection.peer in trustedKeys.value
        }
        cancellable(transfer, connection) {
            val files = transfer.receive(firstFile, awaitStart)
            // A bad resumed prefix was deleted by SavingFile. Keep the other entries so a new
            // negotiation returns zero for this file and skips the ones already published.
            val needsRecovery = transfer.lostConnection || files.withIndex().any { (index, file) ->
                file.failure == ReceiveFailure.Interrupted ||
                    (file.failure == ReceiveFailure.Damaged && (plan?.offsets?.get(index) ?: 0) > 0)
            }
            val keep = needsRecovery && !transfer.isCancelled && connection.peer in trustedKeys.value &&
                files.none { it.failure == ReceiveFailure.CancelledBySender }
            if (!keep) checkpoint?.discard()
            val waiting = checkpoint != null && keep && files.any { it.failure != null }
            onEvent(ListenerEvent.Finished(files, awaitingResume = waiting))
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

    /** The user can free space and retry this same accepted batch, so keep its checkpoint. */
    private suspend fun refuseResume(
        saved: UnfinishedTransfer,
        channel: TransferChannel,
        failure: ReceiveFailure,
        decision: Decision,
    ) {
        val files = saved.files.map {
            ReceivedFile(it.offer.name.value, if (it.completed) null else failure)
        }
        onEvent(ListenerEvent.Finished(files))
        channel.send(Answer(decision))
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
