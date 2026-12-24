package com.manishsubah.freesetu.core.domain

import kotlinx.coroutines.flow.Flow

/** Finds paired devices on this network. */
fun interface DeviceDiscovery {
    /**
     * Searches for the devices with these [keys] while the flow is collected.
     *
     * Anyone on the network can give a false answer. So an address is only a place to try, and the key must still be
     * checked during the connection.
     */
    fun nearby(keys: Set<KeyFingerprint>): Flow<Nearby>
}

sealed interface Nearby {
    /** The user must first allow this app to use the local network. */
    data object NotAllowed : Nearby

    /** A device can have several addresses. Some of them may belong to somebody who only pretends to be this device. */
    data class Found(val addresses: Map<KeyFingerprint, List<PeerAddress>>) : Nearby
}
