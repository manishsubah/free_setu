package com.manishsubah.freesetu.core.storage

import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PeerAddress
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class RoomPairedDevicesTest {

    private val root = createTempDirectory("paired-devices-test")
    private val folder = root.resolve("app")
    private val database = folder.resolve("free-setu.db")
    private var devices = open()

    private val phone = PairedDevice(KeyFingerprint("a".repeat(64)), "Pixel 10", DeviceKind.Phone)
    private val laptop = PairedDevice(
        KeyFingerprint("b".repeat(64)), "office Mac", DeviceKind.Laptop, PeerAddress("192.168.1.5", 48620),
    )

    @AfterTest
    fun tearDown() {
        devices.close()
        root.toFile().deleteRecursively()
    }

    @Test
    fun devicesAreStillThereAfterARestart() = databaseTest {
        assertEquals(emptyList(), devices.all().first())
        devices.save(phone)
        devices.save(laptop)

        devices.close()
        devices = open()
        assertEquals(listOf(laptop, phone), devices.all().first())
    }

    @Test
    fun pairingAgainUpdatesTheDevice() = databaseTest {
        devices.save(laptop)
        val moved = laptop.copy(name = "New name", address = PeerAddress("192.168.1.9", 50000))
        devices.save(moved)
        assertEquals(listOf(moved), devices.all().first())
    }

    @Test
    fun aRemovedDeviceIsStillGoneAfterARestart() = databaseTest {
        val sameName = phone.copy(key = KeyFingerprint("c".repeat(64)))
        listOf(phone, sameName, laptop).forEach { devices.save(it) }
        assertTrue(devices.remove(phone.key))
        assertEquals(listOf(laptop, sameName), devices.all().first())

        devices.close()
        devices = open()
        assertEquals(listOf(laptop, sameName), devices.all().first())
    }

    @Test
    fun removingAnUnknownDeviceChangesNothing() = databaseTest {
        devices.save(laptop)
        assertTrue(devices.remove(phone.key))
        assertEquals(listOf(laptop), devices.all().first())
    }

    /** A name proves nothing, so a stranger with the same name must not replace a paired device. */
    @Test
    fun twoDevicesCanHaveTheSameName() = databaseTest {
        val stranger = phone.copy(key = KeyFingerprint("c".repeat(64)))
        devices.save(phone)
        devices.save(stranger)
        assertEquals(listOf(phone, stranger), devices.all().first())
    }

    @Test
    fun aNewDeviceIsReportedToWhoeverIsWatching() = databaseTest {
        val seen = async { devices.all().first { it.isNotEmpty() } }
        devices.save(phone)
        assertEquals(listOf(phone), seen.await())
    }

    @Test
    fun creatingItDoesNotTouchTheDisk() = databaseTest {
        assertFalse(Files.exists(folder))
        devices.all().first()
        if ("posix" in root.fileSystem.supportedFileAttributeViews()) {
            assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(folder)))
        }
    }

    /** Otherwise the app could never remember a device again. */
    @Test
    fun aDamagedDatabaseIsKeptAsideAndReplaced() = databaseTest {
        devices.save(phone)
        devices.close()
        val healthy = database.readBytes()
        val damaged = listOf(
            "not a database" to "This is not a database. ".repeat(500).encodeToByteArray(),
            "the last page is missing" to healthy.copyOf(healthy.size - 4096),
            "one page is overwritten" to healthy.copyOf().also { it.fill(-1, fromIndex = 4096, toIndex = 8192) },
        )
        damaged.forEach { (problem, content) ->
            database.writeBytes(content)
            devices = open()
            assertEquals(emptyList(), devices.all().first(), problem)
            assertContentEquals(content, folder.resolve("free-setu.db.damaged").readBytes(), problem)

            assertTrue(devices.save(laptop), problem)
            devices.close()
            devices = open()
            assertEquals(listOf(laptop), devices.all().first(), problem)
            devices.close()
        }
    }

    /** This may pass, so it must never cost the user all pairings. */
    @Test
    fun aDatabaseThatCannotBeOpenedIsReportedAndKept() = databaseTest {
        if ("posix" !in root.fileSystem.supportedFileAttributeViews()) return@databaseTest
        devices.save(phone)
        devices.close()
        Files.setPosixFilePermissions(database, emptySet())
        devices = open()
        assertFails { devices.all().first() }
        assertFalse(devices.save(laptop))
        assertFalse(devices.remove(phone.key))

        Files.setPosixFilePermissions(database, PosixFilePermissions.fromString("rw-------"))
        devices = open()
        assertEquals(listOf(phone), devices.all().first())
    }

    private fun open() = roomPairedDevices(Dispatchers.IO, folder)

    private fun databaseTest(block: suspend CoroutineScope.() -> Unit) =
        runBlocking { withTimeout(20.seconds, block) }
}
