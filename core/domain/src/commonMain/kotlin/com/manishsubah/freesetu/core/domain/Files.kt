package com.manishsubah.freesetu.core.domain

/** A file the user chose to send. */
fun interface FileSource {
    /** Blocks the thread. Throws an IOException when the file cannot be read. */
    fun open(): OpenFile
}

/** Reading blocks the thread. */
interface OpenFile : AutoCloseable {
    val name: String
    val size: Long

    /** Fills [buffer] from the start and returns how many bytes it read, or -1 at the end. */
    fun read(buffer: ByteArray): Int
}

/** The place where received files are saved. Every function blocks the thread. */
interface FileSink {
    fun hasSpaceFor(size: Long): Boolean

    fun create(name: SafeFileName): IncomingFile
}

/** A file being received. Closing it before [finish] deletes everything written so far. */
interface IncomingFile : AutoCloseable {
    fun write(buffer: ByteArray, count: Int)

    /** Makes the file visible to the user, and returns its final name. Never replaces another file. */
    fun finish(): SafeFileName
}
