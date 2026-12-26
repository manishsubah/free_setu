package com.manishsubah.freesetu.core.storage

import androidx.room3.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.DeviceName
import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PartialFileId
import com.manishsubah.freesetu.core.domain.SafeFileName
import com.manishsubah.freesetu.core.domain.TransferEntry
import com.manishsubah.freesetu.core.domain.UnfinishedTransfer
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class RoomRestartTest {
    @Test
    fun nameAndResetSurviveRestart() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "device-name-${UUID.randomUUID()}.db"
        fun open() = RoomPairedDevices(Dispatchers.IO) { Room.databaseBuilder<AppDatabase>(context, name) }
        var data = open()
        try {
            assertEquals(null, data.localName.read())
            data.localName.write(DeviceName.from("Pixel 📱"))
            data.close()
            data = open()
            assertEquals("Pixel 📱", data.localName.read()?.value)
            data.localName.write(null)
            data.close()
            data = open()
            assertEquals(null, data.localName.read())
        } finally {
            data.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun bothDirectionsSurviveRestartWithoutDuplicates() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "history-${UUID.randomUUID()}.db"
        fun open() = RoomPairedDevices(Dispatchers.IO) { Room.databaseBuilder<AppDatabase>(context, name) }
        val peer = PairedDevice(KeyFingerprint("a".repeat(64)), "Desktop", DeviceKind.Laptop)
        var data = open()
        try {
            assertTrue(data.save(peer))
            for (incoming in listOf(true, false)) {
                val file = TransferEntry(FileOffer(SafeFileName.from("report.pdf"), 123))
                val record = UnfinishedTransfer("id-$incoming", peer.key, incoming, System.currentTimeMillis(), listOf(file))
                assertTrue(data.unfinished.start(record))
                repeat(2) { data.unfinished.completed(record.id, 0) }
                data.unfinished.remove(record.id)
            }
            data.close()
            data = open()
            assertEquals(listOf(false, true), data.history.page().first().map { it.incoming })
            assertEquals(true, data.history.page(limit = 1, incoming = true).first().single().incoming)
            assertEquals(false, data.history.page(limit = 1, incoming = false).first().single().incoming)
            data.history.clear()
            assertTrue(data.history.page().first().isEmpty())
        } finally {
            data.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun acceptedBatchSurvivesDatabaseReopen() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "restart-${UUID.randomUUID()}.db"
        fun open() = RoomPairedDevices(Dispatchers.IO) { Room.databaseBuilder<AppDatabase>(context, name) }
        val peer = PairedDevice(KeyFingerprint("a".repeat(64)), "Desktop", DeviceKind.Laptop)
        val file = TransferEntry(FileOffer(SafeFileName.from("report.pdf"), 123))
        val record = UnfinishedTransfer("received", peer.key, true, System.currentTimeMillis(), listOf(file))
        val partial = PartialFileId("42")
        var data = open()
        try {
            assertTrue(data.save(peer))
            assertTrue(data.unfinished.start(record))
            assertTrue(data.unfinished.opened(record.id, 0, partial))
            data.close()
            data = open()
            assertEquals(record.copy(files = listOf(file.copy(partial = partial))), data.unfinished.pending(peer.key).single())
        } finally {
            data.close()
            context.deleteDatabase(name)
        }
    }
}
