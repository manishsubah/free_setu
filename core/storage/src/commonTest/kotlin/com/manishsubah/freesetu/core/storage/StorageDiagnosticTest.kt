package com.manishsubah.freesetu.core.storage

import com.manishsubah.freesetu.core.domain.DeviceKind
import kotlin.test.Test
import kotlin.test.assertFalse

class StorageDiagnosticTest {
    @Test
    fun databaseRowsHideLocalReferencesAndKeys() {
        val reference = "/local/private/original.txt"
        val folder = "/local/private/inbox"
        val key = "fa".repeat(32)
        val id = "test-checkpoint"
        val transfer = TransferRow(id, 0, key, true, 0, "file.txt", 5,
            reference, "test-partial", false, folder)
        val device = PairedDeviceRow(key, "Demo", DeviceKind.Phone, null, null)

        val diagnostic = "$transfer $device ${DownloadFolderRow(folder)}"
        for (privateValue in listOf(reference, folder, key, id, "test-partial")) {
            assertFalse(diagnostic.contains(privateValue), "A database diagnostic exposed a local reference")
        }
    }
}
