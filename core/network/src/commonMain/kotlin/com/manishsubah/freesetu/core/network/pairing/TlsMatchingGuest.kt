@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.manishsubah.freesetu.core.network.pairing

import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.MatchingGuest
import com.manishsubah.freesetu.core.domain.MatchingQuestion
import com.manishsubah.freesetu.core.domain.OwnDevice
import com.manishsubah.freesetu.core.domain.PairedDevices
import com.manishsubah.freesetu.core.domain.PairingOutcome
import com.manishsubah.freesetu.core.domain.PairingRequest
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.network.randomHex
import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.network.tls.TlsPeerConnector
import com.manishsubah.freesetu.core.protocol.MatchConfirmed
import com.manishsubah.freesetu.core.protocol.MatchNumber
import com.manishsubah.freesetu.core.protocol.MatchOffer
import com.manishsubah.freesetu.core.protocol.MatchReveal
import com.manishsubah.freesetu.core.protocol.MatchingNumber
import com.manishsubah.freesetu.core.protocol.PairAccepted
import com.manishsubah.freesetu.core.protocol.PairRefusal
import com.manishsubah.freesetu.core.protocol.PairRefused
import com.manishsubah.freesetu.core.protocol.PairingMessage
import com.manishsubah.freesetu.core.domain.FileIOException as IOException
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge

class TlsMatchingGuest(
    private val ioDispatcher: CoroutineDispatcher,
    private val connector: TlsPeerConnector,
    private val pairedDevices: PairedDevices,
    private val receivingPort: () -> Int?,
    private val ownDevice: suspend () -> OwnDevice,
) : MatchingGuest {

    override suspend fun pair(
        address: PeerAddress,
        isSameCode: suspend (MatchingQuestion) -> Boolean,
    ): PairingOutcome {
        // The first connection only learns the key. So even this device never needs to accept every key.
        val found = connector.connect(address, trustedPeer = null)
        if (found !is ConnectOutcome.UntrustedPeer) {
            return PairingOutcome.NotConnected(found as? ConnectOutcome.Problem ?: ConnectOutcome.Failed)
        }
        return try {
            connector.withPeer(address, found.key, onProblem = PairingOutcome::NotConnected) { connection ->
                val question = exchangeNumbers(connection)
                val answer = askBothUsers(connection, question, isSameCode)
                pairedDevices.saveWhenAccepted(answer, connection, address)
            }
        } catch (_: IOException) {
            PairingOutcome.Failed
        }
    }

    private suspend fun exchangeNumbers(connection: SecureConnection): MatchingQuestion {
        val own = ownDevice()
        val math = MatchingMath(guest = connector.ownKey(), host = connection.peer)
        val ownNumber = MatchingNumber(randomHex(MatchingNumber.BYTES))
        connection.send(MatchOffer(math.commitment(ownNumber), own.name, own.kind, receivingPort()))
        val host = connection.receivePairingMessage() as? MatchNumber ?: throw IOException("Unexpected message")
        connection.send(MatchReveal(ownNumber))
        val device = PairingRequest(host.name, host.kind, connection.peer)
        return MatchingQuestion(device, math.code(ownNumber, host.number))
    }

    /** Returns the host's answer, or our own no when it comes first. */
    private suspend fun askBothUsers(
        connection: SecureConnection,
        question: MatchingQuestion,
        isSameCode: suspend (MatchingQuestion) -> Boolean,
    ): PairingMessage {
        val hasConfirmed = AtomicBoolean(false)
        val hasRefused = AtomicBoolean(false)
        connection.setIdleTimeout(PAIRING_DECISION_TIMEOUT + 10.seconds)
        val answer = merge(
            flow {
                if (isSameCode(question)) {
                    hasConfirmed.store(true)
                    connection.send(MatchConfirmed)
                } else {
                    val no = PairRefused(PairRefusal.Declined)
                    hasRefused.store(true)
                    connection.sendIfConnected(no)
                    emit(no)
                }
            },
            flow {
                try {
                    emit(connection.awaitPairingMessage(ioDispatcher))
                } catch (e: IOException) {
                    // The host hangs up after our no. That can arrive here before the no itself.
                    if (!hasRefused.load()) throw e
                }
            },
        ).first()
        // The host cannot decide for the user of this device.
        if (answer is PairAccepted && !hasConfirmed.load()) throw IOException("The host did not wait")
        return answer
    }
}
