package com.manishsubah.freesetu

import com.manishsubah.freesetu.core.domain.MAX_FILES_PER_TRANSFER
import java.io.File
import java.nio.file.Files
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DesktopDropTest {
    private val folder = Files.createTempDirectory("setu-drop").toRealPath()
    private val privateDir = Files.createDirectory(folder.resolve("private"))
    private val file = Files.createFile(folder.resolve("résumé 1.txt")).toFile()

    @OptIn(ExperimentalPathApi::class)
    @AfterTest
    fun cleanup() = folder.deleteRecursively()

    @Test
    fun preservesOrder() {
        val other = Files.createFile(folder.resolve("2")).toFile()
        assertEquals(listOf(file.toPath(), other.toPath()), validateDrop(listOf(file.toPath(), other.toPath()), privateDir))
    }

    @Test
    fun rejectsWholeBatchForInvalidEntries() {
        val secret = Files.createFile(privateDir.resolve("db"))
        val link = Files.createSymbolicLink(folder.resolve("link"), file.toPath())
        val disguised = Files.createFile(folder.resolve("photo\u202Egpj.exe"))
        val alias = Files.createSymbolicLink(folder.resolve("alias"), privateDir)
        for (bad in listOf(folder, folder.resolve("missing"), secret, link, disguised, alias.resolve("db"))) {
            assertNull(validateDrop(listOf(file.toPath(), bad), privateDir))
        }
    }

    @Test
    fun boundsAndChecksNativeDataBeforeAccessingDisk() {
        assertNull(dropPaths(emptyList<File>()))
        assertNull(dropPaths(listOf(file, "file:///tmp/a")))
        assertNull(dropPaths(listOf(File("relative"))))
        assertNull(dropPaths(List(MAX_FILES_PER_TRANSFER + 1) { file }))
        assertEquals(listOf(file.toPath()), dropPaths(List(MAX_FILES_PER_TRANSFER) { file }))
    }
}
