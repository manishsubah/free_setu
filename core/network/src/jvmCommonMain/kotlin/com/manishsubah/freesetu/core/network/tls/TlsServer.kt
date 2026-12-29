package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.KeyFingerprint
import java.io.Closeable
import java.io.IOException
import java.net.BindException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withTimeoutOrNull

private const val MAX_CONNECTIONS = 16

/** Calls [open] with [port], or with 0 for any free port when another app is using it. */
internal fun <T> onPreferredPort(port: Int, open: (Int) -> T): T = try {
    open(port)
} catch (_: BindException) {
    open(0)
}

/** Listens on [address] as soon as it is created. Port 0 picks any free port. */
class TlsServer(
    address: InetSocketAddress,
    identity: DeviceIdentity,
    isTrusted: (KeyFingerprint) -> Boolean,
    private val ioDispatcher: CoroutineDispatcher,
    private val handshakeTimeout: Duration = 10.seconds,
    private val isAllowed: (InetAddress) -> Boolean = ::isOnLocalNetwork,
) : Closeable, ListeningServer {

    private val handshaker = TlsHandshaker(identity, isTrusted)
    private val serverSocket = ServerSocket().apply { bind(address) }

    override val port: Int get() = serverSocket.localPort

    /**
     * Calls [onConnection] for each trusted device, until this server is closed or the coroutine is cancelled.
     * Each connection closes when its [onConnection] returns.
     */
    override suspend fun serve(onConnection: suspend (SecureConnection) -> Unit) {
        val freeSlots = Semaphore(MAX_CONNECTIONS)
        closingOnFailure(serverSocket, ioDispatcher) {
            while (true) {
                freeSlots.acquire()
                val socket = acceptOrNull() ?: break
                // UNDISPATCHED starts even during cancellation, so the socket is always closed.
                launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        socket.use { handle(it, onConnection) }
                    } finally {
                        freeSlots.release()
                    }
                }
            }
        }
    }

    override fun close() = serverSocket.close()

    private fun acceptOrNull(): Socket? = try {
        serverSocket.accept()
    } catch (e: SocketException) {
        if (serverSocket.isClosed) null else throw e
    }

    private suspend fun handle(socket: Socket, onConnection: suspend (SecureConnection) -> Unit) {
        // Before the handshake, so a device on the internet does not even see the certificate.
        if (!isAllowed(socket.inetAddress)) return
        try {
            val connection = withTimeoutOrNull(handshakeTimeout) {
                closingOnFailure(socket, ioDispatcher) { handshaker.secure(socket, TlsRole.Server) }
            } ?: return
            connection.use { closingOnFailure(socket, ioDispatcher) { onConnection(it) } }
        } catch (_: IOException) {
            // Strangers and lost connections are normal here, and must not stop the server.
        }
    }
}
