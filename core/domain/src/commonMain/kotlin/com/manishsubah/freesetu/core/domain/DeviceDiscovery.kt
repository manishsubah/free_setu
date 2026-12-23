package com.manishsubah.freesetu.core.domain

import kotlinx.coroutines.flow.Flow

/** Finds other devices that run this app on the same network. */
interface DeviceDiscovery {
    /** Searches while the flow is collected, and emits the whole list again after every change. */
    fun nearbyDevices(): Flow<List<NearbyDevice>>
}

data class NearbyDevice(val id: String, val name: String, val kind: DeviceKind)

enum class DeviceKind { Phone, Laptop }
