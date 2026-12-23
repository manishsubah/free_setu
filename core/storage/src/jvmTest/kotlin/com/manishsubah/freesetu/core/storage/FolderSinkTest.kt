package com.manishsubah.freesetu.core.storage

import com.manishsubah.freesetu.core.domain.SafeFileName
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createDirectory
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FolderSinkTest {

    private val root: Path = Files.createTempDirectory("freesetu-test")
    private val folder = root.resolve("Downloads/Free Setu")
    private val sink = FolderSink(folder)

    @OptIn(ExperimentalPathApi::class)
    @AfterTest
    fun tearDown() = root.deleteRecursively()

    @Test
    fun aFileAppearsOnlyWhenItIsComplete() {
        assertTrue(sink.hasSpaceFor(5))
        assertFalse(folder.exists())
        sink.create(SafeFileName.from("note.txt")).use { file ->
            file.write("hello-ignored".encodeToByteArray(), count = 5)
            assertFalse(folder.resolve("note.txt").exists())
            assertEquals("note.txt", file.finish().value)
        }
        assertEquals(listOf("note.txt"), savedNames())
        assertEquals("hello", folder.resolve("note.txt").readText())
    }

    @Test
    fun anUnfinishedFileLeavesNothing() {
        sink.create(SafeFileName.from("note.txt")).use { it.write(ByteArray(10), 10) }
        assertEquals(emptyList(), savedNames())
    }

    @Test
    fun neverReplacesAnotherFile() {
        repeat(3) { save("note.txt", "text $it") }
        assertEquals(listOf("note (2).txt", "note (3).txt", "note.txt"), savedNames())
        assertEquals("text 0", folder.resolve("note.txt").readText())
        assertEquals("text 2", folder.resolve("note (3).txt").readText())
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

    @Test
    fun knowsWhenAFileCannotFit() {
        assertFalse(sink.hasSpaceFor(Long.MAX_VALUE))
    }

    private fun save(name: String, text: String) = sink.create(SafeFileName.from(name)).use {
        val bytes = text.encodeToByteArray()
        it.write(bytes, bytes.size)
        it.finish()
    }

    private fun savedNames() = folder.listDirectoryEntries().map { it.name }.sorted()
}
