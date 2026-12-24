package com.manishsubah.freesetu.core.network.discovery

import com.manishsubah.freesetu.core.domain.PairingDiscovery
import com.manishsubah.freesetu.core.domain.WaitingLaptops
import kotlinx.coroutines.flow.Flow

class NsdPairingDiscovery(private val nsd: NsdSearch) : PairingDiscovery {

    override fun waitingLaptops(): Flow<WaitingLaptops> =
        nsd.search(PAIRING_TYPE, notAllowed = WaitingLaptops.NotAllowed) { WaitingLaptops.Found(findWaitingLaptops(it)) }
}
