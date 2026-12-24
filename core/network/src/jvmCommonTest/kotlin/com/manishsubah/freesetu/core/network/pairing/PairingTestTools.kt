package com.manishsubah.freesetu.core.network.pairing

import com.manishsubah.freesetu.core.domain.DeviceName
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PairedDevices
import com.manishsubah.freesetu.core.network.tls.SecureConnection
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal fun name(text: String) = checkNotNull(DeviceName.from(text))

internal fun SecureConnection.isClosedByOtherSide(): Boolean = try {
    input.read() == -1
} catch (_: SocketTimeoutException) {
    false
} catch (_: IOException) {
    true
}

internal class MemoryDevices : PairedDevices {
    val devices = MutableStateFlow(emptyList<PairedDevice>())
    @Volatile var isBroken = false

    override fun all(): Flow<List<PairedDevice>> = devices

    override suspend fun save(device: PairedDevice): Boolean {
        if (isBroken) return false
        devices.update { it + device }
        return true
    }

    override suspend fun remove(key: KeyFingerprint) = error("Pairing never removes a device")
}
