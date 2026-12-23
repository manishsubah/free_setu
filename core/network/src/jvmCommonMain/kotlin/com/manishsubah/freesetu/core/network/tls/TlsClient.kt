package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.KeyFingerprint
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

sealed interface ConnectionResult {
    /**
     * The other device's key is correct. It may still refuse ours: in TLS 1.3 the client finishes first,
     * so a refusal appears as an error on the first read. [greetAsClient] checks for this.
     */
    class Connected(val connection: SecureConnection) : ConnectionResult

    /** A device answered, but with a different key. This could be an attacker. */
    data class UntrustedPeer(val key: KeyFingerprint) : ConnectionResult

    /** The other device showed the right key, but hung up before we finished. It probably refused our key. */
    data object ClosedByPeer : ConnectionResult

    /** A device answered, but a secure connection was not possible. */
    data object HandshakeFailed : ConnectionResult

    data object Unreachable : ConnectionResult
}

class TlsClient(
    private val identity: DeviceIdentity,
    private val ioDispatcher: CoroutineDispatcher,
    private val timeout: Duration = 10.seconds,
) {
    /** Pass null as [trustedPeer] to trust nobody, and only find out which key the other device has. */
    suspend fun connect(address: InetSocketAddress, trustedPeer: KeyFingerprint?): ConnectionResult {
        val socket = Socket()
        var hasSeenTrustedKey = false
        return try {
            val connection = withTimeoutOrNull(timeout) {
                closingOnFailure(socket, ioDispatcher) {
                    socket.connect(address)
                    TlsHandshaker(identity, isTrusted = { key ->
                        (key == trustedPeer).also { hasSeenTrustedKey = it }
                    }).secure(socket, TlsRole.Client)
                }
            }
            if (connection == null) {
                socket.close()
                ConnectionResult.Unreachable
            } else {
                ConnectionResult.Connected(connection)
            }
        } catch (e: HandshakeException) {
            when {
                e.untrustedKey != null -> ConnectionResult.UntrustedPeer(e.untrustedKey)
                e.isConnectionLost && hasSeenTrustedKey -> ConnectionResult.ClosedByPeer
                else -> ConnectionResult.HandshakeFailed
            }
        } catch (_: IOException) {
            if (hasSeenTrustedKey) ConnectionResult.ClosedByPeer else ConnectionResult.Unreachable
        }
    }
}
