package com.manishsubah.freesetu.core.network.tls

import java.net.InetAddress
import java.net.ServerSocket

/**
 * A port that no other program uses on 127.0.0.1.
 *
 * Port 0 is not enough for a server that listens on all addresses: macOS can give it a port that another program
 * already has on 127.0.0.1 only. Then the other program answers the test.
 */
internal fun freeLoopbackPort(): Int = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
