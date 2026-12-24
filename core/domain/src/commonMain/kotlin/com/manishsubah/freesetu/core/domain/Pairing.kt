package com.manishsubah.freesetu.core.domain

import kotlinx.coroutines.flow.Flow

/** How this device introduces itself. */
data class OwnDevice(val name: DeviceName, val kind: DeviceKind)

/** A device that wants to pair. The user must decide, because it can use any [name]. */
data class PairingRequest(val name: DeviceName, val kind: DeviceKind, val key: KeyFingerprint)

/** The device that shows the QR code. */
interface PairingHost {
    /**
     * Invites one device while the flow is collected. The flow ends after one [PairingEvent.Ended], and a new
     * collection makes a new secret.
     *
     * [receivingPort] is where this device receives files. [shouldPair] asks the user, and is cancelled when they
     * take too long.
     */
    fun invite(receivingPort: Int, shouldPair: suspend (PairingRequest) -> Boolean): Flow<PairingEvent>
}

sealed interface PairingEvent {
    data class Ready(val invitation: PairingInvitation) : PairingEvent

    sealed interface Ended : PairingEvent

    data class Paired(val device: PairedDevice) : Ended
    data object Declined : Ended

    /** Nobody used the secret in time. */
    data object Expired : Ended
    data object NoNetwork : Ended

    /** The other device left, or the pairing could not be saved. */
    data object Failed : Ended
}

/** The device that scans the QR code. */
interface PairingGuest {
    suspend fun pair(invitation: PairingInvitation): PairingOutcome
}

sealed interface PairingOutcome {
    data class Paired(val device: PairedDevice) : PairingOutcome
    data object Declined : PairingOutcome

    /** The secret is wrong, too old, or was already used. */
    data object CodeNotValid : PairingOutcome
    data class NotConnected(val problem: ConnectOutcome.Problem) : PairingOutcome
    data object Failed : PairingOutcome
}
