package com.manishsubah.freesetu.core.network.discovery

import java.io.IOException
import java.net.InetAddress
import javax.jmdns.JmDNS
import javax.jmdns.impl.DNSStatefulObject
import kotlin.concurrent.thread
import kotlin.time.Duration
import kotlinx.coroutines.delay

/** Keeps JmDNS running on one network. Announcing and searching both need this. */
internal class JmDnsConnection(
    private val retryDelay: Duration,
    private val createDns: (InetAddress, String) -> JmDNS,
) {
    /**
     * Calls [onStart] now, and again each time JmDNS had to be started again. [onStop] comes in between, because JmDNS
     * does not always report that the services it knew are gone.
     *
     * JmDNS shows [hostName] to everyone. Without one, it would use the name of this computer.
     */
    suspend fun keepOpen(address: String, hostName: String, onStop: () -> Unit = {}, onStart: (JmDNS) -> Unit) {
        while (true) {
            try {
                closingEvenAtExit(createDns(InetAddress.getByName(address), hostName)) { dns ->
                    onStart(dns)
                    waitUntilItStops(dns)
                }
                onStop()
            } catch (_: IOException) {
                // A network that has just come up may not be ready yet.
                delay(retryDelay)
            }
        }
    }

    /**
     * When sending fails once, JmDNS stops for good and tells only its own log. That happens on every new Mac, because
     * macOS blocks the app until the user allows it to use the local network.
     */
    private suspend fun waitUntilItStops(dns: JmDNS) {
        do delay(retryDelay) while ((dns as DNSStatefulObject).isAnnounced)
    }

    /** Closing tells the others that a service is gone. Otherwise they would show it for up to an hour. */
    private suspend fun closingEvenAtExit(dns: JmDNS, block: suspend (JmDNS) -> Unit) {
        // Lazy, so the second caller waits for the first one. The app must not exit in the middle of the goodbye.
        val goodbye = lazy { dns.close() }
        val atExit = thread(start = false) { goodbye.value }
        Runtime.getRuntime().addShutdownHook(atExit)
        try {
            block(dns)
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
