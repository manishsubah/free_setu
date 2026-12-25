package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.network.transfer.TlsFileSender
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.net.InetSocketAddress
import kotlin.test.assertIs

/** A phone and a laptop that already trust each other, connected by real TLS on this device. */
internal class TlsFixture {
    val laptop = newTestIdentity()
    val phone = newTestIdentity()
    val stranger = newTestIdentity()

    fun sender(from: DeviceIdentity = phone, idleTimeout: Duration = 10.seconds) =
        TlsFileSender(TlsPeerConnector(Dispatchers.IO) { from }, Dispatchers.IO, idleTimeout)

    /** Connects as the phone, but leaves every message to the test. */
    suspend fun connect(address: PeerAddress): SecureConnection =
        connectWithoutGreeting(address).also { it.greetAsClient() }

    suspend fun connectWithoutGreeting(address: PeerAddress): SecureConnection {
        val result = TlsClient(phone, Dispatchers.IO)
            .connect(InetSocketAddress(address.host, address.port), laptop.fingerprint)
        return assertIs<ConnectionResult.Connected>(result).connection
    }

    suspend fun withServer(
        onConnection: suspend (SecureConnection) -> Unit,
        host: DeviceIdentity = laptop,
        guest: DeviceIdentity = phone,
        test: suspend (PeerAddress) -> Unit,
    ) = coroutineScope {
        val server = TlsServer(
            address = InetSocketAddress("127.0.0.1", 0),
            identity = host,
            isTrusted = { it == guest.fingerprint },
            ioDispatcher = Dispatchers.IO,
        )
        val serving = launch { server.serve(onConnection) }
        try {
            test(PeerAddress("127.0.0.1", server.port))
        } finally {
            serving.cancelAndJoin()
        }
    }
}
