package com.manishsubah.freesetu.core.network.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay

private val RETRY_DELAY = 10.seconds

/**
 * Uses the announcements that are built into Android. When the system stops the app, Android takes them back, but older
 * versions do not tell the other devices.
 */
class NsdAnnouncer(private val context: () -> Context) : ServiceAnnouncer {

    /** Android chooses the networks itself, so this does not need the addresses. */
    override suspend fun announce(service: AnnouncedService, addresses: List<String>) {
        // Null on the few devices without this feature.
        val manager = context().getSystemService(NsdManager::class.java) ?: return
        while (true) {
            manager.announceUntilItFails(service)
            delay(RETRY_DELAY)
        }
    }

    private suspend fun NsdManager.announceUntilItFails(service: AnnouncedService) {
        val listener = Listener()
        registerService(service.toServiceInfo(), NsdManager.PROTOCOL_DNS_SD, listener)
        try {
            listener.failure.await()
        } finally {
            try {
                unregisterService(listener)
            } catch (_: IllegalArgumentException) {
                // Android has already forgotten a listener that failed.
            }
        }
    }

    private fun AnnouncedService.toServiceInfo() = NsdServiceInfo().also { info ->
        info.serviceType = type
        info.serviceName = name
        info.port = port
        properties.forEach(info::setAttribute)
    }

    private class Listener : NsdManager.RegistrationListener {
        val failure = CompletableDeferred<Unit>()

        override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
            failure.complete(Unit)
        }

        override fun onServiceRegistered(info: NsdServiceInfo) = Unit
        override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
        override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
    }
}
