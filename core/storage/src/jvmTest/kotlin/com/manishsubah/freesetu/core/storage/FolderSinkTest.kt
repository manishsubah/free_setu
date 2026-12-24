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

class FolderSinkTest : FileSinkContract() {

    private val root: Path = Files.createTempDirectory("freesetu-test")
    private val folder = root.resolve("Downloads/Free Setu")
    override val sink = FolderSink(folder)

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

    private fun visibleFiles() =
        if (folder.exists()) folder.listDirectoryEntries().filterNot { it.name.startsWith(".") } else emptyList()
}
