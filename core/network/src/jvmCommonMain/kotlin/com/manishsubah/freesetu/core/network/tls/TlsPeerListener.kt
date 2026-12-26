package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.IncomingOffer
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.ListenerEvent
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.PeerListener
import com.manishsubah.freesetu.core.domain.ReceiveDestination
import com.manishsubah.freesetu.core.domain.UnfinishedTransfers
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/** Starts when [access] says that this app may use the local network. */
class TlsPeerListener(
    private val ioDispatcher: CoroutineDispatcher,
    private val sink: ReceiveDestination,
    private val announcer: ServiceAnnouncer,
    private val port: Int = PeerAddress.DEFAULT_PORT,
    private val access: Flow<Boolean> = flowOf(true),
    private val watchAddresses: () -> Flow<List<String>> = ::watchLocalAddresses,
    private val transfers: UnfinishedTransfers? = null,
    loadIdentity: () -> DeviceIdentity,
) : PeerListener {

    private val identity by lazy(loadIdentity)

    /** Where other devices can reach this one now, or null while it does not listen. */
    @Volatile var openPort: Int? = null
        private set

    @Volatile private var receiver: FileReceiver? = null

    override fun listen(
        trustedKeys: StateFlow<Set<KeyFingerprint>>,
        shouldAccept: suspend (IncomingOffer) -> Boolean,
    ): Flow<ListenerEvent> = channelFlow {
        access.onEach { isAllowed -> if (!isAllowed) send(ListenerEvent.NotAllowed) }.first { it }
        val receiver = FileReceiver(sink, trustedKeys, shouldAccept, onEvent = { send(it) }, transfers = transfers).also { this@TlsPeerListener.receiver = it }
        openServer(isTrusted = { it in trustedKeys.value }).use { server ->
            openPort = server.port
            try {
                send(ListenerEvent.Ready(server.port))
                launch { followNetwork(server.port) }
                server.serve { connection ->
                    connection.greetAsServer()
                    receiver.receiveFrom(connection)
                }
            } finally {
                openPort = null
            }
        }
    }.flowOn(ioDispatcher)

    override fun cancelReceiving() {
        receiver?.cancel()
    }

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
