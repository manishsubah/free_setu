package com.manishsubah.freesetu.core.network.discovery

import com.manishsubah.freesetu.core.domain.DeviceDiscovery
import com.manishsubah.freesetu.core.domain.DeviceName
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.Nearby
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.WaitingDevice
import com.manishsubah.freesetu.core.domain.WaitingDevices
import com.manishsubah.freesetu.core.network.randomHex
import com.manishsubah.freesetu.core.network.tls.localAddresses
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean
import javax.jmdns.JmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceListener
import javax.jmdns.impl.JmDNSImpl
import javax.jmdns.impl.ServiceEventImpl
import javax.jmdns.impl.ServiceInfoImpl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue

/** Needs a real network, like [JmDnsAnnouncerTest]. The keys are random, so real devices nearby do not disturb it. */
class JmDnsDeviceDiscoveryTest {

    private val phone = KeyFingerprint(randomHex(32))
    private val stranger = KeyFingerprint(randomHex(32))
    private val announcer = JmDnsAnnouncer(Dispatchers.IO)

    @Test
    fun findsOnlyPairedDevicesAndNoticesWhenTheyLeave() = networkTest { network ->
        val strangerIsThere = launch { announce(stranger, 48621, network) }
        val phoneIsThere = launch { announce(phone, 48620, network) }
        val found = discovery(MutableStateFlow(listOf(network))).nearby(setOf(phone)).addresses().stateIn(this)

        assertEquals(mapOf(phone to listOf(PeerAddress(network, 48620))), found.first { it.isNotEmpty() })
        phoneIsThere.cancelAndJoin()
        assertEquals(emptyMap(), found.first { it.isEmpty() })

        launch { announce(phone, 48700, network) }
        assertEquals(mapOf(phone to listOf(PeerAddress(network, 48700))), found.first { it.isNotEmpty() })
        strangerIsThere.cancelAndJoin()
    }

    /** The search for paired devices can still run while the user opens the pairing screen. */
    @Test
    fun findsWaitingDevicesDuringAnotherSearch() = networkTest { network ->
        val waiting = WaitingDevice(checkNotNull(DeviceName.from("Büro 😀 " + randomHex(3))), PeerAddress(network, 40003))
        val announcement = pairingAnnouncement(waiting.name, waiting.address.port, random = randomHex(4))
        val isWaiting = launch { announcer.announce(announcement, listOf(network)) }
        launch { announce(phone, 48620, network) }
        val search = JmDnsSearch(Dispatchers.IO, watchAddresses = { MutableStateFlow(listOf(network)) })

        val paired = JmDnsDeviceDiscovery(search).nearby(setOf(phone)).addresses().stateIn(this)
        val found = JmDnsPairingDiscovery(search).waitingDevices().filterIsInstance<WaitingDevices.Found>().stateIn(this)
        found.first { waiting in it.devices }
        paired.first { it.isNotEmpty() }
        isWaiting.cancelAndJoin()
        found.first { waiting !in it.devices }
    }

    @Test
    fun forgetsWhatItFoundWhenTheNetworkIsGone() = networkTest { network ->
        launch { announce(phone, 48620, network) }
        val networks = MutableStateFlow(listOf(network))
        val found = discovery(networks).nearby(setOf(phone)).addresses().stateIn(this)
        found.first { it.isNotEmpty() }
        networks.value = emptyList()
        found.first { it.isEmpty() }
        networks.value = listOf(network)
        found.first { it.isNotEmpty() }
    }

    /** Otherwise the screen would wait for a first answer. */
    @Test
    fun withoutANetworkNothingIsNearby() = networkTest {
        assertEquals(emptyMap(), discovery(MutableStateFlow(emptyList())).nearby(setOf(phone)).addresses().first())
    }

    /** JmDNS stops for good after the first failure, and does not tell us. */
    @Test
    fun startsAgainWhenTheSystemDidNotAllowSending() = networkTest {
        val created = Channel<JmDNS>(Channel.UNLIMITED)
        val search = JmDnsSearch(
            Dispatchers.IO, retryDelay = 2.seconds, watchAddresses = { MutableStateFlow(listOf("127.0.0.1")) },
        ) { address, name -> BlockedDns(address, name).also(created::trySend) }
        launch { JmDnsDeviceDiscovery(search).nearby(setOf(phone)).collect {} }
        val first = created.receive()
        // By default it would be the name of this computer, which often contains the name of a person.
        assertTrue(first.name.startsWith("freesetu-"), first.name)
        assertNotSame(first, created.receive())
    }

    /** Otherwise a phone that left while JmDNS did not work would stay on the screen. */
    @Test
    fun forgetsWhatItFoundWhenJmDnsStops() = networkTest {
        val found = scriptedDiscovery().nearby(setOf(phone)).addresses().stateIn(this)
        val listener = listeners.receive()
        val phoneEvent = eventFor(phone, "192.168.1.7")
        listener.serviceAdded(phoneEvent)
        listener.serviceResolved(phoneEvent)
        found.first { it.isNotEmpty() }
        isRunning.set(false)
        found.first { it.isEmpty() }
    }

    /** Seen with a real phone: JmDNS sent the last details of the phone after it had said that the phone is gone. */
    @Test
    fun lateDetailsDoNotBringADeviceBack() = networkTest {
        val tablet = KeyFingerprint(randomHex(32))
        val found = scriptedDiscovery().nearby(setOf(phone, tablet)).addresses().stateIn(this)
        val listener = listeners.receive()
        val phoneEvent = eventFor(phone, "192.168.1.7")
        listener.serviceAdded(phoneEvent)
        listener.serviceResolved(phoneEvent)
        found.first { phone in it }

        listener.serviceRemoved(phoneEvent)
        listener.serviceResolved(phoneEvent)
        // The tablet comes last, so when it is there, everything before it has been handled.
        val tabletEvent = eventFor(tablet, "192.168.1.8")
        listener.serviceAdded(tabletEvent)
        listener.serviceResolved(tabletEvent)
        assertEquals(setOf(tablet), found.first { tablet in it }.keys)
    }

    private val listeners = Channel<ServiceListener>(Channel.UNLIMITED)
    private val isRunning = AtomicBoolean(true)
    private lateinit var scriptedDns: JmDNSImpl

    /** The test plays the network: it calls the listener itself, and decides when JmDNS stops. */
    private fun scriptedDiscovery(): DeviceDiscovery {
        val search = JmDnsSearch(
            Dispatchers.IO, retryDelay = 1.seconds, watchAddresses = { MutableStateFlow(listOf("127.0.0.1")) },
        ) { address, name ->
            if (!isRunning.get()) throw IOException("No route to host")
            object : JmDNSImpl(address, name) {
                override fun isAnnounced() = isRunning.get()

                override fun addServiceListener(type: String, listener: ServiceListener) {
                    scriptedDns = this
                    listeners.trySend(listener)
                }
            }
        }
        return JmDnsDeviceDiscovery(search)
    }

    private fun eventFor(key: KeyFingerprint, address: String): ServiceEvent {
        val service = receiverAnnouncement(key, 48620, randomHex(SALT_BYTES))
        val type = "${service.type}.local."
        val info = object : ServiceInfoImpl(type, service.name, "", service.port, 0, 0, false, service.properties) {
            override fun getInet4Addresses() = arrayOf(InetAddress.getByName(address) as Inet4Address)
        }
        return ServiceEventImpl(scriptedDns, type, service.name, info)
    }

    private fun discovery(networks: Flow<List<String>>) =
        JmDnsDeviceDiscovery(JmDnsSearch(Dispatchers.IO, watchAddresses = { networks }))

    private suspend fun announce(key: KeyFingerprint, port: Int, network: String) =
        announcer.announce(receiverAnnouncement(key, port, randomHex(SALT_BYTES)), listOf(network))

    private fun Flow<Nearby>.addresses() = filterIsInstance<Nearby.Found>().map { it.addresses }

    private fun networkTest(block: suspend CoroutineScope.(network: String) -> Unit) = runBlocking {
        val network = localAddresses().firstOrNull()
        assumeTrue("No network", network != null)
        withContext(Dispatchers.IO) {
            withTimeout(40.seconds) {
                block(network.orEmpty())
                // Announcing and searching never end by themselves.
                coroutineContext.cancelChildren()
            }
        }
    }
}
