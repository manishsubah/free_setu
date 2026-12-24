package com.manishsubah.freesetu.core.domain

import kotlinx.coroutines.flow.Flow

/** The devices this one has paired with. Only these may connect without asking the user. */
interface PairedDevices {
    /** Emits the whole list, sorted by name, and again after every change. */
    fun all(): Flow<List<PairedDevice>>

    /**
     * Replaces the saved device with the same key, so pairing again only updates its name and address.
     *
     * Returns false when it could not be saved.
     */
    suspend fun save(device: PairedDevice): Boolean

    /**
     * Forgets the device, so it can no longer connect. The other device is not told, because it may be switched off.
     *
     * Returns false when the change could not be saved.
     */
    suspend fun remove(key: KeyFingerprint): Boolean
}

/**
 * [key] says who the device is. [name] is only shown to the user, because any device can use any name.
 *
 * [address] is where it was while pairing, or null when that is not known. Searching may find a newer one.
 */
data class PairedDevice(
    val key: KeyFingerprint,
    val name: String,
    val kind: DeviceKind,
    val address: PeerAddress? = null,
)

enum class DeviceKind { Phone, Laptop }
