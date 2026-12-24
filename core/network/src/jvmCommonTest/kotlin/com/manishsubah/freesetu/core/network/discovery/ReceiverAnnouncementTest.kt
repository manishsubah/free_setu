package com.manishsubah.freesetu.core.network.discovery

import com.manishsubah.freesetu.core.domain.KeyFingerprint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals

class ReceiverAnnouncementTest {

    private val key = KeyFingerprint("ab".repeat(32))
    private val salt = "0123456789abcdef"

    /** Calculated with another program. If this changes, devices with different app versions cannot find each other. */
    @Test
    fun theAnnouncementDoesNotChangeByAccident() {
        val expected = AnnouncedService(
            type = "_freesetu._tcp",
            name = "freesetu-01234567",
            port = 48620,
            properties = mapOf("v" to "1", "salt" to salt, "id" to "3aa921e675d04b4c"),
        )
        assertEquals(expected, receiverAnnouncement(key, 48620, salt))
        assertEquals("ad9b7a7403a2d53f", receiverAnnouncement(key, 48620, "fedcba9876543210").properties["id"])
    }

    @Test
    fun anotherDeviceHasAnotherId() {
        val other = KeyFingerprint("cd".repeat(32))
        assertNotEquals(
            receiverAnnouncement(key, 48620, salt).properties["id"],
            receiverAnnouncement(other, 48620, salt).properties["id"],
        )
    }

    @Test
    fun theKeyIsNotInTheAnnouncement() {
        assertFalse(receiverAnnouncement(key, 48620, salt).toString().contains(key.hex.take(8)))
    }
}
