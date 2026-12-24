package com.manishsubah.freesetu.core.network.pairing

import com.manishsubah.freesetu.core.domain.OwnDevice
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PairedDevices
import com.manishsubah.freesetu.core.domain.PairingEvent
import com.manishsubah.freesetu.core.domain.PairingHost
import com.manishsubah.freesetu.core.domain.PairingInvitation
import com.manishsubah.freesetu.core.domain.PairingRequest
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.network.tls.DeviceIdentity
import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.network.tls.TlsServer
import com.manishsubah.freesetu.core.network.tls.closingOnFailure
import com.manishsubah.freesetu.core.network.tls.greetAsServer
import com.manishsubah.freesetu.core.network.tls.localAddresses
import com.manishsubah.freesetu.core.protocol.PairAccepted
import com.manishsubah.freesetu.core.protocol.PairRefusal
import com.manishsubah.freesetu.core.protocol.PairRefused
import com.manishsubah.freesetu.core.protocol.PairRequest
import com.manishsubah.freesetu.core.protocol.PairingMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable
import java.io.IOException
import java.net.InetSocketAddress
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

internal val PAIRING_DECISION_TIMEOUT = 1.minutes

/** How long a pairing may take. Tests make these shorter. */
data class PairingLimits(
    val codeLifetime: Duration = 2.minutes,
    val request: Duration = 10.seconds,
    val decision: Duration = PAIRING_DECISION_TIMEOUT,
)

/** Opens its own port for pairing, and only while an invitation is open. Files can never arrive there. */
class TlsPairingHost(
    private val ioDispatcher: CoroutineDispatcher,
    private val pairedDevices: PairedDevices,
    private val ownDevice: () -> OwnDevice,
    private val limits: PairingLimits = PairingLimits(),
    private val findAddresses: () -> List<String> = ::localAddresses,
    loadIdentity: () -> DeviceIdentity,
) : PairingHost {

    private val identity by lazy(loadIdentity)

    override fun invite(
        receivingPort: Int,
        shouldPair: suspend (PairingRequest) -> Boolean,
    ): Flow<PairingEvent> = channelFlow {
        val code = OneTimeCode()
        val end = CompletableDeferred<PairingEvent.Ended>()
        openServer().use { server ->
            val addresses = findAddresses().take(PairingInvitation.MAX_ADDRESSES).map { PeerAddress(it, server.port) }
            if (addresses.isEmpty()) {
                send(PairingEvent.NoNetwork)
                return@channelFlow
            }
            val serving = launch {
                server.serve { connection ->
                    readRequest(connection)?.let { request ->
                        if (code.use(request.token)) {
                            end.complete(answer(connection, request, receivingPort, shouldPair))
                        } else {
                            connection.send(PairRefused(PairRefusal.CodeNotValid))
                        }
                    }
                }
            }
            send(PairingEvent.Ready(PairingInvitation(addresses, identity.fingerprint, code.token)))
            // A device that used the code in time can still finish.
            if (withTimeoutOrNull(limits.codeLifetime) { end.await() } == null && code.expire()) {
                end.complete(PairingEvent.Expired)
            }
            val result = end.await()
            serving.cancelAndJoin()
            send(result)
        }
    }.flowOn(ioDispatcher)

    /**
     * The one place that accepts every key, because the phone is not known yet. The code and the user decide, and
     * until then this connection can only ask to pair.
     */
    private fun openServer() = TlsServer(InetSocketAddress(0), identity, isTrusted = { true }, ioDispatcher)

    /** Gives up when the whole request takes too long, so a slow device cannot keep a place forever. */
    private suspend fun readRequest(connection: SecureConnection): PairRequest? = withTimeoutOrNull(limits.request) {
        closingOnFailure(Closeable(connection::abort), ioDispatcher) {
            connection.greetAsServer()
            connection.receivePairingMessage() as? PairRequest
        }
    }

    private suspend fun answer(
        connection: SecureConnection,
        request: PairRequest,
        receivingPort: Int,
        shouldPair: suspend (PairingRequest) -> Boolean,
    ): PairingEvent.Ended {
        val question = PairingRequest(request.name, request.kind, connection.peer)
        val isAllowed = withTimeoutOrNull(limits.decision) { shouldPair(question) } ?: false
        if (!isAllowed) {
            connection.sendIfConnected(PairRefused(PairRefusal.Declined))
            return PairingEvent.Declined
        }
        // Saved before the answer. Otherwise the phone could believe in a pairing that this device does not know.
        val device = PairedDevice(question.key, question.name.value, question.kind)
        if (!pairedDevices.save(device)) {
            connection.sendIfConnected(PairRefused(PairRefusal.CannotSave))
            return PairingEvent.Failed
        }
        val own = ownDevice()
        connection.sendIfConnected(PairAccepted(own.name, own.kind, receivingPort))
        return PairingEvent.Paired(device)
    }

    /** The decision is made. A phone that has left does not change it, and can pair again. */
    private fun SecureConnection.sendIfConnected(answer: PairingMessage) {
        try {
            send(answer)
        } catch (_: IOException) {
            // Nobody is there to read the answer.
        }
    }
}
