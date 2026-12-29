package com.manishsubah.freesetu.core.network.pairing

import com.manishsubah.freesetu.core.domain.OwnDevice
import com.manishsubah.freesetu.core.domain.PairedDevices
import com.manishsubah.freesetu.core.domain.PairingEvent
import com.manishsubah.freesetu.core.domain.PairingHost
import com.manishsubah.freesetu.core.domain.PairingInvitation
import com.manishsubah.freesetu.core.domain.PairingRequest
import com.manishsubah.freesetu.core.network.tls.DeviceIdentity
import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.network.tls.localAddresses
import com.manishsubah.freesetu.core.protocol.PairRefusal
import com.manishsubah.freesetu.core.protocol.PairRefused
import com.manishsubah.freesetu.core.protocol.PairRequest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withTimeoutOrNull

/** Pairs with the device that knows the secret from the QR code. */
class TlsPairingHost(
    private val ioDispatcher: CoroutineDispatcher,
    private val pairedDevices: PairedDevices,
    private val ownDevice: suspend () -> OwnDevice,
    // The QR code contains the port, so any free one is fine.
    private val port: Int = 0,
    private val limits: PairingLimits = PairingLimits(),
    private val findAddresses: () -> List<String> = ::localAddresses,
    loadIdentity: () -> DeviceIdentity,
) : PairingHost {

    private val identity by lazy(loadIdentity)

    override fun invite(
        receivingPort: Int,
        shouldPair: suspend (PairingRequest) -> Boolean,
    ): Flow<PairingEvent> = channelFlow {
        val code = OneTimeCode()
        val result = PairingServer(ioDispatcher, limits, findAddresses, identity).pairOnce(
            port,
            onReady = { send(PairingEvent.Ready(PairingInvitation(it, identity.fingerprint, code.token))) },
            expire = code::expire,
        ) { connection, message ->
            when {
                message !is PairRequest -> null
                code.use(message.token) -> answer(connection, message, receivingPort, shouldPair)
                else -> {
                    connection.send(PairRefused(PairRefusal.CodeNotValid))
                    null
                }
            }
        }
        send(result)
    }.flowOn(ioDispatcher)

    private suspend fun answer(
        connection: SecureConnection,
        request: PairRequest,
        receivingPort: Int,
        shouldPair: suspend (PairingRequest) -> Boolean,
    ): PairingEvent.Ended {
        val guest = PairingRequest(request.name, request.kind, connection.peer)
        val isAllowed = withTimeoutOrNull(limits.decision) { shouldPair(guest) } ?: false
        if (!isAllowed) {
            connection.sendIfConnected(PairRefused(PairRefusal.Declined))
            return PairingEvent.Declined
        }
        return pairedDevices.saveAndAccept(guest, request.port, connection, ownDevice(), receivingPort)
    }
}
