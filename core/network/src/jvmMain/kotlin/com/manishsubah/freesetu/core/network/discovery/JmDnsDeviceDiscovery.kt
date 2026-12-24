package com.manishsubah.freesetu.core.network.discovery

import com.manishsubah.freesetu.core.domain.DeviceDiscovery
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.Nearby
import kotlinx.coroutines.flow.Flow

class JmDnsDeviceDiscovery(private val dns: JmDnsSearch) : DeviceDiscovery {

    override fun nearby(keys: Set<KeyFingerprint>): Flow<Nearby> =
        dns.search(RECEIVER_TYPE) { Nearby.Found(findReceivers(it, keys)) }
}
