package com.manishsubah.freesetu.core.network.discovery

import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PeerAddress
import kotlin.test.Test
import kotlin.test.assertEquals

class FindReceiversTest {

    private val office = KeyFingerprint("ab".repeat(32))
    private val home = KeyFingerprint("cd".repeat(32))
    private val stranger = KeyFingerprint("ef".repeat(32))
    private val wifi = PeerAddress("192.168.1.5", 48620)
    private val cable = PeerAddress("10.0.0.5", 48620)

    @Test
    fun findsOnlyPairedLaptops() {
        val services = listOf(service(stranger, PeerAddress("192.168.1.9", 48620)), service(office, wifi, cable))
        assertEquals(mapOf(office to listOf(wifi, cable)), findReceivers(services, setOf(office, home)))
        assertEquals(emptyMap(), findReceivers(services, setOf(home)))
    }

    /** The key check of the connection finds out which one is real. */
    @Test
    fun aCopiedAnnouncementDoesNotHideTheRealOne() {
        val copied = service(office, wifi).copy(addresses = listOf(cable))
        assertEquals(mapOf(office to listOf(cable, wifi)), findReceivers(listOf(copied, service(office, wifi)), setOf(office)))
    }

    @Test
    fun ignoresAnnouncementsItCannotRead() {
        val good = service(office, wifi)
        val broken = listOf(
            good.with("v", "2"),
            good.with("id", null),
            good.with("salt", null),
            good.with("salt", "fedcba9876543210"),
            good.copy(properties = emptyMap()),
            // The hash of a very long salt would only cost time.
            service(office, wifi, salt = "0".repeat(10_000)),
            service(office, wifi, salt = "0123456789abcde|"),
        )
        broken.forEach { assertEquals(emptyMap(), findReceivers(listOf(it), setOf(office)), it.toString().take(200)) }
        assertEquals(mapOf(office to listOf(wifi)), findReceivers(broken + good, setOf(office)))
    }

    /** Files stay on the local network, whatever address somebody announces. */
    @Test
    fun ignoresAddressesOutsideTheLocalNetwork() {
        val outside = listOf("8.8.8.8", "127.0.0.1", "0.0.0.0", "224.0.0.251", "laptop.example.com", "fe80::1", "")
        val service = service(office, *outside.map { PeerAddress(it, 48620) }.toTypedArray(), wifi)
        assertEquals(mapOf(office to listOf(wifi)), findReceivers(listOf(service), setOf(office)))
        val badPorts = service(office, wifi.copy(port = 0), wifi.copy(port = 65536))
        assertEquals(emptyMap(), findReceivers(listOf(badPorts), setOf(office)))
    }

    /** Each address can cost 10 seconds of waiting. */
    @Test
    fun triesOnlyAFewAddresses() {
        val many = List(100) { service(office, PeerAddress("192.168.1.$it", 48620)) }
        assertEquals(3, findReceivers(many, setOf(office)).getValue(office).size)
        assertEquals(mapOf(office to listOf(wifi)), findReceivers(List(5) { service(office, wifi) }, setOf(office)))
    }

    private fun service(key: KeyFingerprint, vararg addresses: PeerAddress, salt: String = "0123456789abcdef") =
        FoundService(addresses.toList(), receiverAnnouncement(key, 48620, salt).properties)

    private fun FoundService.with(name: String, value: String?) =
        copy(properties = if (value == null) properties - name else properties + (name to value))
}
