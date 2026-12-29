package com.manishsubah.freesetu.scan

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.nio.ByteBuffer

/** Finds a QR code in a camera picture. All of it happens on this phone. */
internal class QrReader {

    private val reader = QRCodeReader()
    private val hints = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true,
    )

    /**
     * Returns the text of the code, or null when there is none.
     *
     * [brightness] has one byte for each pixel. [rowStride] is the distance between two rows, which can be more
     * than [width]. The last row can end early, so the rows are copied one by one.
     */
    fun read(brightness: ByteBuffer, rowStride: Int, width: Int, height: Int): String? {
        val source = brightness.duplicate()
        val pixels = ByteArray(width * height)
        for (row in 0 until height) {
            source.position(row * rowStride)
            source.get(pixels, row * width, width)
        }
        val picture = PlanarYUVLuminanceSource(pixels, width, height, 0, 0, width, height, false)
        return try {
            reader.decode(BinaryBitmap(HybridBinarizer(picture)), hints).text
        } catch (_: ReaderException) {
            null
        } catch (_: RuntimeException) {
            // Anyone can print a damaged code, and it must not crash the app.
            null
        }
    }
}
