package com.manishsubah.freesetu.core.storage

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createDirectory
import kotlin.io.path.deleteRecursively
import kotlin.io.path.writeBytes
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PathSourceTest {

    private val folder: Path = Files.createTempDirectory("freesetu-test")

    @OptIn(ExperimentalPathApi::class)
    @AfterTest
    fun tearDown() = folder.deleteRecursively()

    @Test
    fun rejectsAFileReplacedWithALinkAfterSelection() {
        val path = Files.createFile(folder.resolve("selected"))
        val source = PathSource(path)
        Files.delete(path)
        Files.createSymbolicLink(path, Files.createFile(folder.resolve("other")))
        assertFailsWith<IOException> { source.open().use { } }
    }

    @Test
    fun readsTheWholeFile() {
        val content = ByteArray(10_000) { it.toByte() }
        val path = folder.resolve("Ünï 漢字 😀.jpg").apply { writeBytes(content) }
        PathSource(path).open().use { file ->
            assertEquals("Ünï 漢字 😀.jpg", file.name)
            assertEquals(10_000, file.size)
            val buffer = ByteArray(4096)
            val read = generateSequence { file.read(buffer).takeIf { it >= 0 }?.let(buffer::copyOf) }.toList()
            assertContentEquals(content, read.reduce(ByteArray::plus))
        }
    }

    @Test
    fun readsAnEmptyFile() {
        val path = folder.resolve("empty.txt").apply { writeBytes(ByteArray(0)) }
        PathSource(path).open().use { file ->
            assertEquals(0, file.size)
            assertEquals(-1, file.read(ByteArray(10)))
        }
    }

    /** On a Mac, a program such as Notes.app is a folder, but the file dialog shows it like a file. */
    @Test
    fun aFolderCannotBeRead() {
        val path = folder.resolve("Notes.app").createDirectory()
        assertFailsWith<IOException> { PathSource(path).open() }
    }

    @Test
    fun aFileThatIsGoneCannotBeRead() {
        assertFailsWith<IOException> { PathSource(folder.resolve("gone.txt")).open() }
    }
}
