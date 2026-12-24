package com.manishsubah.freesetu.core.network.discovery

import java.io.IOException
import java.net.InetAddress
import javax.jmdns.JmDNS
import javax.jmdns.ServiceInfo
import javax.jmdns.impl.DNSStatefulObject
import kotlin.concurrent.thread
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Java has no discovery of its own, so this uses the JmDNS library. */
class JmDnsAnnouncer(
    private val ioDispatcher: CoroutineDispatcher,
    private val retryDelay: Duration = 10.seconds,
    private val createDns: (InetAddress, String) -> JmDNS = JmDNS::create,
) : ServiceAnnouncer {

    override suspend fun announce(service: AnnouncedService, addresses: List<String>) = withContext(ioDispatcher) {
        // JmDNS works on one network, and a laptop can be on Wi-Fi and cable at the same time.
        addresses.forEach { launch { keepAnnouncing(service, it) } }
    }

    private suspend fun keepAnnouncing(service: AnnouncedService, address: String) {
        while (true) {
            try {
                announceOn(address, service)
            } catch (_: IOException) {
                // A network that has just come up may not be ready yet.
                delay(retryDelay)
            }
        }
    }

    private suspend fun announceOn(address: String, service: AnnouncedService) {
        // Without a name, JmDNS tells everyone the name of this computer.
        val dns = createDns(InetAddress.getByName(address), service.name)
        closingEvenAtExit(dns) {
            dns.registerService(
                ServiceInfo.create("${service.type}.local.", service.name, service.port, 0, 0, service.properties),
            )
            waitUntilItStops(dns)
        }
    }

    /**
     * When sending fails once, JmDNS stops for good and tells only its own log. That happens on every new Mac, because
     * macOS blocks the app until the user allows it to use the local network.
     */
    private suspend fun waitUntilItStops(dns: JmDNS) {
        do delay(retryDelay) while ((dns as DNSStatefulObject).isAnnounced)
    }

    /** Closing tells the others that the service is gone. Otherwise they would show it for up to an hour. */
    private suspend fun closingEvenAtExit(dns: JmDNS, block: suspend () -> Unit) {
        // Lazy, so the second caller waits for the first one. The app must not exit in the middle of the goodbye.
        val goodbye = lazy { dns.close() }
        val atExit = thread(start = false) { goodbye.value }
        Runtime.getRuntime().addShutdownHook(atExit)
        try {
            block()
        } finally {
            goodbye.value
            try {
                Runtime.getRuntime().removeShutdownHook(atExit)
            } catch (_: IllegalStateException) {
                // The app is already closing.
            }
        }
    }
}
