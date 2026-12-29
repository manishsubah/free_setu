package com.manishsubah.freesetu.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class PairingInvitationTest {

    private val key = "a1".repeat(32)
    private val token = "b2".repeat(16)
    private val invitation = PairingInvitation(
        listOf(PeerAddress("192.168.1.5", 50123), PeerAddress("10.0.0.7", 50123)), KeyFingerprint(key), PairingToken(token),
    )

    @Test
    fun aScannedCodeGivesTheSameInvitation() {
        assertEquals("freesetu|1|192.168.1.5:50123,10.0.0.7:50123|$key|$token", invitation.toQrText())
        assertEquals(invitation, PairingInvitation.fromQrText(invitation.toQrText()))
    }

    @Test
    fun otherCodesAreRefused() {
        val address = "192.168.1.5:50123"
        listOf(
            "",
            "https://example.com",
            "WIFI:T:WPA;S:Home;P:secret;;",
            "other|1|$address|$key|$token",
            "freesetu|2|$address|$key|$token",
            "freesetu|1||$key|$token",
            "freesetu|1|example.com:80|$key|$token",
            "freesetu|1|$address,|$key|$token",
            "freesetu|1|$address:99|$key|$token",
            "freesetu|1|${List(5) { address }.joinToString(",")}|$key|$token",
            "freesetu|1|$address|${key.dropLast(1)}|$token",
            "freesetu|1|$address|${key.uppercase()}|$token",
            "freesetu|1|$address|$key|",
            "freesetu|1|$address|$key|${token}00",
            "freesetu|1|$address|$key|$token|more",
            "freesetu|1|$address|$key",
            invitation.toQrText() + " ".repeat(1000),
        ).forEach { assertNull(PairingInvitation.fromQrText(it), it) }
    }

    /** Attack: a printed code that would lead this device to a server on the internet. */
    @Test
    fun codesWithAnAddressOutsideTheLocalNetworkAreRefused() {
        listOf("8.8.8.8", "172.15.0.1", "172.32.0.1", "192.169.0.1", "11.0.0.1", "0.0.0.0", "255.255.255.255").forEach {
            assertNull(PairingInvitation.fromQrText("freesetu|1|$it:50123|$key|$token"), it)
            assertNull(PairingInvitation.fromQrText("freesetu|1|192.168.1.5:50123,$it:50123|$key|$token"), it)
        }
    }

    @Test
    fun theSecretIsNeverPrinted() {
        assertFalse(token in invitation.toString())
        assertFalse(token in "${invitation.token}")
        assertFailsWith<IllegalArgumentException> { PairingToken("short") }
    }
}
