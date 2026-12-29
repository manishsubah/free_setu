@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class, kotlin.uuid.ExperimentalUuidApi::class)

package com.manishsubah.freesetu.core.storage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey

class IosBackupTest {

    /** iPhone backups can go to iCloud, and received files must not leave the device that way. */
    @Test
    fun everyAppFolderStaysOutOfBackups() {
        for (location in listOf(NSDocumentDirectory, NSApplicationSupportDirectory)) {
            val path = directory(location, "Free Setu Test ${Uuid.random()}")
            try {
                assertEquals(true, isExcluded(path))
            } finally {
                NSFileManager.defaultManager.removeItemAtPath(path, null)
            }
        }
    }

    private fun isExcluded(path: String): Any? = memScoped {
        val value = alloc<ObjCObjectVar<Any?>>()
        // A new URL, because the first one remembers what was set.
        NSURL.fileURLWithPath(path).getResourceValue(value.ptr, NSURLIsExcludedFromBackupKey, null)
        value.value
    }
}
