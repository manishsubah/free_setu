package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PeerAddress
import java.net.InetSocketAddress
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineDispatcher

actual typealias WireInput = java.io.InputStream
actual typealias WireOutput = java.io.OutputStream

internal actual fun listenTls(
    port: Int,
    identity: DeviceIdentity,
    isTrusted: (KeyFingerprint) -> Boolean,
    dispatcher: CoroutineDispatcher,
): ListeningServer = onPreferredPort(port) {
    TlsServer(InetSocketAddress(it), identity, isTrusted, dispatcher)
}

internal actual suspend fun connectTls(
    address: PeerAddress,
    identity: DeviceIdentity,
    trustedPeer: KeyFingerprint?,
    dispatcher: CoroutineDispatcher,
    timeout: Duration,
): ConnectionResult = TlsClient(identity, dispatcher, timeout)
    .connect(InetSocketAddress(address.host, address.port), trustedPeer)
