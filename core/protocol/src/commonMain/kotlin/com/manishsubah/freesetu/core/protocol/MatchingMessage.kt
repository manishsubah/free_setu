package com.manishsubah.freesetu.core.protocol

import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.DeviceName
import kotlin.jvm.JvmInline
import kotlinx.serialization.Serializable

/** A random number that makes the matching code different every time. */
@JvmInline
value class MatchingNumber(val hex: String) {
    init {
        require(isSha256Sized(hex)) { "A matching number must be $HEX_LENGTH lowercase hex characters" }
    }

    companion object {
        const val BYTES = 32
    }
}

/**
 * A hash of a [MatchingNumber] that is still secret. It works like a sealed envelope: nobody can read the number yet,
 * and the sender can no longer change it.
 */
@JvmInline
value class Commitment(val hex: String) {
    init {
        require(isSha256Sized(hex)) { "A commitment must be $HEX_LENGTH lowercase hex characters" }
    }
}

/** The [port] means the same as in [PairRequest]. */
data class MatchOffer(
    val commitment: Commitment,
    val name: DeviceName,
    val kind: DeviceKind,
    val port: Int? = null,
) : PairingMessage {
    init {
        requirePort(port)
    }
}

data class MatchNumber(val number: MatchingNumber, val name: DeviceName, val kind: DeviceKind) : PairingMessage

/** Opens the envelope. */
data class MatchReveal(val number: MatchingNumber) : PairingMessage

/** The user of the guest device saw the same code on both devices. */
@Serializable
data object MatchConfirmed : PairingMessage

private const val HEX_LENGTH = MatchingNumber.BYTES * 2

private fun isSha256Sized(hex: String) = hex.length == HEX_LENGTH && hex.all { it in '0'..'9' || it in 'a'..'f' }
