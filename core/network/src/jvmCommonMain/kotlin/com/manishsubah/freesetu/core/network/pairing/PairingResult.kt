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
import java.io.IOException

/**
 * The last step on the laptop, after the user agreed.
 *
 * Saved before the answer. Otherwise the phone could believe in a pairing that this device does not know.
 */
internal suspend fun PairedDevices.saveAndAccept(
    guest: PairingRequest,
    connection: SecureConnection,
    own: OwnDevice,
    receivingPort: Int,
): PairingEvent.Ended {
    val device = PairedDevice(guest.key, guest.name.value, guest.kind)
    if (!save(device)) {
        connection.sendIfConnected(PairRefused(PairRefusal.CannotSave))
        return PairingEvent.Failed
    }
    connection.sendIfConnected(PairAccepted(own.name, own.kind, receivingPort))
    return PairingEvent.Paired(device)
}

/** The last step on the phone. [address] is where the laptop was reached for pairing. */
internal suspend fun PairedDevices.saveWhenAccepted(
    answer: PairingMessage,
    connection: SecureConnection,
    address: PeerAddress,
): PairingOutcome = when (answer) {
    is PairAccepted -> {
        val laptop = PairedDevice(
            key = connection.peer,
            name = answer.name.value,
            kind = answer.kind,
            address = PeerAddress(address.host, answer.port),
        )
        if (save(laptop)) PairingOutcome.Paired(laptop) else PairingOutcome.Failed
    }
    is PairRefused -> when (answer.reason) {
        PairRefusal.CodeNotValid -> PairingOutcome.CodeNotValid
        PairRefusal.Declined -> PairingOutcome.Declined
        PairRefusal.CannotSave -> PairingOutcome.Failed
    }
    else -> throw IOException("This is not an answer")
}
