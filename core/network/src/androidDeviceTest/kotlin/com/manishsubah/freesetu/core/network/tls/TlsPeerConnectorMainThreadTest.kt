package com.manishsubah.freesetu.core.network.tls

import androidx.test.platform.app.InstrumentationRegistry
import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PeerAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

/** Android crashes an app that uses the network on the main thread. Desktop Java does not, so this runs on a device. */
class TlsPeerConnectorMainThreadTest {

    private val laptop = newTestIdentity()
    private val phone = newTestIdentity()

    @Test
    fun everyOutcomeIsSafeToRequestFromTheMainThread() {
        assertEquals(ConnectOutcome.UntrustedPeer(laptop.fingerprint), connectOnMainThread(true, trustedPeer = null))
        assertEquals(ConnectOutcome.NotAcceptedByPeer, connectOnMainThread(false, laptop.fingerprint))
        assertEquals(ConnectOutcome.Connected(laptop.fingerprint), connectOnMainThread(true, laptop.fingerprint))
    }

    private fun connectOnMainThread(laptopAccepts: Boolean, trustedPeer: KeyFingerprint?): ConnectOutcome = runBlocking {
        val server = TlsServer(
            address = InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0),
            identity = laptop,
            isTrusted = { laptopAccepts },
            ioDispatcher = Dispatchers.IO,
        )
        val serving = launch(Dispatchers.IO) { server.serve { it.greetAsServer() } }
        val connector = TlsPeerConnector(Dispatchers.IO) { phone }

        var outcome: Result<ConnectOutcome>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            outcome = runCatching {
                runBlocking {
                    withTimeout(10.seconds) { connector.connect(PeerAddress("127.0.0.1", server.port), trustedPeer) }
                }
            }
        }
        serving.cancelAndJoin()
        checkNotNull(outcome).getOrThrow()
    }
}
