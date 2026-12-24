package com.manishsubah.freesetu.core.domain

import kotlin.jvm.JvmInline
import kotlinx.coroutines.flow.Flow

/** Six digits that both devices show. They match only when no other device is between the two. */
@JvmInline
value class MatchingCode(val digits: String) {
    init {
        require(digits.length == LENGTH && digits.all { it in '0'..'9' }) { "A matching code has $LENGTH digits" }
    }

    /** Hidden, so the code cannot end up in a log by accident. */
    override fun toString() = "MatchingCode(hidden)"

    companion object {
        const val LENGTH = 6
    }
}

/** What the user must check: does [device] show the same [code]? */
data class MatchingQuestion(val device: PairingRequest, val code: MatchingCode)

/** The device that waits, for pairing without a QR code. */
interface MatchingHost {
    /**
     * Waits for one device while the flow is collected. The flow ends after [MatchingEvent.Ended].
     *
     * The first device that starts uses up the attempt, even when it leaves again. Otherwise an attacker could try
     * until the codes match by chance.
     *
     * [receivingPort] is where this device receives files. [isSameCode] asks the user, and is cancelled when they
     * take too long or the other device leaves.
     */
    fun waitForGuest(receivingPort: Int, isSameCode: suspend (MatchingQuestion) -> Boolean): Flow<MatchingEvent>
}

sealed interface MatchingEvent {
    /** The user chooses [ownName] on the other device, or types one of the [addresses] there. */
    data class Ready(val ownName: DeviceName, val addresses: List<PeerAddress>) : MatchingEvent
    data class Ended(val result: PairingEvent.Ended) : MatchingEvent
}

/** The device on which the user types the address. */
interface MatchingGuest {
    /** [isSameCode] asks the user, and is cancelled when the other device ends the pairing first. */
    suspend fun pair(address: PeerAddress, isSameCode: suspend (MatchingQuestion) -> Boolean): PairingOutcome
}
