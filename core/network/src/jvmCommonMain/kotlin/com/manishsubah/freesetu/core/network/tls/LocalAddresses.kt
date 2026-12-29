package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.PeerAddress
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/** This device's addresses on local networks, where other devices can reach it. */
internal actual fun localAddresses(): List<String> = NetworkInterface.getNetworkInterfaces().asSequence()
    .filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
    .flatMap { it.inetAddresses.asSequence() }
    .filter { it is Inet4Address && it.isSiteLocalAddress }
    .mapNotNull { it.hostAddress }
    .toList()

/** This app only uses IPv4, so a device that connects with IPv6 is never one of ours. */
internal fun isOnLocalNetwork(address: InetAddress): Boolean =
    address is Inet4Address && address.hostAddress?.let(PeerAddress::staysLocal) == true
