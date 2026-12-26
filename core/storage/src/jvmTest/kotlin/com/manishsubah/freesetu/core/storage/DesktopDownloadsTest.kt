package com.manishsubah.freesetu.core.storage

import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.SafeFileName
import com.manishsubah.freesetu.core.domain.TransferEntry
import com.manishsubah.freesetu.core.domain.UnfinishedTransfer
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.util.UUID
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

class DesktopDownloadsTest {
    private val root = Files.createTempDirectory("setu-downloads").toRealPath()
    private val default = root.resolve("Downloads/Free Setu")
    private val privateFolder = root.resolve("private")
    private val chosen = Files.createDirectory(root.resolve("New folder"))
    private val name = SafeFileName.from("sample.txt")
    private var data = roomPairedDevices(Dispatchers.IO, privateFolder)

    private fun downloads() = DesktopDownloads(data.downloadFolder, default, privateFolder, Dispatchers.IO)

    @OptIn(ExperimentalPathApi::class)
    @AfterTest
    fun cleanup() {
        data.close()
        root.deleteRecursively()
    }

    @Test
    fun originalFolderIsUsedForResumeEvenAfterResetAndRestart() = runBlocking {
        val peer = PairedDevice(KeyFingerprint("a".repeat(64)), "Phone", DeviceKind.Phone)
        assertTrue(data.save(peer))
        val settings = downloads()
        assertEquals(default, settings.current())
        settings.choose(chosen)
        val sink = settings.forTransfer(null)
        val id = sink.create(name).use {
            it.write(byteArrayOf(1), 1)
            it.keep()
            it.id
        }
        val batch = UnfinishedTransfer(
            "batch", peer.key, true, System.currentTimeMillis(),
            listOf(TransferEntry(FileOffer(name, 2), partial = id)), sink.customFolder,
        )
        assertTrue(data.unfinished.start(batch))
        data.close()
        data = roomPairedDevices(Dispatchers.IO, privateFolder)
        val restarted = downloads()
        assertEquals(chosen, restarted.current())
        assertEquals(null, restarted.forTransfer(batch.copy(customFolder = null)).customFolder)
        restarted.reset()
        val pending = data.unfinished.pending(peer.key).single()
        val original = restarted.forTransfer(pending)
        assertEquals(1L, original.read(id)?.use { it.size })
        requireNotNull(original.reopen(id, name)).use {
            it.write(byteArrayOf(2), 1)
            it.finish()
        }
        assertTrue(Files.readAllBytes(chosen.resolve(name.value)).contentEquals(byteArrayOf(1, 2)))
        assertEquals(null, restarted.forTransfer(null).customFolder)
        assertFalse(Files.exists(default))
    }

    @Test
    fun anInvalidChoiceCannotReplaceTheLastValidFolder() = runBlocking {
        val settings = downloads()
        settings.choose(chosen)
        val file = Files.createFile(root.resolve("ordinary.txt"))
        for (path in listOf(file, root.resolve("missing"), privateFolder, root.root, Path.of("relative"))) {
            assertFailsWith<IOException> { settings.choose(path) }
            assertEquals(chosen, settings.current())
        }
        assertEquals(0L, Files.list(chosen).use { it.count() })
    }

    @Test
    fun aMissingOrRedirectedFolderNeverFallsBackOrGetsRecreated() = runBlocking {
        val settings = downloads()
        settings.choose(chosen)
        val sink = settings.forTransfer(null)
        Files.delete(chosen)
        assertFailsWith<IOException> { settings.forTransfer(null) }
        assertFailsWith<IOException> { sink.create(name) }
        assertFalse(Files.exists(chosen))
        assertFalse(Files.exists(default))
        if ("posix" in root.fileSystem.supportedFileAttributeViews()) {
            Files.createSymbolicLink(chosen, privateFolder)
            assertFailsWith<IOException> { settings.choose(chosen) }
            assertFailsWith<IOException> { settings.forTransfer(null) }
            assertFailsWith<IOException> { sink.create(name) }
        }
    }

    @Test
    fun customCleanupLeavesOtherApplicationsPartialsAndExistingFilesAlone() = runBlocking {
        val settings = downloads()
        settings.choose(chosen)
        val unrelated = Files.createFile(chosen.resolve(".${UUID.randomUUID()}.part"))
        val stale = Files.createFile(chosen.resolve(".free-setu-${UUID.randomUUID()}.part"))
        for (path in listOf(unrelated, stale)) Files.setLastModifiedTime(path, FileTime.fromMillis(1))
        val existing = Files.writeString(chosen.resolve(name.value), "mine")
        val result = settings.forTransfer(null).create(name).use { it.finish() }
        assertEquals("sample (2).txt", result.value)
        assertEquals("mine", Files.readString(existing))
        assertTrue(Files.exists(unrelated))
        assertFalse(Files.exists(stale))
    }
}
