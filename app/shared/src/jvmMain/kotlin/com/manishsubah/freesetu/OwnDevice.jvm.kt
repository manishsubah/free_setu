package com.manishsubah.freesetu

import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.DeviceName
import com.manishsubah.freesetu.core.domain.OwnDevice
import java.io.File
import java.io.IOException

/**
 * Asks the system for the computer's name. Blocks the thread for a moment.
 *
 * InetAddress.getLocalHost() also gives a name, but it can wait 5 seconds or more for an answer from the network.
 */
internal fun ownDevice(): OwnDevice {
    val system = System.getProperty("os.name")
    val name = when {
        system.startsWith("Windows") -> System.getenv("COMPUTERNAME")
        system.startsWith("Mac") -> readOrNull { macComputerName() }
        else -> readOrNull { File("/etc/hostname").readText() }
    }
    return OwnDevice(laptopName(name), DeviceKind.Laptop)
}

internal fun laptopName(systemName: String?): DeviceName =
    listOfNotNull(systemName, "Laptop").firstNotNullOf(DeviceName::from)

private fun macComputerName(): String =
    ProcessBuilder("/usr/sbin/scutil", "--get", "ComputerName").start().inputStream.use { it.reader().readText() }

private fun readOrNull(read: () -> String): String? = try {
    read()
} catch (_: IOException) {
    null
}
