@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.manishsubah.freesetu.core.network.pairing

import com.manishsubah.freesetu.core.domain.MatchingEvent
import com.manishsubah.freesetu.core.domain.MatchingHost
import com.manishsubah.freesetu.core.domain.MatchingQuestion
import com.manishsubah.freesetu.core.domain.OwnDevice
import com.manishsubah.freesetu.core.domain.PairedDevices
import com.manishsubah.freesetu.core.domain.PairingEvent
import com.manishsubah.freesetu.core.domain.PairingRequest
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.network.randomHex
import com.manishsubah.freesetu.core.network.discovery.ServiceAnnouncer
import com.manishsubah.freesetu.core.network.discovery.pairingAnnouncement
import com.manishsubah.freesetu.core.network.tls.DeviceIdentity
import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.network.tls.localAddresses
import com.manishsubah.freesetu.core.protocol.MatchConfirmed
import com.manishsubah.freesetu.core.protocol.MatchNumber
import com.manishsubah.freesetu.core.protocol.MatchOffer
import com.manishsubah.freesetu.core.protocol.MatchReveal
import com.manishsubah.freesetu.core.protocol.MatchingNumber
import com.manishsubah.freesetu.core.protocol.PairRefusal
import com.manishsubah.freesetu.core.protocol.PairRefused
import com.manishsubah.freesetu.core.domain.FileIOException as IOException
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.all
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val RANDOM_BYTES_IN_NAME = 4

/** Pairs with the device whose user sees the same 6 digits. */
class TlsMatchingHost(
    private val ioDispatcher: CoroutineDispatcher,
    private val pairedDevices: PairedDevices,
    private val announcer: ServiceAnnouncer,
    private val ownDevice: suspend () -> OwnDevice,
    private val port: Int = PeerAddress.DEFAULT_PAIRING_PORT,
    private val limits: PairingLimits = PairingLimits(),
    private val findAddresses: () -> List<String> = ::localAddresses,
    loadIdentity: () -> DeviceIdentity,
) : MatchingHost {

    private val identity by lazy(loadIdentity)

    override fun waitForGuest(
        receivingPort: Int,
        isSameCode: suspend (MatchingQuestion) -> Boolean,
    ): Flow<MatchingEvent> = channelFlow {
        val own = ownDevice()
        val isFree = AtomicBoolean(true)
        val ready = CompletableDeferred<List<PeerAddress>>()
        val announcing = launch { announce(ready.await(), own) }
        val result = PairingServer(ioDispatcher, limits, findAddresses, identity).pairOnce(
            port = port,
            onReady = {
                send(MatchingEvent.Ready(own.name, it))
                ready.complete(it)
            },
            expire = { isFree.compareAndSet(true, false) },
        ) { connection, message ->
            // Taken before our number is sent. With more tries, an attacker could wait for a code that fits.
            if (message is MatchOffer && isFree.compareAndSet(true, false)) {
                // Other devices would only fail here.
                announcing.cancel()
                match(connection, message, own, receivingPort, isSameCode)
            } else {
                null
            }
        }
        announcing.cancel()
        send(MatchingEvent.Ended(result))
    }.flowOn(ioDispatcher)

    private suspend fun announce(addresses: List<PeerAddress>, own: OwnDevice) {
        val service = pairingAnnouncement(own.name, addresses.first().port, randomHex(RANDOM_BYTES_IN_NAME))
        announcer.announce(service, addresses.map { it.host })
    }

    private suspend fun match(
        connection: SecureConnection,
        offer: MatchOffer,
        own: OwnDevice,
        receivingPort: Int,
        isSameCode: suspend (MatchingQuestion) -> Boolean,
    ): PairingEvent.Ended = try {
        val question = connection.within(limits.request, ioDispatcher) { exchangeNumbers(connection, offer, own) }
        when {
            question == null -> PairingEvent.Failed
            bothAgree(connection, question, isSameCode) ->
                pairedDevices.saveAndAccept(question.device, offer.port, connection, own, receivingPort)
            else -> PairingEvent.Declined
        }
    } catch (_: IOException) {
        PairingEvent.Failed
    }

    private fun exchangeNumbers(connection: SecureConnection, offer: MatchOffer, own: OwnDevice): MatchingQuestion {
        val math = MatchingMath(guest = connection.peer, host = identity.fingerprint)
        val ownNumber = MatchingNumber(randomHex(MatchingNumber.BYTES))
        connection.send(MatchNumber(ownNumber, own.name, own.kind))
        val reveal = connection.receivePairingMessage() as? MatchReveal ?: throw IOException("Unexpected message")
        if (math.commitment(reveal.number) != offer.commitment) throw IOException("The number was changed")
        val guest = PairingRequest(offer.name, offer.kind, connection.peer)
        return MatchingQuestion(guest, math.code(reveal.number, ownNumber))
    }

    /** Asks both users at the same time. The first no ends the other question. */
    private suspend fun bothAgree(
        connection: SecureConnection,
        question: MatchingQuestion,
        isSameCode: suspend (MatchingQuestion) -> Boolean,
    ): Boolean {
        val hasRefused = AtomicBoolean(false)
        connection.setIdleTimeout(limits.decision + 10.seconds)
        return merge(
            flow {
                val isAllowed = withTimeoutOrNull(limits.decision) { isSameCode(question) } ?: false
                if (!isAllowed) {
                    hasRefused.store(true)
                    connection.sendIfConnected(PairRefused(PairRefusal.Declined))
                }
                emit(isAllowed)
            },
            flow {
                try {
                    emit(guestAgrees(connection))
                } catch (e: IOException) {
                    // The guest hangs up after our no. That can arrive here before the no itself.
                    if (!hasRefused.load()) throw e
                }
            },
        ).all { it }
    }

    private suspend fun guestAgrees(connection: SecureConnection): Boolean =
        when (connection.awaitPairingMessage(ioDispatcher)) {
            MatchConfirmed -> true
            is PairRefused -> false
            else -> throw IOException("Unexpected message")
        }
}
