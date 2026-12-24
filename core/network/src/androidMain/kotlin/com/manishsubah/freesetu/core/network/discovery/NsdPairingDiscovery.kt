package com.manishsubah.freesetu.core.network.discovery

import com.manishsubah.freesetu.core.domain.PairingDiscovery
import com.manishsubah.freesetu.core.domain.WaitingDevices
import kotlinx.coroutines.flow.Flow

class NsdPairingDiscovery(private val nsd: NsdSearch) : PairingDiscovery {

    override fun waitingDevices(): Flow<WaitingDevices> =
        nsd.search(PAIRING_TYPE, notAllowed = WaitingDevices.NotAllowed) { WaitingDevices.Found(findWaitingDevices(it)) }
}
