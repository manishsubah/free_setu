package com.manishsubah.freesetu.scan

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.manishsubah.freesetu.feature.pairing.scan.CodeScanner
import com.manishsubah.freesetu.feature.pairing.scan.ScanResult
import kotlinx.coroutines.CompletableDeferred

/** Opens [ScanActivity] and waits for its answer. No other app or service sees the pictures or the code. */
internal class CameraCodeScanner(private val context: () -> Context) : CodeScanner {

    /** The scan that [ScanActivity] must answer. Null when Android restores that screen after closing the app. */
    var request: CompletableDeferred<ScanResult>? = null
        private set

    override suspend fun scan(): ScanResult {
        val app = context()
        if (!app.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) return ScanResult.Unavailable
        val current = CompletableDeferred<ScanResult>()
        request = current
        return try {
            // This context is not a screen, so Android requires the flag. The scanner still opens above the app.
            app.startActivity(Intent(app, ScanActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            current.await()
        } finally {
            // Closes the scanner when nobody waits for it any more.
            current.cancel()
            if (request === current) request = null
        }
    }
}
