package com.manishsubah.freesetu.core.network.pairing

import com.manishsubah.freesetu.core.domain.PairingEvent
import com.manishsubah.freesetu.core.domain.PairingInvitation
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.network.tls.DeviceIdentity
import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.network.tls.TlsServer
import com.manishsubah.freesetu.core.network.tls.greetAsServer
import com.manishsubah.freesetu.core.network.tls.onPreferredPort
import com.manishsubah.freesetu.core.protocol.PairingMessage
import java.net.InetSocketAddress
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal val PAIRING_DECISION_TIMEOUT = 1.minutes

/** How long a pairing may take. Tests make these shorter. */
data class PairingLimits(
    val codeLifetime: Duration = 2.minutes,
    val request: Duration = 10.seconds,
    val decision: Duration = PAIRING_DECISION_TIMEOUT,
)

/** Opens a port that is only for pairing, and only until one pairing has ended. Files can never arrive there. */
internal class PairingServer(
    private val ioDispatcher: CoroutineDispatcher,
    private val limits: PairingLimits,
    private val findAddresses: () -> List<String>,
    private val identity: DeviceIdentity,
) {
    /**
     * [answer] receives each new device with its first message. It returns null when that device did not get the one
     * place there is, and then others may still try.
     *
     * [expire] is called when time is up. It returns false when a device already has the place, and can finish.
     */
    suspend fun pairOnce(
        port: Int,
        onReady: suspend (List<PeerAddress>) -> Unit,
        expire: () -> Boolean,
        answer: suspend (SecureConnection, PairingMessage) -> PairingEvent.Ended?,
    ): PairingEvent.Ended = open(port).use { server ->
        coroutineScope {
            val addresses = findAddresses().take(PairingInvitation.MAX_ADDRESSES).map { PeerAddress(it, server.port) }
            if (addresses.isEmpty()) return@coroutineScope PairingEvent.NoNetwork
            val end = CompletableDeferred<PairingEvent.Ended>()
            val serving = launch {
                server.serve { connection ->
                    // A slow device cannot keep a place forever.
                    val first = connection.within(limits.request, ioDispatcher) {
                        connection.greetAsServer()
                        connection.receivePairingMessage()
                    }
                    first?.let { answer(connection, it) }?.let(end::complete)
                }
            }
            onReady(addresses)
            if (withTimeoutOrNull(limits.codeLifetime) { end.await() } == null && expire()) {
                end.complete(PairingEvent.Expired)
            }
            end.await().also { serving.cancelAndJoin() }
        }
    }

    /**
     * The one place that accepts every key, because the other device is not known yet. The code and the user decide,
     * and until then this connection can do nothing except pair.
     */
    private fun open(port: Int) = onPreferredPort(port) {
        TlsServer(InetSocketAddress(it), identity, isTrusted = { true }, ioDispatcher)
    }
}
