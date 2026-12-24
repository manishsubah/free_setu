package com.manishsubah.freesetu.core.network.discovery

import com.manishsubah.freesetu.core.domain.DeviceName
import com.manishsubah.freesetu.core.domain.WaitingLaptop

/** Another type than [RECEIVER_TYPE], because this one tells everyone the name of the laptop. */
internal const val PAIRING_TYPE = "_freesetu-pair._tcp"

private const val NAME_KEY = "name"

/** [random] keeps two laptops with the same name apart. */
internal fun pairingAnnouncement(name: DeviceName, port: Int, random: String) = AnnouncedService(
    type = PAIRING_TYPE,
    name = SERVICE_NAME_START + random,
    port = port,
    properties = mapOf(VERSION_KEY to VERSION, NAME_KEY to name.value),
)

/** Nobody has checked these laptops. Comparing the codes later shows whether one is real. */
internal fun findWaitingLaptops(services: Collection<FoundService>): List<WaitingLaptop> = services
    .filter { it.properties[VERSION_KEY] == VERSION }
    .mapNotNull { service ->
        val name = service.properties[NAME_KEY]?.let(DeviceName::from) ?: return@mapNotNull null
        service.addresses.firstOrNull(::isLocal)?.let { WaitingLaptop(name, it) }
    }
    .distinctBy { it.address }
    // Otherwise the rows would jump when another laptop appears.
    .sortedWith(compareBy({ it.name.value }, { it.address.toString() }))
