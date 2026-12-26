package com.manishsubah.freesetu.core.domain

import kotlin.jvm.JvmInline

/** A file the user chose to send. */
fun interface FileSource {
    /** Local reference only. Android may require the user to grant access again. */
    fun reference(): String? = null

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

/** Resolve once per accepted batch, using only local metadata for a resume. */
fun interface ReceiveDestination {
    suspend fun forTransfer(resume: UnfinishedTransfer?): FileSink
}

/** The place where received files are saved. Every function blocks the thread. */
interface FileSink : ReceiveDestination {
    override suspend fun forTransfer(resume: UnfinishedTransfer?) = this
    val customFolder: String? get() = null

    fun hasSpaceFor(size: Long): Boolean

    fun create(name: SafeFileName): IncomingFile
}

/**
 * A file being received. Closing it before [finish] deletes everything written so far, except after [keep].
 *
 * When the app is stopped before that, the unfinished file stays, hidden from the user, for about a week.
 */
interface IncomingFile : AutoCloseable {
    /** Finds the unfinished file again in [PartialFiles]. Not valid any more after [finish]. */
    val id: PartialFileId

    fun write(buffer: ByteArray, count: Int)

    /** Makes the file visible to the user, and returns its final name. Never replaces another file. */
    fun finish(): SafeFileName

    /** From now on, closing does not delete the unfinished file, so that it can be continued later. */
    fun keep()
}

/** Has a meaning only for the [PartialFiles] that belong to the [FileSink] that created it. */
@JvmInline
value class PartialFileId(val value: String)

/**
 * The unfinished files of a [FileSink], also from before a restart. Every function blocks the thread.
 *
 * It never touches a finished file, because that one belongs to the user.
 */
interface PartialFiles {
    /** Everything written so far, or null when there is no such unfinished file. */
    fun read(id: PartialFileId): OpenFile?

    /** Continues at the end of the file, or returns null when there is no such unfinished file. */
    fun reopen(id: PartialFileId, name: SafeFileName): IncomingFile?

    fun delete(id: PartialFileId)
}
