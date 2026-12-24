package com.manishsubah.freesetu.core.network.tls

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFilePermissions
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate

private const val FORMAT = "PKCS12"
private const val ALIAS = "device-identity"

/**
 * The file format wants a password, but one inside the app would protect nothing: anyone could look it up.
 * The file's permissions protect the key.
 */
private val NO_PASSWORD = CharArray(0)

/**
 * Returns this laptop's identity from [file], creating it on first use.
 *
 * A damaged file is kept under another name, and the laptop gets a new key. Other devices refuse that key until
 * they pair again. Throws an IOException when the file exists but cannot be read, because that can be temporary
 * and must not cost the user the key.
 */
fun savedIdentity(file: Path): DeviceIdentity {
    val folder = file.toAbsolutePath().parent
    Files.createDirectories(folder)
    allowOnlyOwner(folder, "rwx------")

    val content = readIfExists(file)
    if (content != null) {
        allowOnlyOwner(file, "rw-------")
        parse(content)?.let { return it }
        Files.move(file, file.resolveSibling("${file.fileName}.damaged"), REPLACE_EXISTING)
    }
    return createSelfSignedIdentity().also { save(it, file, folder) }
}

/** Files.exists() also says "no" when it is not allowed to look, and then a good key would be replaced. */
private fun readIfExists(file: Path): ByteArray? = try {
    Files.readAllBytes(file)
} catch (_: NoSuchFileException) {
    null
}

/** Returns null when [content] is damaged. The format has a checksum, so a changed byte is noticed. */
private fun parse(content: ByteArray): DeviceIdentity? = try {
    val store = KeyStore.getInstance(FORMAT).apply { load(content.inputStream(), NO_PASSWORD) }
    val privateKey = store.getKey(ALIAS, NO_PASSWORD) as? PrivateKey
    val certificate = store.getCertificate(ALIAS) as? X509Certificate
    if (privateKey != null && certificate != null) DeviceIdentity(privateKey, certificate) else null
} catch (_: IOException) {
    null
} catch (_: GeneralSecurityException) {
    null
}

/** Writes a temporary file first, so a crash or a power cut never leaves half a key. */
private fun save(identity: DeviceIdentity, file: Path, folder: Path) {
    // Java creates temporary files so that only their owner can read them.
    val temporary = Files.createTempFile(folder, "identity", ".tmp")
    try {
        FileChannel.open(temporary, WRITE).use { channel ->
            val content = ByteBuffer.wrap(identity.toBytes())
            while (content.hasRemaining()) channel.write(content)
            channel.force(true)
        }
        Files.move(temporary, file, ATOMIC_MOVE)
    } finally {
        Files.deleteIfExists(temporary)
    }
}

private fun DeviceIdentity.toBytes(): ByteArray {
    val store = KeyStore.getInstance(FORMAT).apply { load(null, null) }
    store.setKeyEntry(ALIAS, privateKey, NO_PASSWORD, arrayOf(certificate))
    return ByteArrayOutputStream().also { store.store(it, NO_PASSWORD) }.toByteArray()
}

/** On Windows this does nothing: the user's own app folder is already closed to other users. */
private fun allowOnlyOwner(path: Path, permissions: String) {
    Files.getFileAttributeView(path, PosixFileAttributeView::class.java)
        ?.setPermissions(PosixFilePermissions.fromString(permissions))
}
