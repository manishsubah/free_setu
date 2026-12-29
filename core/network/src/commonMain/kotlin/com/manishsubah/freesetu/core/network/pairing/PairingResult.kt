package com.manishsubah.freesetu.core.network.pairing

import com.manishsubah.freesetu.core.domain.OwnDevice
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PairedDevices
import com.manishsubah.freesetu.core.domain.PairingEvent
import com.manishsubah.freesetu.core.domain.PairingOutcome
import com.manishsubah.freesetu.core.domain.PairingRequest
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.protocol.PairAccepted
import com.manishsubah.freesetu.core.protocol.PairRefusal
import com.manishsubah.freesetu.core.protocol.PairRefused
import com.manishsubah.freesetu.core.protocol.PairingMessage
import com.manishsubah.freesetu.core.domain.FileIOException as IOException

/**
 * The last step on the host, after the user agreed.
 *
 * Saved before the answer. Otherwise the guest could believe in a pairing that this device does not know.
 *
 * The guest receives at [guestPort], and this device at [receivingPort].
 */
internal suspend fun PairedDevices.saveAndAccept(
    guest: PairingRequest,
    guestPort: Int?,
    connection: SecureConnection,
    own: OwnDevice,
    receivingPort: Int,
): PairingEvent.Ended {
    val host = connection.peerHost
    val address = if (host != null && guestPort != null) PeerAddress(host, guestPort) else null
    val device = PairedDevice(guest.key, guest.name.value, guest.kind, address)
    if (!save(device)) {
        connection.sendIfConnected(PairRefused(PairRefusal.CannotSave))
        return PairingEvent.Failed
    }
    connection.sendIfConnected(PairAccepted(own.name, own.kind, receivingPort))
    return PairingEvent.Paired(device)
}

/** The last step on the guest. [address] is where the host was reached for pairing. */
internal suspend fun PairedDevices.saveWhenAccepted(
    answer: PairingMessage,
    connection: SecureConnection,
    address: PeerAddress,
): PairingOutcome = when (answer) {
    is PairAccepted -> {
        val host = PairedDevice(
            key = connection.peer,
            name = answer.name.value,
            kind = answer.kind,
            address = PeerAddress(address.host, answer.port),
        )
        if (save(host)) PairingOutcome.Paired(host) else PairingOutcome.Failed
    }
    is PairRefused -> when (answer.reason) {
        PairRefusal.CodeNotValid -> PairingOutcome.CodeNotValid
        PairRefusal.Declined -> PairingOutcome.Declined
        PairRefusal.CannotSave -> PairingOutcome.Failed
    }
    else -> throw IOException("This is not an answer")
}
