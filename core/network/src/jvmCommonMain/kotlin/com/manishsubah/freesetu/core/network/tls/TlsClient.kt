package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.KeyFingerprint
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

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
