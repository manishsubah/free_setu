package com.manishsubah.freesetu.core.domain

import kotlinx.coroutines.flow.Flow

/** Finds laptops on this network that wait for a phone to pair with. */
fun interface PairingDiscovery {
    /** Searches while the flow is collected. */
    fun waitingLaptops(): Flow<WaitingLaptops>
}

sealed interface WaitingLaptops {
    /** The user must first allow this app to use the local network. */
    data object NotAllowed : WaitingLaptops
    data class Found(val laptops: List<WaitingLaptop>) : WaitingLaptops
}

/** Anyone can use any [name]. Only comparing the codes shows that this is really the laptop of the user. */
data class WaitingLaptop(val name: DeviceName, val address: PeerAddress)
