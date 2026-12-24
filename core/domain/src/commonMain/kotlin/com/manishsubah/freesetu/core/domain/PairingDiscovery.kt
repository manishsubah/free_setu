package com.manishsubah.freesetu.core.domain

import kotlinx.coroutines.flow.Flow

/** Finds devices on this network that wait for another one to pair with. */
fun interface PairingDiscovery {
    /** Searches while the flow is collected. */
    fun waitingDevices(): Flow<WaitingDevices>
}

sealed interface WaitingDevices {
    /** The user must first allow this app to use the local network. */
    data object NotAllowed : WaitingDevices
    data class Found(val devices: List<WaitingDevice>) : WaitingDevices
}

/** Anyone can use any [name]. Only comparing the codes shows that this is really the device of the user. */
data class WaitingDevice(val name: DeviceName, val address: PeerAddress)
