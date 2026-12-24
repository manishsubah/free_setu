package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.PeerConnector
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.IOException
import java.net.InetSocketAddress
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class TlsPeerConnector(
    private val ioDispatcher: CoroutineDispatcher,
    loadIdentity: () -> DeviceIdentity,
) : PeerConnector {

    private val identity by lazy(loadIdentity)

    override suspend fun ownKey(): KeyFingerprint = withContext(ioDispatcher) { identity.fingerprint }

    override suspend fun connect(address: PeerAddress, trustedPeer: KeyFingerprint?): ConnectOutcome =
        withPeer(address, trustedPeer, onProblem = { it }) { ConnectOutcome.Connected(it.peer) }

    /**
     * Runs [block] with a connection that both devices have accepted, then closes it.
     *
     * All of it runs on ioDispatcher, even closing: TLS sends a goodbye message when it closes, and Android
     * crashes an app that uses the network on the main thread.
     */
    internal suspend fun <T> withPeer(
        address: PeerAddress,
        trustedPeer: KeyFingerprint?,
        onProblem: (ConnectOutcome.Problem) -> T,
        timeout: Duration = 10.seconds,
        block: suspend (SecureConnection) -> T,
    ): T = withContext(ioDispatcher) {
        val client = TlsClient(identity, ioDispatcher, timeout)
        when (val result = client.connect(InetSocketAddress(address.host, address.port), trustedPeer)) {
            is ConnectionResult.Connected -> result.connection.use { connection ->
                closingOnFailure(Closeable(connection::abort), ioDispatcher) {
                    if (isAccepted(connection)) block(connection) else onProblem(ConnectOutcome.NotAcceptedByPeer)
                }
            }
            is ConnectionResult.UntrustedPeer -> onProblem(ConnectOutcome.UntrustedPeer(result.key))
            ConnectionResult.ClosedByPeer -> onProblem(ConnectOutcome.NotAcceptedByPeer)
            ConnectionResult.HandshakeFailed -> onProblem(ConnectOutcome.Failed)
            ConnectionResult.Unreachable -> onProblem(ConnectOutcome.Unreachable)
        }
    }

    private fun isAccepted(connection: SecureConnection): Boolean = try {
        connection.greetAsClient()
        true
    } catch (_: IOException) {
        false
    }
}
