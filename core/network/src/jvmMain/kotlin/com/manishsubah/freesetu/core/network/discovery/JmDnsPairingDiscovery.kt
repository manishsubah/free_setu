package com.manishsubah.freesetu.core.network.discovery

import com.manishsubah.freesetu.core.domain.PairingDiscovery
import com.manishsubah.freesetu.core.domain.WaitingDevices
import kotlinx.coroutines.flow.Flow

class JmDnsPairingDiscovery(private val dns: JmDnsSearch) : PairingDiscovery {

    override fun waitingDevices(): Flow<WaitingDevices> =
        dns.search(PAIRING_TYPE) { WaitingDevices.Found(findWaitingDevices(it)) }
}
