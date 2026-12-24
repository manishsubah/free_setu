package com.manishsubah.freesetu.core.network.discovery

import com.manishsubah.freesetu.core.network.randomHex
import com.manishsubah.freesetu.core.network.tls.localAddresses
import java.io.IOException
import java.net.InetAddress
import javax.jmdns.JmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceInfo
import javax.jmdns.ServiceListener
import javax.jmdns.impl.DNSOutgoing
import javax.jmdns.impl.JmDNSImpl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue

/** Needs a real network, because macOS does not deliver multicast on the loopback one. Skipped without a network. */
class JmDnsAnnouncerTest {

    /** Random, so tests on two computers in the same network do not disturb each other. */
    private val run = randomHex(3)
    private val service = AnnouncedService("_fstest-$run._tcp", "freesetu-$run", 48620, mapOf("v" to "1", "id" to "ab"))
    private val announcer = JmDnsAnnouncer(Dispatchers.IO)

    @Test
    fun anotherProgramFindsTheServiceUntilItIsCancelled() = networkTest {
        val address = localAddresses().firstOrNull()
        assumeTrue("No network", address != null)
        JmDNS.create(InetAddress.getByName(address), "finder-$run").use { finder ->
            val found = Channel<ServiceInfo>(Channel.UNLIMITED)
            val lost = Channel<String>(Channel.UNLIMITED)
            finder.addServiceListener("${service.type}.local.", object : ServiceListener {
                override fun serviceAdded(event: ServiceEvent) = finder.requestServiceInfo(event.type, event.name)
                override fun serviceResolved(event: ServiceEvent) { found.trySend(event.info) }
                override fun serviceRemoved(event: ServiceEvent) { lost.trySend(event.name) }
            })
            val announcing = launch { announcer.announce(service, listOfNotNull(address)) }

            // JmDNS reports a service as soon as the first part of it arrives. The properties can come later.
            val info = found.receiveAsFlow().first { it.getPropertyString("v") != null }
            assertEquals(service.name, info.name)
            assertEquals(48620, info.port)
            assertEquals("1", info.getPropertyString("v"))
            assertEquals("ab", info.getPropertyString("id"))
            assertEquals(listOf(address), info.inet4Addresses.map { it.hostAddress })
            // By default it would be the name of this computer, which often contains the name of a person.
            assertEquals("${service.name}.local.", info.server)

            announcing.cancelAndJoin()
            assertEquals(service.name, lost.receive())
        }
    }

    /** The Wi-Fi may be gone again before the announcement starts. */
    @Test
    fun anAddressThatDoesNotWorkIsNotAnError() = networkTest {
        val announcing = launch { announcer.announce(service, listOf("192.0.2.1")) }
        delay(500)
        assertTrue(announcing.isActive)
        announcing.cancelAndJoin()
    }

    /** macOS refuses to send until the user allows it, and JmDNS then stops without telling us. */
    @Test
    fun startsAgainWhenTheSystemDidNotAllowSending() = networkTest {
        val created = Channel<JmDNS>(Channel.UNLIMITED)
        val blocked = JmDnsAnnouncer(Dispatchers.IO, retryDelay = 2.seconds) { address, name ->
            BlockedDns(address, name).also(created::trySend)
        }
        val announcing = launch { blocked.announce(service, listOf("127.0.0.1")) }
        val first = created.receive()
        assertNotSame(first, created.receive())
        announcing.cancelAndJoin()
    }

    private class BlockedDns(address: InetAddress, name: String) : JmDNSImpl(address, name) {
        override fun send(out: DNSOutgoing) = throw IOException("No route to host")
    }

    private fun networkTest(block: suspend CoroutineScope.() -> Unit) = runBlocking {
        withContext(Dispatchers.IO) { withTimeout(40.seconds, block) }
    }
}
