package com.manishsubah.freesetu.feature.transfer.ui

private const val STEP = 1000L
private val UNITS = listOf("KB", "MB", "GB", "TB")

/** 4300000000 becomes "4.3 GB". Counts in thousands, as macOS and Android do. */
fun fileSizeText(bytes: Long): String {
    if (bytes < STEP) return "$bytes B"
    var unit = 0
    var size = STEP
    while (bytes / size >= STEP && unit < UNITS.lastIndex) {
        size *= STEP
        unit++
    }
    // Rounds down, so a transfer never shows its full size before it has finished.
    val tenths = bytes / (size / 10)
    return "${tenths / 10}.${tenths % 10} ${UNITS[unit]}"
}
