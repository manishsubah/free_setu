package com.manishsubah.freesetu.core.network.pairing

import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.MatchingCode
import com.manishsubah.freesetu.core.network.toHex
import com.manishsubah.freesetu.core.protocol.Commitment
import com.manishsubah.freesetu.core.protocol.MatchingNumber
import com.manishsubah.freesetu.core.network.sha256

private const val PURPOSE = "freesetu-matching-1"
private const val POSSIBLE_CODES = 1_000_000uL

/**
 * What both devices calculate from the keys they really see. The guest is the device that connected.
 *
 * An attacker in the middle has its own key, so the two sides calculate with different keys.
 */
internal class MatchingMath(private val guest: KeyFingerprint, private val host: KeyFingerprint) {

    fun commitment(guestNumber: MatchingNumber) = Commitment(hash("commitment", listOf(guestNumber)).toHex())

    fun code(guestNumber: MatchingNumber, hostNumber: MatchingNumber): MatchingCode {
        val number = hash("code", listOf(guestNumber, hostNumber)).take(8)
            .fold(0uL) { value, byte -> (value shl 8) or byte.toUByte().toULong() } % POSSIBLE_CODES
        return MatchingCode(number.toString().padStart(MatchingCode.LENGTH, '0'))
    }

    /** All values have a fixed length, so two different inputs can never give the same text. */
    private fun hash(use: String, numbers: List<MatchingNumber>): ByteArray {
        val text = (listOf(PURPOSE, use, guest.hex, host.hex) + numbers.map { it.hex }).joinToString("|")
        return sha256(text.encodeToByteArray())
    }
}
