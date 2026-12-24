package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.ListenerEvent
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.PeerListener
import com.manishsubah.freesetu.core.network.discovery.SALT_BYTES
import com.manishsubah.freesetu.core.network.discovery.ServiceAnnouncer
import com.manishsubah.freesetu.core.network.discovery.receiverAnnouncement
import com.manishsubah.freesetu.core.network.randomHex
import com.manishsubah.freesetu.core.network.transfer.FileReceiver
import java.net.InetSocketAddress
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

class TlsPeerListener(
    private val ioDispatcher: CoroutineDispatcher,
    private val sink: FileSink,
    private val announcer: ServiceAnnouncer,
    private val port: Int = PeerAddress.DEFAULT_PORT,
    private val watchAddresses: () -> Flow<List<String>> = ::watchLocalAddresses,
    loadIdentity: () -> DeviceIdentity,
) : PeerListener {

    private val identity by lazy(loadIdentity)

    override fun listen(
        trustedKeys: StateFlow<Set<KeyFingerprint>>,
        shouldAccept: suspend (List<FileOffer>) -> Boolean,
    ): Flow<ListenerEvent> = channelFlow {
        val receiver = FileReceiver(sink, trustedKeys, shouldAccept, onEvent = { send(it) })
        openServer(isTrusted = { it in trustedKeys.value }).use { server ->
            send(ListenerEvent.Ready(server.port))
            launch { followNetwork(server.port) }
            server.serve { connection ->
                connection.greetAsServer()
                receiver.receiveFrom(connection)
            }
        }
    }.flowOn(ioDispatcher)

    /** collectLatest takes the old announcement back before it makes a new one. */
    private suspend fun ProducerScope<ListenerEvent>.followNetwork(port: Int) = watchAddresses().collectLatest { addresses ->
        send(ListenerEvent.NetworkChanged(isOnNetwork = addresses.isNotEmpty()))
        if (addresses.isNotEmpty()) {
            announcer.announce(receiverAnnouncement(identity.fingerprint, port, salt = randomHex(SALT_BYTES)), addresses)
        }
    }

    private fun openServer(isTrusted: (KeyFingerprint) -> Boolean) =
        onPreferredPort(port) { TlsServer(InetSocketAddress(it), identity, isTrusted, ioDispatcher) }
}
