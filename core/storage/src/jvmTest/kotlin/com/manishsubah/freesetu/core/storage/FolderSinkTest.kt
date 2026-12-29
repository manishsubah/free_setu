package com.manishsubah.freesetu.core.storage

import com.manishsubah.freesetu.core.domain.SafeFileName
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.UserDefinedFileAttributeView
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createDirectories
import kotlin.io.path.createDirectory
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.setLastModifiedTime
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FolderSinkTest : FileSinkContract() {

    private val root: Path = Files.createTempDirectory("freesetu-test")
    private val folder = root.resolve("Downloads/Free Setu")
    override val sink = FolderSink(folder)

    override fun afterRestart() = FolderSink(folder)

    override fun savedFiles() = visibleFiles().associate { it.name to it.readText() }

    @OptIn(ExperimentalPathApi::class)
    @AfterTest
    fun tearDown() = root.deleteRecursively()

    @Test
    fun createsTheFolderOnlyWhenItIsNeeded() {
        sink.hasSpaceFor(5)
        assertFalse(folder.exists())
    }

    @Test
    fun anUnfinishedFileLeavesNoHiddenFile() {
        sink.create(SafeFileName.from("note.txt")).use { it.write(ByteArray(10), 10) }
        assertEquals(emptyList(), folder.listDirectoryEntries())
    }

    /** Nobody continues them any more, and they are hidden, so the user could not find them. */
    @Test
    fun oldUnfinishedFilesAreDeleted() {
        folder.createDirectories()
        val old = folder.resolve(".${UUID.randomUUID()}.part").aged(days = 8)
        val recent = folder.resolve(".${UUID.randomUUID()}.part").aged(days = 6)
        val ofTheUser = listOf(".notes.part", "${UUID.randomUUID()}.part", ".hidden").map { folder.resolve(it).aged(days = 8) }
        save("note.txt", "text")
        assertFalse(old.exists())
        assertTrue(recent.exists())
        assertTrue(ofTheUser.all { it.exists() })
    }

    private fun Path.aged(days: Int) = apply {
        writeText("half")
        setLastModifiedTime(FileTime.from(Instant.now().minus(Duration.ofDays(days.toLong()))))
    }

    @Test
    fun defaultFolderRedirectedAfterSpaceCheckCannotReceiveFiles() {
        val outside = root.resolve("other").createDirectory()
        folder.parent.createDirectories()
        assertTrue(sink.hasSpaceFor(1))
        folder.createSymbolicLinkPointingTo(outside)
        assertFailsWith<IOException> { save("note.txt", "x") }
        assertTrue(outside.listDirectoryEntries().isEmpty())
    }

    @Test
    fun redirectedDownloadsParentCannotCreateASubfolder() {
        val outside = root.resolve("other").createDirectory()
        folder.parent.createSymbolicLinkPointingTo(outside)
        assertFailsWith<IOException> { save("note.txt", "x") }
        assertTrue(outside.listDirectoryEntries().isEmpty())
    }

    @Test
    fun redirectedFolderCannotPublishOrCleanUpAnotherFile() {
        val file = sink.create(SafeFileName.from("note.txt"))
        val moved = Files.move(folder, root.resolve("original"))
        val outside = root.resolve("other").createDirectory()
        val other = outside.resolve(file.id.value).apply { writeText("untouched") }
        folder.createSymbolicLinkPointingTo(outside)
        try {
            assertFailsWith<IOException> { file.finish() }
            assertFailsWith<IOException> { file.close() }
            assertEquals("untouched", other.readText())
            assertFalse(outside.resolve("note.txt").exists())
        } finally {
            Files.delete(folder)
            Files.move(moved, folder)
            file.close()
        }
    }

    @Test
    fun numbersFilesWithTheSameName() {
        assertEquals(listOf("note.txt", "note (2).txt", "note (3).txt"), List(3) { save("note.txt", "text") })
    }

    /** Some apps give every picture the same name. */
    @Test
    fun savesAFileWhoseNameIsUsedVeryOften() {
        save("image.png", "first")
        for (number in 2..1000) folder.resolve("image ($number).png").writeText("old")
        val name = save("image.png", "new")
        assertEquals("new", folder.resolve(name).readText())
        assertEquals(1001, savedFiles().size)
        assertEquals(1, savedFiles().values.count { it == "new" })
    }

    @Test
    fun doesNotFollowALinkOutOfTheFolder() {
        save("first.txt", "x")
        val secret = root.resolve("secret.txt").apply { writeText("secret") }
        folder.resolve("note.txt").createSymbolicLinkPointingTo(secret)
        save("note.txt", "attack")
        assertEquals("secret", secret.readText())
        assertEquals("attack", folder.resolve("note (2).txt").readText())
    }

    @Test
    fun aFolderWithTheSameNameIsLeftAlone() {
        save("first.txt", "x")
        folder.resolve("note.txt").createDirectory()
        save("note.txt", "text")
        assertEquals("text", folder.resolve("note (2).txt").readText())
    }

    /** Without this mark, a Mac opens a received app without asking. */
    @Test
    fun aMacKnowsThatTheFileWasDownloaded() {
        if (!System.getProperty("os.name").startsWith("Mac")) return
        val file = folder.resolve(save("tool.command", "text"))
        val process = ProcessBuilder("/usr/bin/xattr", "-p", "com.apple.quarantine", "$file").start()
        assertTrue(process.inputReader().readText().startsWith("0081;"))
    }

    @Test
    fun aFileIsMarkedBeforeAnybodyCanOpenIt() {
        val marked = mutableListOf<String>()
        val sink = FolderSink(folder, custom = false) { file ->
            assertEquals(emptyList(), visibleFiles())
            marked += file.readText()
        }
        sink.create(SafeFileName.from("tool.command")).use {
            it.write("text".encodeToByteArray(), 4)
            it.finish()
        }
        assertEquals(listOf("text"), marked)
    }

    /** Some USB drives do not support marks. */
    @Test
    fun aFileThatCannotBeMarkedIsStillSaved() {
        val sink = FolderSink(folder, custom = false) { throw IOException("not supported") }
        sink.create(SafeFileName.from("note.txt")).use {
            it.write("text".encodeToByteArray(), 4)
            it.finish()
        }
        assertEquals(mapOf("note.txt" to "text"), savedFiles())
    }

    /** Reads it back on this system. Only Windows itself can show that it understands the mark. */
    @Test
    fun theWindowsMarkSaysThatTheFileCameFromElsewhere() {
        val file = root.resolve("tool.exe").apply { writeText("text") }
        val attributes = Files.getFileAttributeView(file, UserDefinedFileAttributeView::class.java) ?: return
        WindowsDownloadMark.addTo(file)
        val saved = ByteBuffer.allocate(attributes.size("Zone.Identifier"))
        attributes.read("Zone.Identifier", saved)
        assertEquals("[ZoneTransfer]\r\nZoneId=3\r\n", saved.array().decodeToString())
        assertEquals("text", file.readText())
    }

    private fun visibleFiles() =
        if (folder.exists()) folder.listDirectoryEntries().filterNot { it.name.startsWith(".") } else emptyList()
}
