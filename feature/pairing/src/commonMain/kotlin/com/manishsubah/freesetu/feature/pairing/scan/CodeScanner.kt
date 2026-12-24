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

    /** This device has no scanner, or it is still being installed. */
    data object Unavailable : ScanResult
}
