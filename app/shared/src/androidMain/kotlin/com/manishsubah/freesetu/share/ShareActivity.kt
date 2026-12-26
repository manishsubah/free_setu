package com.manishsubah.freesetu.share

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.core.content.IntentCompat
import com.manishsubah.freesetu.app.shared.R
import com.manishsubah.freesetu.background.TransferServiceStarter
import com.manishsubah.freesetu.core.storage.ContentUriSource
import com.manishsubah.freesetu.feature.transfer.send.SendController
import com.manishsubah.freesetu.withPermissionToRead
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Takes files from the Share menu of another app, and opens Free Setu, where the user chooses a device.
 *
 * It has no screen. Without it, Android would open a second copy of the main screen inside the other app.
 */
class ShareActivity : Activity(), KoinComponent {

    private val sending: SendController by inject()
    private val service: TransferServiceStarter by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val files = sharedFiles().filter { isSafeToShare(it.scheme, it.authority, packageName) }
        if (files.isEmpty()) {
            Toast.makeText(this, R.string.share_no_files, Toast.LENGTH_LONG).show()
        } else {
            service.keepReadable(files)
            sending.share(files.map { ContentUriSource(applicationContext.contentResolver, it) })
            openApp(files)
        }
        finish()
    }

    /** The other app controls all of this, so it can also be missing or of the wrong type. */
    private fun sharedFiles(): List<Uri> = when (intent.action) {
        Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        Intent.ACTION_SEND_MULTIPLE ->
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty().filterNotNull()
        else -> emptyList()
    }

    /** The permission to read the files ends with this activity, so the main screen gets it too. */
    private fun openApp(files: List<Uri>) {
        val app = packageManager.getLaunchIntentForPackage(packageName) ?: return
        app.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try {
            startActivity(app.withPermissionToRead(files))
        } catch (_: SecurityException) {
            // The other app has not given the permission. The transfer then shows which files could not be read.
            startActivity(app)
        }
    }
}
