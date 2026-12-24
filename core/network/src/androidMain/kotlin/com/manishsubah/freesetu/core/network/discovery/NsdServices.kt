package com.manishsubah.freesetu.core.network.discovery

import android.annotation.TargetApi
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import com.manishsubah.freesetu.core.domain.PeerAddress
import java.io.IOException
import java.net.InetAddress
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Somebody could announce thousands of services to keep this phone busy. */
private const val MAX_SERVICES = 50

private const val LOOKUP_ATTEMPTS = 3
private val LOOKUP_TIMEOUT = 5.seconds
private val LOOKUP_PAUSE = 1.seconds

/** Turns the callbacks of Android's [NsdManager] into flows. */
internal class NsdServices(private val nsd: NsdManager) {

    /** Older versions of Android refuse a second lookup while one is running. */
    private val oneLookupAtATime = Mutex()

    private sealed interface Change {
        val name: String

        data class Added(override val name: String, val service: NsdServiceInfo) : Change
        data class Removed(override val name: String) : Change
    }

    /** Emits all services of this [type] after every change. Fails with an [IOException] when Android stops searching. */
    fun watch(type: String): Flow<Collection<FoundService>> = channelFlow {
        val services = MutableStateFlow(emptyMap<String, FoundService>())
        launch { services.collect { send(it.values) } }

        val lookups = mutableMapOf<String, Job>()
        changes(type).collect { change ->
            when (change) {
                is Change.Added -> if (change.name !in lookups && lookups.size < MAX_SERVICES) {
                    lookups[change.name] = launch {
                        details(change.service).collect { found -> services.update { it + (change.name to found) } }
                    }
                }
                is Change.Removed -> {
                    lookups.remove(change.name)?.cancelAndJoin()
                    services.update { it - change.name }
                }
            }
        }
    }

    /** Android first tells only the names. */
    private fun changes(type: String): Flow<Change> = callbackFlow {
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(service: NsdServiceInfo) {
                trySend(Change.Added(service.serviceName, service))
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                trySend(Change.Removed(service.serviceName))
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                close(IOException("Android could not start searching: $errorCode"))
            }

            override fun onDiscoveryStopped(serviceType: String) {
                close(IOException("Android stopped searching"))
            }

            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }
        nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
        awaitClose { ignoringUnknownListener { nsd.stopServiceDiscovery(listener) } }
        // A lost "removed" message would show a device that is gone.
    }.buffer(Channel.UNLIMITED)

    private fun details(service: NsdServiceInfo): Flow<FoundService> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) liveDetails(service) else detailsOnce(service)

    @TargetApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun liveDetails(service: NsdServiceInfo): Flow<FoundService> = callbackFlow {
        val callback = object : NsdManager.ServiceInfoCallback {
            override fun onServiceUpdated(service: NsdServiceInfo) {
                trySend(service.toFoundService(service.hostAddresses))
            }

            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                close()
            }

            override fun onServiceLost() = Unit
            override fun onServiceInfoCallbackUnregistered() = Unit
        }
        nsd.registerServiceInfoCallback(service, Runnable::run, callback)
        awaitClose { ignoringUnknownListener { nsd.unregisterServiceInfoCallback(callback) } }
    }

    private fun detailsOnce(service: NsdServiceInfo): Flow<FoundService> = flow {
        repeat(LOOKUP_ATTEMPTS) {
            val found = oneLookupAtATime.withLock { withTimeoutOrNull(LOOKUP_TIMEOUT) { lookUp(service) } }
            if (found != null) return@flow emit(found)
            delay(LOOKUP_PAUSE)
        }
    }

    @Suppress("DEPRECATION") // The replacement needs Android 14.
    private suspend fun lookUp(service: NsdServiceInfo): FoundService? = suspendCancellableCoroutine { continuation ->
        nsd.resolveService(service, object : NsdManager.ResolveListener {
            override fun onServiceResolved(service: NsdServiceInfo) =
                continuation.resume(service.toFoundService(listOfNotNull(service.host)))

            override fun onResolveFailed(service: NsdServiceInfo, errorCode: Int) = continuation.resume(null)
        })
    }

    private fun NsdServiceInfo.toFoundService(hosts: List<InetAddress>) = FoundService(
        addresses = hosts.mapNotNull { host -> host.hostAddress?.let { PeerAddress(it, port) } },
        properties = attributes.mapValues { (_, value) -> value?.decodeToString().orEmpty() },
    )

    /** Android throws when the search failed or ended by itself, so there is nothing left to stop. */
    private inline fun ignoringUnknownListener(stop: () -> Unit) {
        try {
            stop()
        } catch (_: IllegalArgumentException) {
            // Already stopped.
        }
    }
}
