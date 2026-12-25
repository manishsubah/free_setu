package com.manishsubah.freesetu.core.storage

import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.SafeFileName
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What every [FileSink] promises. Each platform runs these tests with its own one. */
abstract class FileSinkContract {

    protected abstract val sink: FileSink

    /** The names and texts of all files that the user can see in the folder. */
    protected abstract fun savedFiles(): Map<String, String>

    @Test
    fun aFileAppearsOnlyWhenItIsComplete() {
        assertTrue(sink.hasSpaceFor(5))
        sink.create(SafeFileName.from("note.txt")).use { file ->
            file.write("hello-ignored".encodeToByteArray(), count = 5)
            assertEquals(emptyMap(), savedFiles())
            assertEquals("note.txt", file.finish().value)
        }
        assertEquals(mapOf("note.txt" to "hello"), savedFiles())
    }

    @Test
    fun anUnfinishedFileLeavesNothing() {
        sink.create(SafeFileName.from("note.txt")).use { it.write(ByteArray(10), 10) }
        assertEquals(emptyMap(), savedFiles())
        // Its name is free again.
        assertEquals("note.txt", save("note.txt", "text"))
    }

    /** Photos from different phones often have the same names. */
    @Test
    fun neverReplacesAnotherFile() {
        val expected = (1..40).associate { save("note.txt", "text $it") to "text $it" }
        assertEquals(40, expected.size)
        assertEquals("text 1", expected["note.txt"])
        assertTrue(expected.keys.all { it.startsWith("note") && it.endsWith(".txt") }, expected.keys.toString())
        assertEquals(expected, savedFiles())
    }

    /** Several files are saved at once, and some may have the same name. */
    @Test
    fun filesCanBeSavedAtTheSameTime() {
        val texts = (1..40).map { "text $it" }
        val threads = Executors.newFixedThreadPool(8)
        val names = try {
            threads.invokeAll(texts.map { Callable { save("note.txt", it) } }).map { it.get() }
        } finally {
            threads.shutdown()
        }
        assertEquals(names.zip(texts).toMap(), savedFiles())
        assertEquals(40, names.toSet().size)
    }

    @Test
    fun twoUnfinishedFilesCanHaveTheSameName() {
        val name = SafeFileName.from("note.txt")
        val names = sink.create(name).use { first ->
            sink.create(name).use { second ->
                listOf(second.finish().value, first.finish().value)
            }
        }
        assertEquals(2, names.toSet().size)
        assertEquals(names.toSet(), savedFiles().keys)
    }

    @Test
    fun keepsTheNameThatWasSent() {
        val names = listOf("photo.JPG", "archive.tar.gz", "README", "data.unknown", "Ünï 漢字 😀.pdf", "a.b.txt", "app.apk")
        names.forEach { assertEquals(it, save(it, "x")) }
        assertEquals(names.toSet(), savedFiles().keys)
    }

    @Test
    fun knowsWhenAFileCannotFit() {
        assertFalse(sink.hasSpaceFor(Long.MAX_VALUE))
    }

    protected fun save(name: String, text: String): String = sink.create(SafeFileName.from(name)).use {
        val bytes = text.encodeToByteArray()
        it.write(bytes, bytes.size)
        it.finish().value
    }
}
