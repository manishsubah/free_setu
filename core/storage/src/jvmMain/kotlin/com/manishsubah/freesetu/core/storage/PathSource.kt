package com.manishsubah.freesetu.core.storage

import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.domain.OpenFile
import java.io.IOException
import java.io.InputStream
import java.nio.channels.Channels
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.READ
import kotlin.io.path.isRegularFile
import kotlin.io.path.name

/** A file that the user chose on a computer. */
class PathSource(private val path: Path) : FileSource {

    override fun reference() = path.toAbsolutePath().toString()

    override fun open(): OpenFile {
        if (!path.isRegularFile(NOFOLLOW_LINKS)) throw IOException("This is not a file")
        // A dropped file can be replaced while the user is choosing a device.
        val channel = Files.newByteChannel(path, READ, NOFOLLOW_LINKS)
        try {
            return OpenPath(path.name, channel.size(), Channels.newInputStream(channel))
        } catch (failure: Throwable) {
            channel.close()
            throw failure
        }
    }

    private class OpenPath(
        override val name: String,
        override val size: Long,
        private val input: InputStream,
    ) : OpenFile {
        override fun read(buffer: ByteArray): Int = input.read(buffer)
        override fun close() = input.close()
    }
}
