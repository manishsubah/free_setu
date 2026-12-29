package com.manishsubah.freesetu.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PeerAddressTest {

    @Test
    fun readsAnAddressWithAndWithoutAPort() {
        assertEquals(PeerAddress("192.168.1.5", 5000), PeerAddress.parse("192.168.1.5:5000"))
        assertEquals(PeerAddress("10.0.2.2", PeerAddress.DEFAULT_PORT), PeerAddress.parse("  10.0.2.2 "))
    }

    @Test
    fun refusesAnythingThatIsNotAnIpv4Address() {
        listOf(
            "", " ", "laptop", "example.com", "1.2.3", "1.2.3.4.5", "256.1.1.1", "1.2.3.-4", "01.2.3.4", "1.2.3.",
            "1.2.3.4:", "1.2.3.4:0", "1.2.3.4:65536", "1.2.3.4:abc", "1.2.3.4:99999999999", "1.2.3.4:1:2", "::1", "١.2.3.4",
        ).forEach { assertNull(PeerAddress.parse(it), "should refuse '$it'") }
    }

    @Test
    fun onlyPrivateAddressesAreOnTheLocalNetwork() {
        listOf("10.0.0.0", "10.255.255.255", "172.16.0.1", "172.31.255.255", "192.168.0.1", "192.168.255.255").forEach {
            assertTrue(PeerAddress.isPrivate(it), it)
            assertTrue(PeerAddress(it, 1).staysLocal, it)
        }
        // This device itself can be reached, but nobody else is there.
        assertFalse(PeerAddress.isPrivate("127.0.0.1"))
        assertTrue(PeerAddress("127.0.0.1", 1).staysLocal)
    }

    /** Attack: addresses that only look local. */
    @Test
    fun otherAddressesNeverCountAsLocal() {
        listOf(
            "8.8.8.8", "9.255.255.255", "11.0.0.1", "172.15.255.255", "172.32.0.1", "192.167.1.1", "192.169.0.1",
            "0.0.0.0", "224.0.0.251", "255.255.255.255", "10.0.0", "10.0.0.256", "010.0.0.1", "10.example.com",
            "127.example.com", "192.168.1.5.example.com", "::1", "::ffff:8.8.8.8", "fe80::1", "",
        ).forEach {
            assertFalse(PeerAddress.isPrivate(it), it)
            assertFalse(PeerAddress.staysLocal(it), it)
        }
    }

    @Test
    fun theUsualPortIsNeitherTypedNorShown() {
        for (address in listOf(PeerAddress("192.168.1.5", 48621), PeerAddress("192.168.1.5", 50000))) {
            assertEquals(address, PeerAddress.parse(address.toShortText(usualPort = 48621), usualPort = 48621))
        }
        assertEquals("192.168.1.5", PeerAddress("192.168.1.5", 48621).toShortText(usualPort = 48621))
        assertEquals("192.168.1.5:50000", PeerAddress("192.168.1.5", 50000).toShortText(usualPort = 48621))
    }
}
