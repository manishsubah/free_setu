package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.ListenerEvent
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.PeerListener
import com.manishsubah.freesetu.core.network.transfer.FileReceiver
import java.net.InetSocketAddress
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn

class TlsPeerListener(
    private val ioDispatcher: CoroutineDispatcher,
    private val sink: FileSink,
    private val port: Int = PeerAddress.DEFAULT_PORT,
    loadIdentity: () -> DeviceIdentity,
) : PeerListener {

    private val identity by lazy(loadIdentity)

    override fun listen(
        trustedKeys: StateFlow<Set<KeyFingerprint>>,
        shouldAccept: suspend (List<FileOffer>) -> Boolean,
    ): Flow<ListenerEvent> = channelFlow {
        val receiver = FileReceiver(sink, trustedKeys, shouldAccept, onEvent = { send(it) })
        openServer(isTrusted = { it in trustedKeys.value }).use { server ->
            send(ListenerEvent.Ready(server.port, isOnNetwork = localAddresses().isNotEmpty()))
            server.serve { connection ->
                connection.greetAsServer()
                receiver.receiveFrom(connection)
            }
        }
    }.flowOn(ioDispatcher)

    private fun openServer(isTrusted: (KeyFingerprint) -> Boolean) =
        onPreferredPort(port) { TlsServer(InetSocketAddress(it), identity, isTrusted, ioDispatcher) }
}
