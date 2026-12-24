package com.manishsubah.freesetu.core.network.pairing

import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.OwnDevice
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PairedDevices
import com.manishsubah.freesetu.core.domain.PairingGuest
import com.manishsubah.freesetu.core.domain.PairingInvitation
import com.manishsubah.freesetu.core.domain.PairingOutcome
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.network.tls.TlsPeerConnector
import com.manishsubah.freesetu.core.protocol.PairAccepted
import com.manishsubah.freesetu.core.protocol.PairRefusal
import com.manishsubah.freesetu.core.protocol.PairRefused
import com.manishsubah.freesetu.core.protocol.PairRequest
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

/** A laptop can have several addresses, and most of them may not answer. */
private val TIMEOUT_PER_ADDRESS = 5.seconds

class TlsPairingGuest(
    private val connector: TlsPeerConnector,
    private val pairedDevices: PairedDevices,
    private val ownDevice: () -> OwnDevice,
) : PairingGuest {

    override suspend fun pair(invitation: PairingInvitation): PairingOutcome {
        val problems = mutableListOf<ConnectOutcome.Problem>()
        for (address in invitation.addresses) {
            val outcome = try {
                connector.withPeer(
                    address = address,
                    // Any other device is refused here, before it can see the secret.
                    trustedPeer = invitation.key,
                    onProblem = { problems += it; null },
                    timeout = TIMEOUT_PER_ADDRESS,
                ) { connection -> askToPair(connection, invitation, address) }
            } catch (_: IOException) {
                PairingOutcome.Failed
            }
            if (outcome != null) return outcome
        }
        // An address that did not answer says less than a device that did.
        val problem = problems.firstOrNull { it != ConnectOutcome.Unreachable } ?: ConnectOutcome.Unreachable
        return PairingOutcome.NotConnected(problem)
    }

    private suspend fun askToPair(
        connection: SecureConnection,
        invitation: PairingInvitation,
        address: PeerAddress,
    ): PairingOutcome {
        val own = ownDevice()
        connection.send(PairRequest(invitation.token, own.name, own.kind))
        // The user of the laptop needs time to answer.
        connection.setIdleTimeout(PAIRING_DECISION_TIMEOUT + 10.seconds)
        return when (val answer = connection.receivePairingMessage()) {
            is PairAccepted -> {
                val laptop = PairedDevice(
                    key = connection.peer,
                    name = answer.name.value,
                    kind = answer.kind,
                    address = PeerAddress(address.host, answer.port),
                )
                if (pairedDevices.save(laptop)) PairingOutcome.Paired(laptop) else PairingOutcome.Failed
            }
            is PairRefused -> when (answer.reason) {
                PairRefusal.CodeNotValid -> PairingOutcome.CodeNotValid
                PairRefusal.Declined -> PairingOutcome.Declined
                PairRefusal.CannotSave -> PairingOutcome.Failed
            }
            is PairRequest -> throw IOException("Only the phone asks to pair")
        }
    }
}
