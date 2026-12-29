package com.manishsubah.freesetu.feature.pairing.scan

/** Reads one QR code with the camera. */
fun interface CodeScanner {
    /** Opens the scanner, and returns when the user has scanned something or closed it. */
    suspend fun scan(): ScanResult
}

sealed interface ScanResult {
    /** [text] can be anything, because the user can point the camera at any code. */
    data class Found(val text: String) : ScanResult
    data object Closed : ScanResult

    /** The user did not allow the camera. */
    data object CameraDenied : ScanResult

    /** This device has no camera, or it could not be opened. */
    data object Unavailable : ScanResult
}
