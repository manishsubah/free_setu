package com.manishsubah.freesetu.core.network.discovery

import java.io.IOException
import java.net.InetAddress
import javax.jmdns.impl.DNSOutgoing
import javax.jmdns.impl.JmDNSImpl

/** Behaves like JmDNS on a new Mac: macOS refuses to send until the user allows it. */
internal class BlockedDns(address: InetAddress, name: String) : JmDNSImpl(address, name) {
    override fun send(out: DNSOutgoing) = throw IOException("No route to host")
}
