package com.manishsubah.freesetu.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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
    fun theUsualPortIsNeitherTypedNorShown() {
        for (address in listOf(PeerAddress("192.168.1.5", 48621), PeerAddress("192.168.1.5", 50000))) {
            assertEquals(address, PeerAddress.parse(address.toShortText(usualPort = 48621), usualPort = 48621))
        }
        assertEquals("192.168.1.5", PeerAddress("192.168.1.5", 48621).toShortText(usualPort = 48621))
        assertEquals("192.168.1.5:50000", PeerAddress("192.168.1.5", 50000).toShortText(usualPort = 48621))
    }
}
