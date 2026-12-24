package com.manishsubah.freesetu.core.network.discovery

import com.manishsubah.freesetu.core.domain.DeviceDiscovery
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.Nearby
import kotlinx.coroutines.flow.Flow

class NsdDeviceDiscovery(private val nsd: NsdSearch) : DeviceDiscovery {

    override fun nearby(keys: Set<KeyFingerprint>): Flow<Nearby> =
        nsd.search(RECEIVER_TYPE, notAllowed = Nearby.NotAllowed) { Nearby.Found(findReceivers(it, keys)) }
}
