package com.manishsubah.freesetu.core.network.discovery

import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PeerAddress

/** Trying an address that does not answer takes 10 seconds. */
private const val MAX_ADDRESSES_PER_DEVICE = 3

/** What somebody on the network announces. Nothing in it is checked yet. */
internal data class FoundService(val addresses: List<PeerAddress>, val properties: Map<String, String>)

/**
 * Where the devices with these [keys] say they are. Several services can claim to be the same device, and only the
 * key check of the connection can tell which one is real. So all of them are kept, up to a limit.
 */
internal fun findReceivers(
    services: Collection<FoundService>,
    keys: Set<KeyFingerprint>,
): Map<KeyFingerprint, List<PeerAddress>> = services
    .flatMap { service ->
        val addresses = service.addresses.filter(::isLocal)
        // First the addresses, because calculating the id takes more time.
        if (addresses.isEmpty()) return@flatMap emptyList()
        val key = announcedKey(service.properties, keys) ?: return@flatMap emptyList()
        addresses.map { key to it }
    }
    .groupBy({ (key, _) -> key }, { (_, address) -> address })
    .mapValues { (_, addresses) -> addresses.distinct().take(MAX_ADDRESSES_PER_DEVICE) }

/** Check the numeric address without resolving a name. */
internal fun isLocal(address: PeerAddress): Boolean =
    PeerAddress.parse(address.toString()) == address && PeerAddress.isPrivate(address.host)
