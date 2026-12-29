package com.manishsubah.freesetu.core.network.discovery

/** Tells the other devices on the network where to find a service. They must not believe it without checking a key. */
fun interface ServiceAnnouncer {
    /**
     * Announces [service] on the networks of these [addresses] until it is cancelled, and then takes it back.
     *
     * A network that does not allow announcements is not an error, because devices can also pair without them.
     */
    suspend fun announce(service: AnnouncedService, addresses: List<String>)
}

/** Everyone on the network can read this, so it must not say whose device it is. */
data class AnnouncedService(val type: String, val name: String, val port: Int, val properties: Map<String, String>)
