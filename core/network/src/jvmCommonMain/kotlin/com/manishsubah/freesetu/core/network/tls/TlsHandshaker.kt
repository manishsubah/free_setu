package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.KeyFingerprint
import java.io.EOFException
import java.io.IOException
import java.net.Socket
import java.net.SocketException
import java.security.GeneralSecurityException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import kotlin.time.Duration.Companion.seconds

private const val TLS_1_3 = "TLSv1.3"
internal val IDLE_TIMEOUT = 30.seconds

internal enum class TlsRole { Client, Server }

/** The handshake was refused. [untrustedKey] is set when the reason was an unknown key. */
internal class HandshakeException(cause: Exception) : IOException(cause) {
    private val causes = generateSequence<Throwable>(cause) { it.cause }

    val untrustedKey: KeyFingerprint? = causes.filterIsInstance<UntrustedPeerException>().firstOrNull()?.key

    val isConnectionLost: Boolean = causes.any { it is SocketException || it is EOFException }
}

/** Turns a plain TCP socket into a [SecureConnection]. Both sides must show a trusted key. */
internal class TlsHandshaker(identity: DeviceIdentity, isTrusted: (KeyFingerprint) -> Boolean) {

    private val trustManager = TrustedPeersManager(isTrusted)
    private val context = SSLContext.getInstance(TLS_1_3).apply {
        init(arrayOf(DeviceKeyManager(identity)), arrayOf(trustManager), null)
    }

    fun secure(socket: Socket, role: TlsRole): SecureConnection = try {
        handshake(socket, role)
    } catch (e: SSLException) {
        throw HandshakeException(e)
    } catch (e: GeneralSecurityException) {
        throw HandshakeException(e)
    }

    private fun handshake(socket: Socket, role: TlsRole): SecureConnection {
        val tlsSocket = context.socketFactory
            .createSocket(socket, socket.inetAddress.hostAddress, socket.port, true) as SSLSocket
        // Send small messages at once. Otherwise TCP holds them back, which adds up over many small files.
        socket.tcpNoDelay = true
        tlsSocket.useClientMode = role == TlsRole.Client
        if (role == TlsRole.Server) tlsSocket.needClientAuth = true
        tlsSocket.enabledProtocols = arrayOf(TLS_1_3)
        tlsSocket.soTimeout = IDLE_TIMEOUT.inWholeMilliseconds.toInt()
        tlsSocket.startHandshake()

        // A resumed TLS session can skip the trust manager, so check the key again here.
        val chain = tlsSocket.session.peerCertificates.filterIsInstance<X509Certificate>().toTypedArray()
        return SecureConnection(tlsSocket, socket, trustManager.requireTrusted(chain))
    }
}
