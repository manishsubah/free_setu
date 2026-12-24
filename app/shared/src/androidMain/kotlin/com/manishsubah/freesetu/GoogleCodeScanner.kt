package com.manishsubah.freesetu

import android.content.Context
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.manishsubah.freesetu.feature.pairing.scan.CodeScanner
import com.manishsubah.freesetu.feature.pairing.scan.ScanResult
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Google Play services opens the camera, so this app never asks for the camera and never sees the pictures. */
internal class GoogleCodeScanner(context: () -> Context) : CodeScanner {

    private val scanner by lazy {
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .enableAutoZoom()
            .build()
        GmsBarcodeScanning.getClient(context(), options)
    }

    override suspend fun scan(): ScanResult = suspendCancellableCoroutine { continuation ->
        scanner.startScan()
            .addOnSuccessListener { continuation.resume(ScanResult.Found(it.rawValue.orEmpty())) }
            .addOnCanceledListener { continuation.resume(ScanResult.Closed) }
            .addOnFailureListener { continuation.resume(ScanResult.Unavailable) }
    }
}
