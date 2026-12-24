package com.manishsubah.freesetu.core.protocol

import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.DeviceName
import com.manishsubah.freesetu.core.domain.PairingToken
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Everything two devices say to each other while pairing.
 *
 * With a QR code:
 *
 *   phone                                laptop
 *   PairRequest                       ->
 *                                     <- PairAccepted or PairRefused
 *
 * With a matching code. The order matters: each side is bound to its number before it sees the other one.
 *
 *   MatchOffer, with a hash of number A  ->
 *                                     <- MatchNumber, with number B
 *   MatchReveal, with number A        ->
 *   both users compare the 6 digits
 *   MatchConfirmed or PairRefused     ->
 *                                     <- PairAccepted or PairRefused
 *
 * This is not a [Message], and has its own codec. So a connection for pairing cannot carry a file, and the
 * compiler checks that.
 */
sealed interface PairingMessage

data class PairRequest(val token: PairingToken, val name: DeviceName, val kind: DeviceKind) : PairingMessage

/** The laptop has saved the phone. It receives files at [port], which is not the port used for pairing. */
data class PairAccepted(val name: DeviceName, val kind: DeviceKind, val port: Int) : PairingMessage {
    init {
        require(port in 1..65535) { "The port is not valid" }
    }
}

@Serializable
data class PairRefused(val reason: PairRefusal) : PairingMessage

@Serializable
enum class PairRefusal {
    /** Wrong, too old or already used. The other device is not told which, because that would help an attacker. */
    @SerialName("code_not_valid") CodeNotValid,
    @SerialName("declined") Declined,
    @SerialName("cannot_save") CannotSave,
}
