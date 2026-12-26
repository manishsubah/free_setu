package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.domain.IncomingFile
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.ListenerEvent
import com.manishsubah.freesetu.core.domain.OpenFile
import com.manishsubah.freesetu.core.domain.PartialFileId
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.SafeFileName
import com.manishsubah.freesetu.core.domain.SendEvent
import com.manishsubah.freesetu.core.domain.SendOutcome
import com.manishsubah.freesetu.core.domain.SendProblem
import com.manishsubah.freesetu.core.domain.SentFile
import com.manishsubah.freesetu.core.network.discovery.AnnouncedService
import com.manishsubah.freesetu.core.network.discovery.ServiceAnnouncer
import com.manishsubah.freesetu.core.network.transfer.TlsFileSender
import java.net.ServerSocket
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

class TlsPeerTest {

    private val phone = createSelfSignedIdentity()
    private val laptop = createSelfSignedIdentity()

    @Test
    fun devicesConnectOnlyWhileBothHaveSavedTheOther() = socketTest {
        val savedOnLaptop = MutableStateFlow(emptySet<KeyFingerprint>())
        val events = Channel<ListenerEvent>(Channel.UNLIMITED)
        val listening = launch {
            TlsPeerListener(Dispatchers.IO, NoSink, announcer, freeLoopbackPort()) { laptop }
                .listen(savedOnLaptop) { false }.collect(events::send)
        }
        val address = PeerAddress("127.0.0.1", assertIs<ListenerEvent.Ready>(events.receive()).port)
        val connector = TlsPeerConnector(Dispatchers.IO) { phone }

        assertEquals(ConnectOutcome.UntrustedPeer(laptop.fingerprint), connector.connect(address, trustedPeer = null))

        assertEquals(ConnectOutcome.NotAcceptedByPeer, connector.connect(address, laptop.fingerprint))

        savedOnLaptop.value = setOf(phone.fingerprint)
        assertEquals(ConnectOutcome.Connected(laptop.fingerprint), connector.connect(address, laptop.fingerprint))

        savedOnLaptop.value = emptySet()
        assertEquals(ConnectOutcome.NotAcceptedByPeer, connector.connect(address, laptop.fingerprint))

        listening.cancelAndJoin()
        assertEquals(ConnectOutcome.Unreachable, connector.connect(address, laptop.fingerprint))
    }

    @Test
    fun usesAnotherPortWhenThePreferredOneIsBusy() = socketTest {
        ServerSocket(0).use { busy ->
            val events = Channel<ListenerEvent>(Channel.UNLIMITED)
            val listening = launch {
                TlsPeerListener(Dispatchers.IO, NoSink, announcer, busy.localPort) { laptop }
                    .listen(MutableStateFlow(emptySet()), shouldAccept = { false }).collect(events::send)
            }
            assertNotEquals(busy.localPort, assertIs<ListenerEvent.Ready>(events.receive()).port)
            listening.cancelAndJoin()
        }
    }

    /** Pairing tells it to the other device, so an old port would be worse than none. */
    @Test
    fun knowsItsPortOnlyWhileItListens() = socketTest {
        val listener = TlsPeerListener(Dispatchers.IO, NoSink, announcer, freeLoopbackPort()) { laptop }
        assertNull(listener.openPort)
        val events = Channel<ListenerEvent>(Channel.UNLIMITED)
        val listening = launch { listener.listen(MutableStateFlow(emptySet())) { false }.collect(events::send) }
        assertEquals(assertIs<ListenerEvent.Ready>(events.receive()).port, listener.openPort)
        listening.cancelAndJoin()
        assertNull(listener.openPort)
    }

    @Test
    fun cancelReceivingStopsTheTransfer() = socketTest {
        val listener = TlsPeerListener(Dispatchers.IO, ForgetfulSink, announcer, freeLoopbackPort()) { laptop }
        val events = Channel<ListenerEvent>(Channel.UNLIMITED)
        val listening = launch { listener.listen(MutableStateFlow(setOf(phone.fingerprint))) { true }.collect(events::send) }
        val address = PeerAddress("127.0.0.1", assertIs<ListenerEvent.Ready>(events.receive()).port)
        val endless = FileSource {
            object : OpenFile {
                override val name = "endless"
                override val size = Long.MAX_VALUE
                override fun read(buffer: ByteArray) = buffer.size
                override fun close() = Unit
            }
        }
        val sending = async {
            TlsFileSender(TlsPeerConnector(Dispatchers.IO) { phone }, Dispatchers.IO)
                .send(listOf(address), laptop.fingerprint, listOf(endless)).last()
        }
        while (events.receive() !is ListenerEvent.Receiving) continue
        listener.cancelReceiving()
        val cancelled = SentFile("endless", SendProblem.CancelledByReceiver)
        assertEquals(SendEvent.Finished(SendOutcome.Done(listOf(cancelled))), sending.await())
        listening.cancelAndJoin()
    }

    /** On Android 17, nobody could connect before the user allows it. */
    @Test
    fun waitsUntilTheLocalNetworkIsAllowed() = socketTest {
        val isAllowed = MutableStateFlow(false)
        val events = Channel<ListenerEvent>(Channel.UNLIMITED)
        val listening = launch {
            TlsPeerListener(Dispatchers.IO, NoSink, announcer, freeLoopbackPort(), access = isAllowed) { laptop }
                .listen(MutableStateFlow(emptySet()), shouldAccept = { false }).collect(events::send)
        }
        assertEquals(ListenerEvent.NotAllowed, events.receive())
        assertNull(withTimeoutOrNull(200.milliseconds) { events.receive() })
        isAllowed.value = true
        assertIs<ListenerEvent.Ready>(events.receive())
        listening.cancelAndJoin()
    }

    @Test
    fun announcesItselfOnEveryNetworkItJoins() = socketTest {
        val addresses = MutableStateFlow(listOf("192.168.1.5"))
        val events = Channel<ListenerEvent>(Channel.UNLIMITED)
        val listening = launch {
            TlsPeerListener(Dispatchers.IO, NoSink, announcer, freeLoopbackPort(), watchAddresses = { addresses }) { laptop }
                .listen(MutableStateFlow(emptySet()), shouldAccept = { false }).collect(events::send)
        }
        val port = assertIs<ListenerEvent.Ready>(events.receive()).port
        assertEquals(ListenerEvent.NetworkChanged(isOnNetwork = true), events.receive())
        val first = announcer.started.receive()
        assertEquals(listOf("192.168.1.5"), first.addresses)
        assertEquals(port, first.service.port)

        addresses.value = emptyList()
        assertEquals(first, announcer.stopped.receive())
        assertEquals(ListenerEvent.NetworkChanged(isOnNetwork = false), events.receive())

        addresses.value = listOf("10.0.0.7")
        assertEquals(ListenerEvent.NetworkChanged(isOnNetwork = true), events.receive())
        val second = announcer.started.receive()
        assertEquals(listOf("10.0.0.7"), second.addresses)
        // Otherwise somebody who has seen both networks would know that this is the same device.
        assertNotEquals(first.service.name, second.service.name)
        assertNotEquals(first.service.properties, second.service.properties)

        listening.cancelAndJoin()
        assertEquals(second, announcer.stopped.receive())
        assertNull(announcer.started.tryReceive().getOrNull())
    }

    private object ForgetfulSink : FileSink {
        override fun hasSpaceFor(size: Long) = true

        override fun create(name: SafeFileName) = object : IncomingFile {
            override val id = PartialFileId(name.value)
            override fun keep() = Unit
            override fun write(buffer: ByteArray, count: Int) = Unit
            override fun finish() = name
            override fun close() = Unit
        }
    }

    private data class Announcement(val service: AnnouncedService, val addresses: List<String>)

    private val announcer = object : ServiceAnnouncer {
        val started = Channel<Announcement>(Channel.UNLIMITED)
        val stopped = Channel<Announcement>(Channel.UNLIMITED)

        override suspend fun announce(service: AnnouncedService, addresses: List<String>) {
            val announcement = Announcement(service, addresses)
            started.trySend(announcement)
            try {
                awaitCancellation()
            } finally {
                stopped.trySend(announcement)
            }
        }
    }

    private object NoSink : FileSink {
        override fun hasSpaceFor(size: Long) = false
        override fun create(name: SafeFileName) = error("Nothing may be saved")
    }

    private fun socketTest(block: suspend CoroutineScope.() -> Unit) = runBlocking {
        withContext(Dispatchers.IO) { withTimeout(20.seconds, block) }
    }
}
