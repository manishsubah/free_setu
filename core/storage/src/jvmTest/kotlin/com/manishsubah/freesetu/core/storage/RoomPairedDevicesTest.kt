package com.manishsubah.freesetu.core.storage

import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.DeviceName
import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.SafeFileName
import com.manishsubah.freesetu.core.domain.TransferEntry
import com.manishsubah.freesetu.core.domain.UnfinishedTransfer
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

    private fun record() = UnfinishedTransfer(
        "batch", phone.key, true, System.currentTimeMillis(),
        List(3) { TransferEntry(FileOffer(SafeFileName.from("repeat.txt"), 5_000_000_000L)) },
    )

    @Test
    fun restartPreservesOrderPartialBytesAndPublishedFiles() = databaseTest {
        assertTrue(devices.save(phone))
        val batch = record()
        val sink = FolderSink(root)
        val partial = sink.create(batch.files[1].offer.name)
        partial.use {
            it.write(byteArrayOf(1, 2), 2)
            it.keep()
        }
        val store = devices.unfinished
        assertTrue(store.start(batch))
        store.completed(batch.id, 0)
        assertTrue(store.opened(batch.id, 1, partial.id))
        assertFalse(store.start(batch))
        devices.close()
        devices = open()
        val loaded = devices.unfinished.pending(phone.key).single()
        assertEquals(batch.copy(files = listOf(
            batch.files[0].copy(completed = true), batch.files[1].copy(partial = partial.id), batch.files[2],
        )), loaded)
        assertEquals(2L, FolderSink(root).read(requireNotNull(loaded.files[1].partial))?.use { it.size })
        assertTrue(devices.unfinished.pending(laptop.key).isEmpty())
        devices.unfinished.remove(batch.id)
        assertTrue(devices.unfinished.pending(phone.key).isEmpty())
    }

    @Test
    fun outgoingReferencesSurviveRestartButNotUnpairing() = databaseTest {
        val batch = record().copy(incoming = false, files = record().files.map { it.copy(source = "content://test/1") })
        assertFalse(devices.unfinished.start(batch))
        assertTrue(devices.save(phone))
        assertTrue(devices.unfinished.start(batch))
        devices.close()
        devices = open()
        assertEquals(listOf(batch), devices.unfinished.pending(phone.key))
        assertTrue(devices.remove(phone.key))
        assertTrue(devices.save(phone))
        assertTrue(devices.unfinished.pending(phone.key).isEmpty())
    }

    @Test
    fun expiredBatchesAreRemoved() = databaseTest {
        assertTrue(devices.save(phone))
        assertTrue(devices.unfinished.start(record().copy(startedAtMillis = 1)))
        assertTrue(devices.unfinished.pending(phone.key).isEmpty())
    }

    @Test
    fun versionOneMigratesWithoutLosingPairings() = databaseTest {
        Files.createDirectories(folder)
        val connection = androidx.sqlite.driver.bundled.BundledSQLiteDriver().open(database.toString())
        try {
            fun execute(sql: String) = connection.prepare(sql).use { it.step() }
            execute("CREATE TABLE paired_device (key TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, " +
                "kind TEXT NOT NULL, host TEXT, port INTEGER)")
            execute("INSERT INTO paired_device VALUES ('${phone.key.hex}', 'Pixel 10', 'Phone', NULL, NULL)")
            execute("PRAGMA user_version = 1")
        } finally {
            connection.close()
        }
        assertEquals(listOf(phone), devices.all().first())
        assertTrue(devices.unfinished.start(record()))
    }

    @Test
    fun duplicateConfirmationsAndRepeatedNamesSurviveRestartOncePerPosition() = databaseTest {
        assertTrue(devices.save(phone))
        val store = devices.unfinished
        assertTrue(store.start(record()))
        assertTrue(devices.history.page().first().isEmpty())
        val updates = List(8) { async { store.completed("batch", 0, "repeat (2).txt") } }
        updates.forEach { it.await() }
        store.completed("batch", 1)
        store.completed("batch", 99)
        store.remove("batch")
        devices.close()
        devices = open()
        val rows = devices.history.page().first()
        assertEquals(listOf("repeat.txt", "repeat (2).txt"), rows.map { it.fileName })
        assertTrue(rows.all { it.incoming && it.size == 5_000_000_000L && it.deviceName == phone.name })
        assertEquals(rows.take(1), devices.history.page(limit = 1).first())
        assertEquals(rows.drop(1), devices.history.page(beforeId = rows.first().id).first())
        assertFails { devices.history.page(limit = -1) }
    }

    @Test
    fun historyUpdatesLiveAndClearingCannotRecreateConfirmedFiles() = databaseTest {
        assertTrue(devices.save(phone))
        val store = devices.unfinished
        val batch = record().copy(incoming = false)
        assertTrue(store.start(batch))
        val update = async { devices.history.page().first { it.isNotEmpty() }.single() }
        store.completed(batch.id, 1)
        assertFalse(update.await().incoming)
        devices.history.clear()
        store.completed(batch.id, 1)
        assertTrue(devices.history.page().first().isEmpty())
        assertTrue(store.pending(phone.key).single().files[1].completed)
        assertEquals(listOf(phone), devices.all().first())
    }

    @Test
    fun versionFiveUpgradeDefaultsToTheOriginalDestination() = databaseTest {
        assertTrue(devices.save(phone))
        assertTrue(devices.unfinished.start(record()))
        val pending = devices.unfinished.pending(phone.key)
        devices.close()
        val connection = androidx.sqlite.driver.bundled.BundledSQLiteDriver().open(database.toString())
        try {
            connection.prepare("ALTER TABLE unfinished DROP COLUMN customFolder").use { it.step() }
            connection.prepare("DROP TABLE download_folder").use { it.step() }
            connection.prepare("PRAGMA user_version = 5").use { it.step() }
        } finally {
            connection.close()
        }
        devices = open()
        assertEquals(null, devices.downloadFolder.read())
        assertEquals(pending, devices.unfinished.pending(phone.key))
    }

    @Test
    fun versionFourUpgradeKeepsPeerHistoryAndPartialBatchWhenNameChanges() = databaseTest {
        assertTrue(devices.save(phone))
        assertTrue(devices.unfinished.start(record()))
        devices.unfinished.completed("batch", 0)
        val history = devices.history.page().first()
        val pending = devices.unfinished.pending(phone.key)
        devices.close()
        val connection = androidx.sqlite.driver.bundled.BundledSQLiteDriver().open(database.toString())
        try {
            connection.prepare("ALTER TABLE unfinished DROP COLUMN customFolder").use { it.step() }
            connection.prepare("DROP TABLE download_folder").use { it.step() }
            connection.prepare("DROP TABLE local_device_name").use { it.step() }
            connection.prepare("PRAGMA user_version = 4").use { it.step() }
        } finally {
            connection.close()
        }
        devices = open()
        assertEquals(null, devices.localName.read())
        devices.localName.write(DeviceName.from("First"))
        devices.localName.write(DeviceName.from("Second"))
        devices.close()
        devices = open()
        assertEquals("Second", devices.localName.read()?.value)
        devices.localName.write(null)
        devices.close()
        devices = open()
        assertEquals(null, devices.localName.read())
        assertEquals(listOf(phone), devices.all().first())
        assertEquals(history, devices.history.page().first())
        assertEquals(pending, devices.unfinished.pending(phone.key))
    }

    @Test
    fun versionThreeKeepsExistingHistoryWhenAddingTheDirectionIndex() = databaseTest {
        assertTrue(devices.save(phone))
        assertTrue(devices.unfinished.start(record()))
        devices.unfinished.completed("batch", 0)
        val expected = devices.history.page().first()
        devices.close()
        val connection = androidx.sqlite.driver.bundled.BundledSQLiteDriver().open(database.toString())
        try {
            fun execute(sql: String) = connection.prepare(sql).use { it.step() }
            execute("ALTER TABLE unfinished DROP COLUMN customFolder")
            execute("DROP TABLE download_folder")
            execute("DROP TABLE local_device_name")
            execute("DROP INDEX index_transfer_history_incoming_id")
            execute("PRAGMA user_version = 3")
        } finally {
            connection.close()
        }
        devices = open()
        assertEquals(expected, devices.history.page(incoming = true).first())
        assertTrue(devices.unfinished.pending(phone.key).single().files.first().completed)
    }

    @Test
    fun directionFilteringHappensBeforeThePageLimit() = databaseTest {
        assertTrue(devices.save(phone))
        for (incoming in listOf(true, false)) {
            val batch = record().copy(id = "batch-$incoming", incoming = incoming)
            assertTrue(devices.unfinished.start(batch))
            repeat(3) { devices.unfinished.completed(batch.id, it) }
            devices.unfinished.remove(batch.id)
        }
        val first = devices.history.page(limit = 2, incoming = true).first()
        assertEquals(2, first.size)
        assertTrue(first.all { it.incoming })
        val last = devices.history.page(first.last().id, 2, incoming = true).first().single()
        assertTrue(last.incoming && last.id < first.last().id)
        assertEquals(3, devices.history.page(incoming = false).first().count { !it.incoming })
    }

    @Test
    fun versionTwoMigratesWithAnActiveTransfer() = databaseTest {
        Files.createDirectories(folder)
        val connection = androidx.sqlite.driver.bundled.BundledSQLiteDriver().open(database.toString())
        try {
            fun execute(sql: String) = connection.prepare(sql).use { it.step() }
            execute("CREATE TABLE paired_device (key TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, " +
                "kind TEXT NOT NULL, host TEXT, port INTEGER)")
            execute("CREATE TABLE unfinished (id TEXT NOT NULL, position INTEGER NOT NULL, peer TEXT NOT NULL, " +
                "incoming INTEGER NOT NULL, started INTEGER NOT NULL, name TEXT NOT NULL, size INTEGER NOT NULL, " +
                "source TEXT, partial TEXT, completed INTEGER NOT NULL, PRIMARY KEY(id, position), " +
                "FOREIGN KEY(peer) REFERENCES paired_device(key) ON DELETE CASCADE)")
            execute("CREATE INDEX index_unfinished_peer ON unfinished(peer)")
            execute("INSERT INTO paired_device VALUES ('${phone.key.hex}', 'Pixel 10', 'Phone', NULL, NULL)")
            execute("INSERT INTO unfinished VALUES ('batch', 0, '${phone.key.hex}', 1, " +
                "${System.currentTimeMillis()}, 'old.txt', 25, NULL, '42', 0)")
            execute("PRAGMA user_version = 2")
        } finally {
            connection.close()
        }
        assertTrue(devices.history.page().first().isEmpty())
        assertEquals("42", devices.unfinished.pending(phone.key).single().files.single().partial?.value)
        devices.unfinished.completed("batch", 0)
        assertEquals("old.txt", devices.history.page().first().single().fileName)
    }

    private fun open() = roomPairedDevices(Dispatchers.IO, folder)

    private fun databaseTest(block: suspend CoroutineScope.() -> Unit) =
        runBlocking { withTimeout(20.seconds, block) }
}
