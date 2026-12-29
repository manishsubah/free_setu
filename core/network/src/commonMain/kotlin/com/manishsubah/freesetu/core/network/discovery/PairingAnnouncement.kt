package com.manishsubah.freesetu.core.network.discovery

import com.manishsubah.freesetu.core.domain.DeviceName
import com.manishsubah.freesetu.core.domain.WaitingDevice

/** Another type than [RECEIVER_TYPE], because this one tells everyone the name of the device. */
internal const val PAIRING_TYPE = "_freesetu-pair._tcp"

private const val NAME_KEY = "name"

/** [random] keeps two devices with the same name apart. */
internal fun pairingAnnouncement(name: DeviceName, port: Int, random: String) = AnnouncedService(
    type = PAIRING_TYPE,
    name = SERVICE_NAME_START + random,
    port = port,
    properties = mapOf(VERSION_KEY to VERSION, NAME_KEY to name.value),
)

/** Nobody has checked these devices. Comparing the codes later shows whether one is real. */
internal fun findWaitingDevices(services: Collection<FoundService>): List<WaitingDevice> = services
    .filter { it.properties[VERSION_KEY] == VERSION }
    .mapNotNull { service ->
        val name = service.properties[NAME_KEY]?.let(DeviceName::from) ?: return@mapNotNull null
        service.addresses.firstOrNull(::isLocal)?.let { WaitingDevice(name, it) }
    }
    .distinctBy { it.address }
    // Otherwise the rows would jump when another device appears.
    .sortedWith(compareBy({ it.name.value }, { it.address.toString() }))
