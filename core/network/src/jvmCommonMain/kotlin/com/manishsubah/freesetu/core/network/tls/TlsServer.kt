package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.KeyFingerprint
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private const val MAX_CONNECTIONS = 16

/** Listens on [address] as soon as it is created. Port 0 picks any free port. */
class TlsServer(
    address: InetSocketAddress,
    identity: DeviceIdentity,
    isTrusted: (KeyFingerprint) -> Boolean,
    private val ioDispatcher: CoroutineDispatcher,
    private val onRefused: (KeyFingerprint) -> Unit = {},
    private val handshakeTimeout: Duration = 10.seconds,
) : Closeable {

    private val handshaker = TlsHandshaker(identity, isTrusted)
    private val serverSocket = ServerSocket().apply { bind(address) }

    val port: Int get() = serverSocket.localPort

    /**
     * Calls [onConnection] for each trusted device, until this server is closed or the coroutine is cancelled.
     * Each connection closes when its [onConnection] returns.
     */
    suspend fun serve(onConnection: suspend (SecureConnection) -> Unit) {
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
        try {
            val connection = withTimeoutOrNull(handshakeTimeout) {
                closingOnFailure(socket, ioDispatcher) { handshaker.secure(socket, TlsRole.Server) }
            } ?: return
            connection.use { closingOnFailure(socket, ioDispatcher) { onConnection(it) } }
        } catch (e: HandshakeException) {
            e.untrustedKey?.let(onRefused)
        } catch (_: IOException) {
            // Lost connections are normal here, and must not stop the server.
        }
    }
}
