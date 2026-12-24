package com.manishsubah.freesetu.core.network.discovery

import java.net.InetAddress
import javax.jmdns.JmDNS
import javax.jmdns.ServiceInfo
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Java has no discovery of its own, so this uses the JmDNS library. */
class JmDnsAnnouncer(
    private val ioDispatcher: CoroutineDispatcher,
    retryDelay: Duration = 10.seconds,
    createDns: (InetAddress, String) -> JmDNS = JmDNS::create,
) : ServiceAnnouncer {

    private val connection = JmDnsConnection(retryDelay, createDns)

    override suspend fun announce(service: AnnouncedService, addresses: List<String>) = withContext(ioDispatcher) {
        // JmDNS works on one network, and a laptop can be on Wi-Fi and cable at the same time.
        addresses.forEach { address ->
            launch {
                connection.keepOpen(address, service.name) { dns ->
                    dns.registerService(
                        ServiceInfo.create("${service.type}.local.", service.name, service.port, 0, 0, service.properties),
                    )
                }
            }
        }
    }
}
