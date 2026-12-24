package com.manishsubah.freesetu.core.network.discovery

import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.network.randomHex
import com.manishsubah.freesetu.core.network.tls.watchLocalAddresses
import java.net.InetAddress
import javax.jmdns.JmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceInfo
import javax.jmdns.ServiceListener
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Somebody could announce thousands of services to keep this computer busy. */
private const val MAX_SERVICES = 50

private const val RANDOM_BYTES_IN_NAME = 4

/** By default, JmDNS would block its only thread for 6 seconds while it waits for one answer. */
private const val DO_NOT_WAIT_MILLIS = 1L

/** Searches with JmDNS on every network of this computer. */
class JmDnsSearch(
    private val ioDispatcher: CoroutineDispatcher,
    retryDelay: Duration = 10.seconds,
    private val watchAddresses: () -> Flow<List<String>> = ::watchLocalAddresses,
    createDns: (InetAddress, String) -> JmDNS = JmDNS::create,
) {
    private val connection = JmDnsConnection(retryDelay, createDns)

    private data class ServiceId(val network: String, val name: String)

    /** Emits what [read] makes of the services of this [type], now and after every change. */
    internal fun <T> search(type: String, read: (Collection<FoundService>) -> T): Flow<T> =
        services(type).map(read).distinctUntilChanged().flowOn(ioDispatcher)

    private fun services(type: String): Flow<Collection<FoundService>> = channelFlow {
        watchAddresses().collectLatest { networks ->
            val services = MutableStateFlow(emptyMap<ServiceId, FoundService>())
            coroutineScope {
                launch { services.collect { send(it.values) } }
                networks.forEach { launch { search(type, it, services) } }
            }
        }
    }

    private suspend fun search(
        type: String,
        network: String,
        services: MutableStateFlow<Map<ServiceId, FoundService>>,
    ) = connection.keepOpen(
        address = network,
        hostName = SERVICE_NAME_START + randomHex(RANDOM_BYTES_IN_NAME),
        onStop = { services.update { found -> found.filterKeys { it.network != network } } },
    ) { dns -> dns.addServiceListener("$type.local.", Listener(network, services)) }

    private class Listener(
        private val network: String,
        private val services: MutableStateFlow<Map<ServiceId, FoundService>>,
    ) : ServiceListener {

        /** The first message has only the name. */
        override fun serviceAdded(event: ServiceEvent) {
            services.update { found ->
                if (found.size < MAX_SERVICES) found + (event.id() to FoundService(emptyList(), emptyMap())) else found
            }
            event.dns.requestServiceInfo(event.type, event.name, DO_NOT_WAIT_MILLIS)
        }

        /** Comes again when more details arrive, and sometimes once more after the service has been removed. */
        override fun serviceResolved(event: ServiceEvent) = services.update { found ->
            if (event.id() in found) found + (event.id() to event.info.toFoundService()) else found
        }

        override fun serviceRemoved(event: ServiceEvent) = services.update { it - event.id() }

        private fun ServiceEvent.id() = ServiceId(network, name)

        private fun ServiceInfo.toFoundService() = FoundService(
            addresses = inet4Addresses.mapNotNull { address -> address.hostAddress?.let { PeerAddress(it, port) } },
            properties = propertyNames.toList().associateWith { getPropertyString(it).orEmpty() },
        )
    }
}
