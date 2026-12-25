package com.manishsubah.freesetu.core.storage

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.IncomingFile
import com.manishsubah.freesetu.core.domain.SafeFileName
import java.io.IOException
import java.util.UUID

private const val UNKNOWN_TYPE = "application/octet-stream"

/**
 * Saves received files in the folder [folderName] inside Downloads.
 *
 * Since Android 10 an app cannot write there by path. The system creates the file and gives the app a content URI,
 * so no storage permission is needed.
 *
 * Android adds a number to a name that is taken, but gives up after 32 files. Then we choose the number.
 * - Android 10 does this when the file is created. Changing the name later could replace another file.
 * - Later versions do it at the end, too. They first check the name and then take it, so two files that do this at the
 *   same moment could replace each other. There, a file has a random name until it is complete, and only one file at a
 *   time gets its real name.
 */
class MediaStoreSink(private val folderName: String, private val context: () -> Context) : FileSink {

    private val namesFilesAtTheEnd = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
    private val naming = Any()

    /** The app's own folder is on the same storage as Downloads. */
    override fun hasSpaceFor(size: Long): Boolean = (context().getExternalFilesDir(null)?.usableSpace ?: 0) > size

    override fun create(name: SafeFileName): IncomingFile {
        val resolver = context().contentResolver
        val uri = if (namesFilesAtTheEnd) {
            resolver.insertPending(name, savedAs = name.replacedByRandom())
        } else {
            try {
                resolver.insertPending(name, savedAs = name.value)
            } catch (_: IOException) {
                resolver.insertPending(name, savedAs = name.withRandomNumber().value)
            }
        }
        return PendingFile(resolver, uri, name)
    }

    private fun ContentResolver.insertPending(name: SafeFileName, savedAs: String): Uri = reportingProblems {
        val downloads = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        insert(downloads, detailsOf(name, savedAs)) ?: throw IOException("Android could not create the file")
    }

    private val SafeFileName.extension get() = value.substringAfterLast('.', missingDelimiterValue = "")

    private fun SafeFileName.replacedByRandom() = "${UUID.randomUUID()}" + if (extension.isEmpty()) "" else ".$extension"

    private fun detailsOf(name: SafeFileName, savedAs: String) = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, savedAs)
        // Without the right type, Android adds another extension to the name.
        put(
            MediaStore.MediaColumns.MIME_TYPE,
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.extension.lowercase()) ?: UNKNOWN_TYPE,
        )
        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$folderName")
        // Hidden from the user and from other apps until it is complete.
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }

    /** When the app is stopped before [close], Android deletes the hidden file after a week. */
    private inner class PendingFile(
        private val resolver: ContentResolver,
        private val uri: Uri,
        private val name: SafeFileName,
    ) : IncomingFile {
        private val output = try {
            resolver.reportingProblems { openOutputStream(uri) ?: throw IOException("Android could not open the file") }
        } catch (e: IOException) {
            delete()
            throw e
        }
        private var isFinished = false

        override fun write(buffer: ByteArray, count: Int) = output.write(buffer, 0, count)

        override fun finish(): SafeFileName {
            output.close()
            if (namesFilesAtTheEnd) {
                synchronized(naming) {
                    try {
                        makeVisible(name)
                    } catch (_: IOException) {
                        makeVisible(name.withRandomNumber())
                    }
                }
            } else {
                makeVisible(newName = null)
            }
            isFinished = true
            return savedName()
        }

        private fun makeVisible(newName: SafeFileName?) {
            val details = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
                if (newName != null) put(MediaStore.MediaColumns.DISPLAY_NAME, newName.value)
            }
            val changed = resolver.reportingProblems { update(uri, details, null, null) }
            if (changed == 0) throw IOException("The file is gone")
        }

        override fun close() {
            try {
                output.close()
            } finally {
                if (!isFinished) delete()
            }
        }

        private fun delete() = resolver.reportingProblems { delete(uri, null, null) }

        /** Android adds a number when the name is taken. */
        private fun savedName(): SafeFileName = resolver.reportingProblems {
            query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) SafeFileName.from(cursor.getString(0)) else null
            } ?: name
        }
    }
}

/** Android reports a full disk or a name that is taken with several kinds of runtime exceptions. */
private inline fun <T> ContentResolver.reportingProblems(block: ContentResolver.() -> T): T = try {
    block()
} catch (e: RuntimeException) {
    throw IOException("Android could not save the file", e)
}
