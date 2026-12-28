package com.manishsubah.freesetu.core.storage

import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import com.manishsubah.freesetu.core.domain.PartialFileId
import com.manishsubah.freesetu.core.domain.SafeFileName
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.AfterTest

class MediaStoreSinkTest : FileSinkContract() {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val folderName = "FreeSetuTest-${UUID.randomUUID()}"
    private val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val inFolder = "${MediaStore.MediaColumns.RELATIVE_PATH} = ?"
    private val folderPath = arrayOf("${Environment.DIRECTORY_DOWNLOADS}/$folderName/")

    override val sink = MediaStoreSink(folderName) { context }

    override fun afterRestart() = MediaStoreSink(folderName) { context }

    override fun savedFiles(): Map<String, String> {
        val columns = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME)
        val rows = context.contentResolver.query(collection, columns, inFolder, folderPath, null)?.use { cursor ->
            generateSequence { if (cursor.moveToNext()) cursor.getLong(0) to cursor.getString(1) else null }.toList()
        }.orEmpty()
        return rows.associate { (id, name) ->
            val uri = collection.buildUpon().appendPath("$id").build()
            name to context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
        }
    }

    @Test
    fun pendingRowsAreScopedToTheConfiguredFolderAndCanonicalId() {
        val name = SafeFileName.from("note.txt")
        sink.create(name).use { file ->
            file.write(byteArrayOf(1, 2, 3), 3)
            val other = MediaStoreSink("Other-$folderName") { context }
            assertNull(other.read(file.id)?.use { it.size })
            assertNull(other.reopen(file.id, name)?.use { it.id })
            other.delete(file.id)
            for (alias in listOf("+", "0")) {
                val id = PartialFileId(alias + file.id.value)
                assertNull(sink.read(id)?.use { it.size })
                assertNull(sink.reopen(id, name)?.use { it.id })
                sink.delete(id)
            }
            assertEquals(3L, assertNotNull(sink.read(file.id)).use { it.size })
        }
    }

    @AfterTest
    fun deleteEverything() {
        context.contentResolver.delete(collection, inFolder, folderPath)
        // Android keeps the empty folder, and an app cannot delete it.
        val output = instrumentation.uiAutomation.executeShellCommand("rmdir /sdcard/${folderPath.single()}")
        ParcelFileDescriptor.AutoCloseInputStream(output).use {
            while (it.read() != -1) {
                // The end of the output is the end of the command.
            }
        }
    }
}
