package com.manishsubah.freesetu.core.storage

import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.IncomingFile
import com.manishsubah.freesetu.core.domain.PartialFileId
import com.manishsubah.freesetu.core.domain.PartialFiles
import com.manishsubah.freesetu.core.domain.SafeFileName
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What every [FileSink] and its [PartialFiles] promise. Each platform runs these tests with its own one. */
abstract class FileSinkContract {

    protected abstract val sink: FileSink

    /** The unfinished files as the app sees them after a restart. */
    protected abstract fun afterRestart(): PartialFiles

    /** The names and texts of all files that the user can see in the folder. */
    protected abstract fun savedFiles(): Map<String, String>

    @Test
    fun receivedNamesStayInTheDestinationAndNeverReplaceAnExistingFile() {
        val names = listOf("../note.txt", "..\\note.txt", "/tmp/report.txt", "photo\u202Egpj.exe", "line\nbreak.txt")
        val saved = names.mapIndexed { index, name -> save(name, "part $index") }
        assertEquals(names.size, saved.toSet().size)
        assertTrue(saved.all { it == SafeFileName.from(it).value })
        assertEquals(saved.mapIndexed { index, name -> name to "part $index" }.toMap(), savedFiles())
    }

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

    @Test
    fun aKeptFileIsHiddenAndCanBeContinuedAfterARestart() {
        val name = SafeFileName.from("note.txt")
        val id = keep("note.txt", "one ")
        assertEquals(emptyMap(), savedFiles())
        assertEquals("one ", afterRestart().text(id))

        val second = assertNotNull(afterRestart().reopen(id, name)).use {
            it.write("two ")
            it.keep()
            it.id
        }
        assertEquals("one two ", afterRestart().text(second))
        assertEquals(emptyMap(), savedFiles())

        assertNotNull(afterRestart().reopen(second, name)).use {
            it.write("three")
            assertEquals("note.txt", it.finish().value)
        }
        assertEquals(mapOf("note.txt" to "one two three"), savedFiles())
    }

    /** Killing the app skips [IncomingFile.keep] and close(). */
    @Test
    fun aFileIsStillThereWhenTheAppIsKilled() {
        val file = sink.create(SafeFileName.from("note.txt"))
        file.write("half")
        assertEquals("half", afterRestart().text(file.id))
        file.close()
        assertNull(afterRestart().read(file.id))
    }

    @Test
    fun aContinuedFileNeverReplacesAnotherOne() {
        val id = keep("note.txt", "from the sender")
        // Android 10 reserves the first name at creation. Other sinks assign it when publishing.
        val other = save("note.txt", "saved meanwhile")
        val resumed = assertNotNull(afterRestart().reopen(id, SafeFileName.from("note.txt"))).use { it.finish().value }
        assertTrue(other != resumed)
        assertTrue(other == "note.txt" || resumed == "note.txt")
        assertEquals(mapOf(other to "saved meanwhile", resumed to "from the sender"), savedFiles())
    }

    @Test
    fun aContinuedFileIsDeletedWithoutKeep() {
        val id = keep("note.txt", "one")
        assertNotNull(afterRestart().reopen(id, SafeFileName.from("note.txt"))).close()
        assertNull(afterRestart().read(id))
    }

    @Test
    fun aDeletedFileIsGone() {
        val id = keep("note.txt", "one")
        afterRestart().delete(id)
        assertNull(afterRestart().read(id))
        assertNull(afterRestart().reopen(id, SafeFileName.from("note.txt")))
        afterRestart().delete(id)
    }

    /** It belongs to the user now, and may have been changed. */
    @Test
    fun aFinishedFileIsNeverTouched() {
        val id = sink.create(SafeFileName.from("note.txt")).use {
            it.write("done")
            it.keep()
            val id = it.id
            it.finish()
            id
        }
        assertNull(afterRestart().read(id))
        assertNull(afterRestart().reopen(id, SafeFileName.from("note.txt")))
        afterRestart().delete(id)
        assertEquals(mapOf("note.txt" to "done"), savedFiles())
    }

    @Test
    fun anIdThatMakesNoSenseFindsNothing() {
        save("note.txt", "text")
        val hostile = listOf("", "note.txt", "../note.txt", "/etc/hosts", "0", "-1", "1 OR 1=1", "x".repeat(10_000), "a\u0000b")
        for (id in hostile.map(::PartialFileId)) {
            assertNull(afterRestart().read(id), id.value.take(20))
            assertNull(afterRestart().reopen(id, SafeFileName.from("note.txt")), id.value.take(20))
            afterRestart().delete(id)
        }
        assertEquals(mapOf("note.txt" to "text"), savedFiles())
    }

    private fun keep(name: String, text: String): PartialFileId = sink.create(SafeFileName.from(name)).use {
        it.write(text)
        it.keep()
        it.id
    }

    private fun IncomingFile.write(text: String) = text.encodeToByteArray().let { write(it, it.size) }

    private fun PartialFiles.text(id: PartialFileId): String = assertNotNull(read(id)).use { file ->
        val buffer = ByteArray(100)
        val count = file.read(buffer)
        assertEquals(count.toLong(), file.size)
        buffer.decodeToString(0, count)
    }

    protected fun save(name: String, text: String): String = sink.create(SafeFileName.from(name)).use {
        val bytes = text.encodeToByteArray()
        it.write(bytes, bytes.size)
        it.finish().value
    }
}
