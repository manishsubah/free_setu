package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.ListenerEvent
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.PeerListener
import com.manishsubah.freesetu.core.network.transfer.FileReceiver
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import java.net.BindException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface

class TlsPeerListener(
    private val ioDispatcher: CoroutineDispatcher,
    private val sink: FileSink,
    private val port: Int = PeerAddress.DEFAULT_PORT,
    loadIdentity: () -> DeviceIdentity,
) : PeerListener {

    private val identity by lazy(loadIdentity)

    override fun listen(
        isTrusted: (KeyFingerprint) -> Boolean,
        shouldAccept: suspend (List<FileOffer>) -> Boolean,
    ): Flow<ListenerEvent> = channelFlow {
        val receiver = FileReceiver(sink, shouldAccept, onEvent = { send(it) })
        openServer(isTrusted, onRefused = { trySend(ListenerEvent.Refused(it)) }).use { server ->
            send(ListenerEvent.Ready(identity.fingerprint, localAddresses().map { PeerAddress(it, server.port) }))
            server.serve { connection ->
                connection.greetAsServer()
                send(ListenerEvent.Connected(connection.peer))
                receiver.receiveFrom(connection)
            }
        }
    }.flowOn(ioDispatcher)

    private fun openServer(isTrusted: (KeyFingerprint) -> Boolean, onRefused: (KeyFingerprint) -> Unit): TlsServer {
        fun open(port: Int) = TlsServer(InetSocketAddress(port), identity, isTrusted, ioDispatcher, onRefused)
        return try {
            open(port)
        } catch (_: BindException) {
            open(port = 0)
        }
    }

    private fun localAddresses(): List<String> = NetworkInterface.getNetworkInterfaces().asSequence()
        .filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
        .flatMap { it.inetAddresses.asSequence() }
        .filter { it is Inet4Address && it.isSiteLocalAddress }
        .mapNotNull { it.hostAddress }
        .toList()
}
