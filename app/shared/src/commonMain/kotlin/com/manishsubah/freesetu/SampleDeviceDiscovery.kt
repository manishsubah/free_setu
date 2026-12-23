package com.manishsubah.freesetu

import com.manishsubah.freesetu.core.domain.DeviceDiscovery
import com.manishsubah.freesetu.core.domain.NearbyDevice
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.time.Duration.Companion.seconds

/** Pretends to find [devices], so the screen can be built first. Phase 6 replaces it with a real search. */
class SampleDeviceDiscovery(private val devices: List<NearbyDevice>) : DeviceDiscovery {
    override fun nearbyDevices(): Flow<List<NearbyDevice>> = flow {
        delay(1.seconds)
        emit(devices)
    }
}
