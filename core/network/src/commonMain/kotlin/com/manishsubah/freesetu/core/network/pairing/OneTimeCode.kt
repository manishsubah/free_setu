@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.manishsubah.freesetu.core.network.pairing

import com.manishsubah.freesetu.core.domain.PairingToken
import com.manishsubah.freesetu.core.network.randomHex
import com.manishsubah.freesetu.core.network.secureEquals
import kotlin.concurrent.atomics.AtomicBoolean

/** A secret that opens the door once. Several connections can try at the same moment, and only one can win. */
internal class OneTimeCode(val token: PairingToken = PairingToken(randomHex(PairingToken.BYTES))) {

    private val isOpen = AtomicBoolean(true)

    /** A wrong guess does not close the code. Otherwise anyone on the Wi-Fi could stop every pairing. */
    fun use(presented: PairingToken): Boolean {
        // Takes equally long for every wrong token, so the time does not show how much of a guess was right.
        val isRight = secureEquals(token.hex.encodeToByteArray(), presented.hex.encodeToByteArray())
        return isRight && isOpen.compareAndSet(true, false)
    }

    /** Returns false when the code was already used. */
    fun expire(): Boolean = isOpen.compareAndSet(true, false)
}
