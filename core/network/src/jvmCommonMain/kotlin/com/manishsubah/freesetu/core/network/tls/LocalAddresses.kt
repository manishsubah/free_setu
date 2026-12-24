package com.manishsubah.freesetu.core.network.tls

import java.net.Inet4Address
import java.net.NetworkInterface

/** This device's addresses on local networks, where other devices can reach it. */
internal fun localAddresses(): List<String> = NetworkInterface.getNetworkInterfaces().asSequence()
    .filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
    .flatMap { it.inetAddresses.asSequence() }
    .filter { it is Inet4Address && it.isSiteLocalAddress }
    .mapNotNull { it.hostAddress }
    .toList()
