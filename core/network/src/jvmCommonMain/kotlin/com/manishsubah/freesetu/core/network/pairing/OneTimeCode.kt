package com.manishsubah.freesetu.core.network.pairing

import com.manishsubah.freesetu.core.domain.PairingToken
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean

/** A secret that opens the door once. Several connections can try at the same moment, and only one can win. */
internal class OneTimeCode(val token: PairingToken = randomToken()) {

    private val isOpen = AtomicBoolean(true)

    /** A wrong guess does not close the code. Otherwise anyone on the Wi-Fi could stop every pairing. */
    fun use(presented: PairingToken): Boolean {
        // Takes equally long for every wrong token, so the time does not show how much of a guess was right.
        val isRight = MessageDigest.isEqual(token.hex.encodeToByteArray(), presented.hex.encodeToByteArray())
        return isRight && isOpen.compareAndSet(true, false)
    }

    /** Returns false when the code was already used. */
    fun expire(): Boolean = isOpen.compareAndSet(true, false)
}

private fun randomToken(): PairingToken {
    val bytes = ByteArray(PairingToken.BYTES).also(SecureRandom()::nextBytes)
    return PairingToken(bytes.joinToString("") { "%02x".format(it) })
}
