package com.manishsubah.freesetu.core.network.discovery

import com.manishsubah.freesetu.core.domain.DeviceName
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.WaitingLaptop
import com.manishsubah.freesetu.core.network.pairing.name
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PairingAnnouncementTest {

    private val office = WaitingLaptop(name("Office Mac"), PeerAddress("192.168.1.5", 48621))
    private val home = WaitingLaptop(name("Home PC"), PeerAddress("192.168.1.9", 50000))

    /** If this changes, devices with different app versions cannot find each other. */
    @Test
    fun theAnnouncementDoesNotChangeByAccident() {
        val expected = AnnouncedService(
            type = "_freesetu-pair._tcp",
            name = "freesetu-01234567",
            port = 48621,
            properties = mapOf("v" to "1", "name" to "Office Mac"),
        )
        assertEquals(expected, pairingAnnouncement(office.name, 48621, random = "01234567"))
    }

    /** The format allows 255 bytes for each property, with its key. */
    @Test
    fun theLongestNameFits() {
        listOf("漢", "😀").forEach { character ->
            val name = name(character.repeat(DeviceName.MAX_LENGTH))
            val property = "name=" + pairingAnnouncement(name, 48621, random = "01234567").properties.getValue("name")
            assertTrue(property.encodeToByteArray().size <= 255)
        }
    }

    /** Otherwise the rows would jump while the user wants to tap one. */
    @Test
    fun findsLaptopsInAFixedOrder() {
        val services = listOf(service(office), service(home))
        assertEquals(listOf(home, office), findWaitingLaptops(services))
        assertEquals(listOf(home, office), findWaitingLaptops(services.reversed()))
    }

    @Test
    fun twoLaptopsWithTheSameNameAreBothShown() {
        val other = office.copy(address = PeerAddress("192.168.1.7", 48621))
        assertEquals(listOf(office, other), findWaitingLaptops(listOf(service(other), service(office))))
    }

    /** The screen needs one row for each address. */
    @Test
    fun oneAddressIsShownOnce() {
        val copies = List(3) { service(office.copy(name = name("Mac $it"))) }
        assertEquals(1, findWaitingLaptops(copies).size)
    }

    @Test
    fun ignoresAnnouncementsItCannotRead() {
        val good = service(office)
        val broken = listOf(
            good.copy(properties = good.properties + ("v" to "2")),
            good.copy(properties = good.properties - "name"),
            good.copy(properties = good.properties + ("name" to "\u202E\n ")),
            good.copy(properties = emptyMap()),
            good.copy(addresses = emptyList()),
        )
        broken.forEach { assertEquals(emptyList(), findWaitingLaptops(listOf(it)), it.toString()) }
        assertEquals(listOf(office), findWaitingLaptops(broken + good))
    }

    /** A name from the network can contain characters that turn the text around or add lines. */
    @Test
    fun cleansTheName() {
        val service = service(office).let { it.copy(properties = it.properties + ("name" to "\u202EOffice\n Mac")) }
        assertEquals(listOf(office), findWaitingLaptops(listOf(service)))
    }

    /** The phone must never connect to a computer on the internet. */
    @Test
    fun ignoresAddressesOutsideTheLocalNetwork() {
        val outside = listOf("8.8.8.8", "127.0.0.1", "laptop.example.com", "fe80::1").map { PeerAddress(it, 48621) }
        assertEquals(emptyList(), findWaitingLaptops(outside.map { service(office.copy(address = it)) }))
        val mixed = service(office).copy(addresses = outside + office.address)
        assertEquals(listOf(office), findWaitingLaptops(listOf(mixed)))
    }

    private fun service(laptop: WaitingLaptop) = FoundService(
        addresses = listOf(laptop.address),
        properties = pairingAnnouncement(laptop.name, laptop.address.port, random = "01234567").properties,
    )
}
