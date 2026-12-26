package com.manishsubah.freesetu.core.domain

import kotlinx.coroutines.CancellationException

/** Only a user-chosen override is stored. Null follows the operating system. */
interface DeviceNameStore {
    suspend fun read(): DeviceName?
    suspend fun write(name: DeviceName?)
}

class DeviceNames(
    private val store: DeviceNameStore,
    private val kind: DeviceKind,
    private val systemName: suspend () -> DeviceName,
) {
    suspend fun custom() = store.read()
    suspend fun defaultName() = systemName()
    suspend fun save(name: DeviceName?) = store.write(name)

    /** A read failure must never expose the system name behind a private alias. */
    suspend fun forPairing(): OwnDevice {
        val name = try {
            custom() ?: defaultName()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            checkNotNull(DeviceName.from(kind.name))
        }
        return OwnDevice(name, kind)
    }
}
