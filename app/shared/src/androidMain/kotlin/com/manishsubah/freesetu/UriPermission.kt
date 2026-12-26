package com.manishsubah.freesetu

import android.content.ClipData
import android.content.Intent
import android.net.Uri

/** Whoever receives the copy of this intent may read the [files] too. Android allows it only while this app may. */
internal fun Intent.withPermissionToRead(files: List<Uri>) = Intent(this).apply {
    if (files.isEmpty()) return@apply
    clipData = ClipData.newRawUri(null, files.first()).apply {
        files.drop(1).forEach { addItem(ClipData.Item(it)) }
    }
    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}
