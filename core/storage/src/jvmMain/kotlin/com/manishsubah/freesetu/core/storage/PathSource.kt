package com.manishsubah.freesetu.core.storage

import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.domain.OpenFile
import java.io.IOException
import java.io.InputStream
import java.nio.file.Path
import kotlin.io.path.fileSize
import kotlin.io.path.inputStream
import kotlin.io.path.isRegularFile
import kotlin.io.path.name

/** A file that the user chose on a computer. */
class PathSource(private val path: Path) : FileSource {

    override fun reference() = path.toAbsolutePath().toString()

    override fun open(): OpenFile {
        if (!path.isRegularFile()) throw IOException("This is not a file")
        return OpenPath(path.name, path.fileSize(), path.inputStream())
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
