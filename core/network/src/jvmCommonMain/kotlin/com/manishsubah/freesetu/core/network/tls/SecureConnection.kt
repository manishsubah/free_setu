package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.KeyFingerprint
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.Socket
import javax.net.ssl.SSLSocket
import kotlin.time.Duration

/** An encrypted connection to [peer], whose key has been checked. Reading and writing block the thread. */
actual class SecureConnection internal constructor(
    private val socket: SSLSocket,
    private val rawSocket: Socket,
    actual val peer: KeyFingerprint,
) : Closeable {
    actual val input: InputStream get() = socket.inputStream
    actual val output: OutputStream get() = socket.outputStream

    internal val negotiatedProtocol: String get() = socket.session.protocol

    /** Where the other device is on this network, or null when it does not use IPv4. */
    internal actual val peerHost: String? get() = (rawSocket.inetAddress as? Inet4Address)?.hostAddress

    /** Reading fails when the other device sends nothing for this long. */
    internal actual fun setIdleTimeout(timeout: Duration) {
        socket.soTimeout = timeout.inWholeMilliseconds.toInt()
    }

    /** Runs first in [abort]. It must not take long, because the user is waiting for the cancel. */
    @Volatile internal actual var beforeAbort: () -> Unit = {}

    /**
     * Drops the connection without a TLS goodbye. Unlike [close], it never waits for another thread that is stuck
     * writing, so it is the safe way to cancel.
     */
    internal actual fun abort() {
        beforeAbort()
        rawSocket.close()
    }

    actual override fun close() {
        try {
            socket.close()
        } catch (_: IOException) {
            // The other device is already gone, so there is nobody to say goodbye to.
        }
    }
}
