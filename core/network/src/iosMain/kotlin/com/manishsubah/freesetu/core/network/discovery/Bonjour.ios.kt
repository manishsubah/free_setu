@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.manishsubah.freesetu.core.network.discovery

import com.manishsubah.freesetu.core.domain.DeviceDiscovery
import com.manishsubah.freesetu.core.domain.Nearby
import com.manishsubah.freesetu.core.domain.PairingDiscovery
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.WaitingDevices
import kotlinx.cinterop.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import platform.Foundation.*
import platform.darwin.NSObject
import platform.posix.*

private const val MAX_SERVICES = 32
private const val DOMAIN = "local."

class BonjourAnnouncer : ServiceAnnouncer {
    override suspend fun announce(service: AnnouncedService, addresses: List<String>): Unit = withContext(Dispatchers.Main) {
        val record = service.properties.entries.associate { (key, value) -> (key as Any?) to value.encodeToByteArray().toData() }
        val published = NSNetService(DOMAIN, "${service.type}.", service.name, service.port)
        published.setTXTRecordData(NSNetService.dataFromTXTRecordDictionary(record))
        published.publishWithOptions(NSNetServiceNoAutoRename)
        try {
            awaitCancellation()
        } finally {
            published.stop()
        }
    }
}

fun iosDeviceDiscovery(): DeviceDiscovery = DeviceDiscovery { keys ->
    browse(RECEIVER_TYPE).map { Nearby.Found(findReceivers(it, keys)) }
}

fun iosPairingDiscovery(): PairingDiscovery = PairingDiscovery {
    browse(PAIRING_TYPE).map { WaitingDevices.Found(findWaitingDevices(it)) }
}

private fun browse(type: String): Flow<List<FoundService>> = callbackFlow {
    val browser = NSNetServiceBrowser()
    val delegate = ServiceSearch { trySend(it) }
    trySend(emptyList())
    browser.delegate = delegate
    browser.searchForServicesOfType("$type.", DOMAIN)
    awaitClose {
        browser.delegate = null
        browser.stop()
        delegate.stop()
    }
}.buffer(Channel.CONFLATED).flowOn(Dispatchers.Main)

private class ServiceSearch(private val update: (List<FoundService>) -> Unit) :
    NSObject(), NSNetServiceBrowserDelegateProtocol, NSNetServiceDelegateProtocol {

    private val pending = mutableMapOf<String, NSNetService>()
    private val found = mutableMapOf<String, FoundService>()

    @ObjCSignatureOverride
    override fun netServiceBrowser(browser: NSNetServiceBrowser, didFindService: NSNetService, moreComing: Boolean) {
        val name = didFindService.name()
        if (name in pending || pending.size >= MAX_SERVICES) return
        pending[name] = didFindService
        didFindService.delegate = this
        didFindService.resolveWithTimeout(5.0)
    }

    @ObjCSignatureOverride
    override fun netServiceBrowser(browser: NSNetServiceBrowser, didRemoveService: NSNetService, moreComing: Boolean) {
        val name = didRemoveService.name()
        pending.remove(name)?.stop()
        if (found.remove(name) != null) update(found.values.toList())
    }

    override fun netServiceDidResolveAddress(sender: NSNetService) {
        val name = sender.name()
        if (pending[name] != sender) return
        val port = sender.port().toInt()
        if (port !in 1..65535) return
        val addresses = sender.addresses().orEmpty().filterIsInstance<NSData>()
            .mapNotNull { it.ipv4()?.let { host -> PeerAddress(host, port) } }
        val properties = sender.TXTRecordData()?.let { data ->
            NSNetService.dictionaryFromTXTRecordData(data).entries.mapNotNull { (key, value) ->
                if (key is String && value is NSData && value.length <= 255u) {
                    key to value.bytes?.readBytes(value.length.toInt())?.decodeToString().orEmpty()
                } else null
            }.toMap()
        }.orEmpty()
        found[name] = FoundService(addresses, properties)
        update(found.values.toList())
    }

    fun stop() {
        pending.values.forEach {
            it.delegate = null
            it.stop()
        }
        pending.clear()
    }
}

private fun ByteArray.toData(): NSData = usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }

private fun NSData.ipv4(): String? = memScoped {
    if (length < sizeOf<sockaddr_in>().toULong()) return@memScoped null
    val address = bytes?.reinterpret<sockaddr>() ?: return@memScoped null
    if (address.pointed.sa_family.toInt() != AF_INET) return@memScoped null
    val host = allocArray<kotlinx.cinterop.ByteVar>(NI_MAXHOST)
    if (getnameinfo(address, sizeOf<sockaddr_in>().toUInt(), host, NI_MAXHOST.toUInt(), null, 0u, NI_NUMERICHOST) == 0) {
        host.toKString()
    } else null
}
