package com.manishsubah.freesetu.core.network.tls

import java.io.IOException
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow

private val CHECK_INTERVAL = 5.seconds

/** This device's addresses on local networks, where other devices can reach it. */
internal fun localAddresses(): List<String> = NetworkInterface.getNetworkInterfaces().asSequence()
    .filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
    .flatMap { it.inetAddresses.asSequence() }
    .filter { it is Inet4Address && it.isSiteLocalAddress }
    .mapNotNull { it.hostAddress }
    .toList()

/** Emits the addresses now, and again when they change. Java cannot tell us about a change, so this looks regularly. */
internal fun watchLocalAddresses(): Flow<List<String>> = flow {
    while (true) {
        try {
            emit(localAddresses().sorted())
        } catch (_: IOException) {
            // A network can disappear while it is being read. The next look finds the new state.
        }
        delay(CHECK_INTERVAL)
    }
}.distinctUntilChanged()
