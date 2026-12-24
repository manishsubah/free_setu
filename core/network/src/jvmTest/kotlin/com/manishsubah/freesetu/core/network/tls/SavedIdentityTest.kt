package com.manishsubah.freesetu.core.network.tls

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import java.security.Signature
import kotlin.io.path.createTempDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SavedIdentityTest {

    private val root = createTempDirectory("saved-identity-test")
    private val folder = root.resolve("app")
    private val file = folder.resolve("identity.p12")
    private val isPosix = "posix" in root.fileSystem.supportedFileAttributeViews()

    @AfterTest
    fun tearDown() {
        root.toFile().deleteRecursively()
    }

    @Test
    fun theKeyIsTheSameAfterARestart() {
        val first = savedIdentity(file)
        val second = savedIdentity(file)
        assertEquals(first.fingerprint, second.fingerprint)
        assertEquals(first.certificate, second.certificate)
        assertEquals(listOf("identity.p12"), folder.listDirectoryEntries().map { it.name })
    }

    @Test
    fun theLoadedKeyStillSigns() {
        savedIdentity(file)
        val loaded = savedIdentity(file)
        val message = "hello".encodeToByteArray()
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(loaded.privateKey)
            update(message)
            sign()
        }
        val isValid = Signature.getInstance("SHA256withECDSA").run {
            initVerify(loaded.certificate)
            update(message)
            verify(signature)
        }
        assertTrue(isValid)
    }

    @Test
    fun onlyTheOwnerCanReadIt() {
        if (!isPosix) return
        savedIdentity(file)
        assertEquals("rwx------", permissionsOf(folder))
        assertEquals("rw-------", permissionsOf(file))
    }

    @Test
    fun permissionsThatWereOpenedAreClosedAgain() {
        if (!isPosix) return
        savedIdentity(file)
        Files.setPosixFilePermissions(file, PosixFilePermission.entries.toSet())
        Files.setPosixFilePermissions(folder, PosixFilePermission.entries.toSet())
        savedIdentity(file)
        assertEquals("rwx------", permissionsOf(folder))
        assertEquals("rw-------", permissionsOf(file))
    }

    @Test
    fun aDamagedFileGivesANewKeyAndIsKept() {
        val old = savedIdentity(file)
        val damaged = file.readBytes().copyOf(100)
        file.writeBytes(damaged)

        val new = savedIdentity(file)
        assertNotEquals(old.fingerprint, new.fingerprint)
        assertEquals(new.fingerprint, savedIdentity(file).fingerprint)
        assertContentEquals(damaged, folder.resolve("identity.p12.damaged").readBytes())
    }

    /** Whatever happened to the file, the app must start with the old key or with a new one, and never crash. */
    @Test
    fun damageNeverCrashesTheApp() {
        val old = savedIdentity(file).fingerprint
        val content = file.readBytes()
        val cutOff = (0 until content.size step 40).map { content.copyOf(it) }
        val changed = (0 until content.size step 40).map { place ->
            content.copyOf().also { it[place] = (it[place] + 1).toByte() }
        }
        for (bytes in cutOff + changed) {
            file.writeBytes(bytes)
            val now = savedIdentity(file)
            assertTrue(now.fingerprint == old || savedIdentity(file).fingerprint == now.fingerprint)
        }
    }

    /** A problem that may pass, such as a wrong permission, must never cost the user all pairings. */
    @Test
    fun aFileThatCannotBeReadIsNeverReplaced() {
        if (!isPosix) return
        val key = savedIdentity(file).fingerprint
        Files.setPosixFilePermissions(file, emptySet())
        assertFailsWith<IOException> { savedIdentity(file) }

        Files.setPosixFilePermissions(file, setOf(PosixFilePermission.OWNER_READ))
        assertEquals(key, savedIdentity(file).fingerprint)
    }

    private fun permissionsOf(path: Path) = PosixFilePermissions.toString(Files.getPosixFilePermissions(path))
}
