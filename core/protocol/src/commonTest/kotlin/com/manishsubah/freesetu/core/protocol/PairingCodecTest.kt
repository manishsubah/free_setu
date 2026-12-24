package com.manishsubah.freesetu.core.protocol

import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.DeviceName
import com.manishsubah.freesetu.core.domain.PairingToken
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs

class PairingCodecTest {

    private val token = "0123456789abcdef".repeat(2)
    private val name = checkNotNull(DeviceName.from("Pixel 10"))
    private val request = PairRequest(PairingToken(token), name, DeviceKind.Phone, port = 48620)
    private val hash = "0123456789abcdef".repeat(4)
    private val matchOffer = MatchOffer(Commitment(hash), name, DeviceKind.Phone, port = 48620)
    private val matchNumber = MatchNumber(MatchingNumber(hash), name, DeviceKind.Laptop)
    private val matchReveal = MatchReveal(MatchingNumber(hash))

    @Test
    fun messagesArriveUnchanged() {
        val messages = PairRefusal.entries.map(::PairRefused) + request + PairAccepted(name, DeviceKind.Laptop, 48620) +
            matchOffer + matchNumber + matchReveal + MatchConfirmed + request.copy(port = null) + matchOffer.copy(port = null)
        messages.forEach { assertEquals(it, decode(PairingCodec.encode(it))) }
    }

    /** Other versions of the app must understand these bytes, so a change here needs a new protocol version. */
    @Test
    fun theFormatDoesNotChangeByAccident() {
        assertEquals("""{"token":"$token","name":"Pixel 10","kind":"phone","port":48620}""", json(request))
        // This device cannot receive right now.
        assertEquals("""{"token":"$token","name":"Pixel 10","kind":"phone"}""", json(request.copy(port = null)))
        assertEquals("""{"name":"Pixel 10","kind":"laptop","port":5}""", json(PairAccepted(name, DeviceKind.Laptop, 5)))
        assertEquals("""{"reason":"code_not_valid"}""", json(PairRefused(PairRefusal.CodeNotValid)))
        assertEquals("""{"commitment":"$hash","name":"Pixel 10","kind":"phone","port":48620}""", json(matchOffer))
        assertEquals("""{"number":"$hash","name":"Pixel 10","kind":"laptop"}""", json(matchNumber))
        assertEquals("""{"number":"$hash"}""", json(matchReveal))
        assertEquals("{}", json(MatchConfirmed))
    }

    /** A connection for pairing is open to every device, so it must not understand files at all. */
    @Test
    fun pairingAndFilesNeverMix() {
        val pairing = setOf(
            FrameType.PairRequest, FrameType.PairAccepted, FrameType.PairRefused,
            FrameType.MatchOffer, FrameType.MatchNumber, FrameType.MatchReveal, FrameType.MatchConfirmed,
        )
        (FrameType.entries - pairing).forEach { type ->
            assertFailsWith<ProtocolException>("$type while pairing") { decode(rawFrame(type, "{}")) }
        }
        pairing.forEach { type ->
            assertFailsWith<ProtocolException>("$type during a transfer") { decodeFrame(rawFrame(type, "{}")) }
        }
        assertFailsWith<ProtocolException> { decodeFrame(PairingCodec.encode(request)) }
    }

    @Test
    fun namesFromTheNetworkAreCleaned() {
        val frame = rawFrame(FrameType.PairRequest, """{"token":"$token","name":"A\n\u202e${"b".repeat(500)}","kind":"phone"}""")
        assertEquals("A " + "b".repeat(38), assertIs<PairRequest>(decode(frame)).name.value)
    }

    @Test
    fun wrongMessagesAreRefused() {
        mapOf(
            FrameType.PairRequest to listOf(
                """{"token":"","name":"a","kind":"phone"}""",
                """{"token":"${token}00","name":"a","kind":"phone"}""",
                """{"token":"$token","name":" ","kind":"phone"}""",
                """{"token":"$token","name":"a","kind":"toaster"}""",
                """{"token":"$token","name":"a"}""",
                """{"token":"$token","name":"a","kind":"phone","admin":true}""",
                """{"token":"$token","name":"a","kind":"phone","port":0}""",
                """{"token":"$token","name":"a","kind":"phone","port":"abc"}""",
                "[]", "null", "{",
            ),
            FrameType.PairAccepted to listOf(0, -1, 65536).map { """{"name":"a","kind":"laptop","port":$it}""" },
            FrameType.MatchOffer to listOf(
                """{"commitment":"${hash}0","name":"a","kind":"phone"}""",
                """{"commitment":"$hash","name":"\n","kind":"phone"}""",
                """{"commitment":"$hash","name":"a","kind":"phone","port":65536}""",
            ),
            FrameType.MatchNumber to listOf("""{"number":"${"G".repeat(64)}","name":"a","kind":"laptop"}"""),
            FrameType.MatchReveal to listOf("""{"number":""}""", "{}"),
            FrameType.MatchConfirmed to listOf("""{"code":"482913"}""", "[]"),
            FrameType.PairRefused to listOf("""{"reason":"other"}""", "{}"),
        ).forEach { (type, payloads) ->
            payloads.forEach { payload ->
                val error = assertFailsWith<ProtocolException>(payload) { decode(rawFrame(type, payload)) }
                assertFalse(token in error.stackTraceToString(), "The secret must not reach a log")
            }
        }
    }

    private fun decode(frame: ByteArray): PairingMessage {
        val header = FrameHeader.read(frame.copyOf(FrameHeader.SIZE))
        return PairingCodec.decode(header, frame.copyOfRange(FrameHeader.SIZE, frame.size))
    }

    private fun json(message: PairingMessage) =
        PairingCodec.encode(message).drop(FrameHeader.SIZE).toByteArray().decodeToString()
}
