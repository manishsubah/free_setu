package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.ListenerEvent
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.SafeFileName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.time.Duration.Companion.seconds

class TlsPeerTest {

    private val phone = createSelfSignedIdentity()
    private val laptop = createSelfSignedIdentity()

    @Test
    fun devicesConnectOnlyAfterBothUsersAcceptTheKeys() = socketTest {
        val acceptedByLaptop = ConcurrentHashMap.newKeySet<KeyFingerprint>()
        val events = Channel<ListenerEvent>(Channel.UNLIMITED)
        val listening = launch {
            TlsPeerListener(Dispatchers.IO, NoSink, port = 0) { laptop }
                .listen(acceptedByLaptop::contains) { false }.collect(events::send)
        }
        val port = assertIs<ListenerEvent.Ready>(events.receive()).let {
            assertEquals(laptop.fingerprint, it.ownKey)
            portOf(it)
        }
        val address = PeerAddress("127.0.0.1", port)
        val connector = TlsPeerConnector(Dispatchers.IO) { phone }

        assertEquals(ConnectOutcome.UntrustedPeer(laptop.fingerprint), connector.connect(address, trustedPeer = null))

        assertEquals(ConnectOutcome.NotAcceptedByPeer, connector.connect(address, laptop.fingerprint))
        assertEquals(ListenerEvent.Refused(phone.fingerprint), events.receive())

        acceptedByLaptop += phone.fingerprint
        assertEquals(ConnectOutcome.Connected(laptop.fingerprint), connector.connect(address, laptop.fingerprint))
        assertEquals(ListenerEvent.Connected(phone.fingerprint), events.receive())

        listening.cancelAndJoin()
        assertEquals(ConnectOutcome.Unreachable, connector.connect(address, laptop.fingerprint))
    }

    @Test
    fun usesAnotherPortWhenThePreferredOneIsBusy() = socketTest {
        ServerSocket(0).use { busy ->
            val events = Channel<ListenerEvent>(Channel.UNLIMITED)
            val listening = launch {
                TlsPeerListener(Dispatchers.IO, NoSink, busy.localPort) { laptop }
                    .listen(isTrusted = { false }, shouldAccept = { false }).collect(events::send)
            }
            assertNotEquals(busy.localPort, portOf(assertIs<ListenerEvent.Ready>(events.receive())))
            listening.cancelAndJoin()
        }
    }

    private object NoSink : FileSink {
        override fun hasSpaceFor(size: Long) = false
        override fun create(name: SafeFileName) = error("Nothing may be saved")
    }

    private fun portOf(ready: ListenerEvent.Ready) =
        ready.addresses.firstOrNull()?.port ?: error("This test needs the computer to be on a network")

    private fun socketTest(block: suspend CoroutineScope.() -> Unit) = runBlocking {
        withContext(Dispatchers.IO) { withTimeout(20.seconds, block) }
    }
}
