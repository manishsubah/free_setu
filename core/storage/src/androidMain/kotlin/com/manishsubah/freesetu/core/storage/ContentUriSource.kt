package com.manishsubah.freesetu.core.storage

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.domain.OpenFile
import java.io.IOException
import java.io.InputStream

private const val FALLBACK_NAME = "file"

/** A file from Android's file picker. Android gives the app a content URI and never a path. */
class ContentUriSource(private val resolver: ContentResolver, private val uri: Uri) : FileSource {

    override fun reference() = uri.toString()

    override fun open(): OpenFile = try {
        val details = queryDetails()
        val descriptor = resolver.openFileDescriptor(uri, "r") ?: throw IOException("The file is not available")
        // The real size is safer than the one the other app reports, but some apps only stream their files.
        val size = descriptor.statSize.takeIf { it >= 0 } ?: details.size
        val input = ParcelFileDescriptor.AutoCloseInputStream(descriptor)
        if (size == null) {
            input.close()
            throw IOException("The size of the file is not known")
        }
        OpenContent(details.name ?: FALLBACK_NAME, size, input)
    } catch (e: SecurityException) {
        throw IOException("Permission to read the file has ended", e)
    }

    private fun queryDetails(): Details {
        val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return resolver.query(uri, columns, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            Details(
                name = cursor.getString(0),
                size = if (cursor.isNull(1)) null else cursor.getLong(1),
            )
        } ?: Details(name = null, size = null)
    }

    private class Details(val name: String?, val size: Long?)

    private class OpenContent(
        override val name: String,
        override val size: Long,
        private val input: InputStream,
    ) : OpenFile {
        override fun read(buffer: ByteArray): Int = input.read(buffer)
        override fun close() = input.close()
    }
}
