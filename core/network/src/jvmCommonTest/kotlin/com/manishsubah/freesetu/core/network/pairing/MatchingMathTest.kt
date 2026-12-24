package com.manishsubah.freesetu.core.network.pairing

import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.protocol.MatchingNumber
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class MatchingMathTest {

    private val guestKey = KeyFingerprint("1".repeat(64))
    private val hostKey = KeyFingerprint("2".repeat(64))
    private val guestNumber = MatchingNumber("3".repeat(64))
    private val hostNumber = MatchingNumber("4".repeat(64))
    private val math = MatchingMath(guestKey, hostKey)

    /** Calculated with another program. Different versions of the app must agree, so these must never change. */
    @Test
    fun theResultsDoNotChangeByAccident() {
        assertEquals("1c172d6efcebfdbed0aef501bf8ffba8af7e182f7fd224c94658d855d7d58346", math.commitment(guestNumber).hex)
        assertEquals("166202", math.code(guestNumber, hostNumber).digits)
        assertEquals("076127", math.code(guestNumber, MatchingNumber("%064x".format(14))).digits)
    }

    /** If one of them had no effect, an attacker could replace it and nobody would see it. */
    @Test
    fun everyValueChangesTheResults() {
        val other = MatchingNumber("5".repeat(64))
        val otherKey = KeyFingerprint("5".repeat(64))
        val code = math.code(guestNumber, hostNumber)
        assertNotEquals(code, math.code(other, hostNumber))
        assertNotEquals(code, math.code(guestNumber, other))
        assertNotEquals(code, MatchingMath(otherKey, hostKey).code(guestNumber, hostNumber))
        assertNotEquals(code, MatchingMath(guestKey, otherKey).code(guestNumber, hostNumber))

        val commitment = math.commitment(guestNumber)
        assertNotEquals(commitment, math.commitment(other))
        assertNotEquals(commitment, MatchingMath(otherKey, hostKey).commitment(guestNumber))
        assertNotEquals(commitment, MatchingMath(guestKey, otherKey).commitment(guestNumber))
    }
}
