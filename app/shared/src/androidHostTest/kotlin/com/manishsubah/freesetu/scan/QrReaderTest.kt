package com.manishsubah.freesetu.scan

import com.google.zxing.BarcodeFormat
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PairingInvitation
import com.manishsubah.freesetu.core.domain.PairingToken
import com.manishsubah.freesetu.core.domain.PeerAddress
import java.nio.ByteBuffer
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val WIDTH = 640
private const val HEIGHT = 480

class QrReaderTest {

    private val reader = QrReader()

    /** The longest code that the app can show. */
    private val invitation = PairingInvitation(
        addresses = List(PairingInvitation.MAX_ADDRESSES) { PeerAddress("192.168.100.10$it", 48620) },
        key = KeyFingerprint("ab".repeat(32)),
        token = PairingToken("cd".repeat(PairingToken.BYTES)),
    )

    @Test
    fun readsTheLongestPairingCode() {
        assertEquals(invitation.toQrText(), read(picture(invitation.toQrText())))
    }

    @Test
    fun readsACodeWhenThePhoneIsHeldSideways() {
        assertEquals("turned", read(picture("turned") { x, y -> get(y, width - 1 - x) }))
    }

    /** Some cameras add unused bytes after each row, but not after the last one. */
    @Test
    fun readsRowsWithPadding() {
        val pixels = picture("padded")
        val stride = WIDTH + 32
        val padded = ByteArray(stride * (HEIGHT - 1) + WIDTH)
        for (row in 0 until HEIGHT) pixels.copyInto(padded, row * stride, row * WIDTH, (row + 1) * WIDTH)
        assertEquals("padded", reader.read(ByteBuffer.wrap(padded), stride, WIDTH, HEIGHT))
    }

    @Test
    fun findsNothingInOtherPictures() {
        assertNull(read(ByteArray(WIDTH * HEIGHT)))
        assertNull(read(Random(seed = 1).nextBytes(WIDTH * HEIGHT)))
    }

    /** Attack: a code that is damaged on purpose must not stop the app. */
    @Test
    fun aDamagedCodeNeverCrashes() {
        val original = picture(invitation.toQrText())
        repeat(100) { seed ->
            val random = Random(seed)
            val damaged = original.copyOf()
            repeat(40) {
                val left = random.nextInt(WIDTH - 20)
                val top = random.nextInt(HEIGHT - 20)
                val color = if (random.nextBoolean()) BLACK else WHITE
                for (y in top until top + 20) damaged.fill(color, y * WIDTH + left, y * WIDTH + left + 20)
            }
            read(damaged)
        }
    }

    private fun read(pixels: ByteArray) = reader.read(ByteBuffer.wrap(pixels), WIDTH, WIDTH, HEIGHT)

    /** A white picture with a code in the middle. */
    private fun picture(text: String, pixel: BitMatrix.(Int, Int) -> Boolean = { x, y -> get(x, y) }): ByteArray {
        val code = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 400, 400)
        val pixels = ByteArray(WIDTH * HEIGHT) { WHITE }
        for (y in 0 until code.height) for (x in 0 until code.width) {
            if (code.pixel(x, y)) pixels[(y + 40) * WIDTH + x + 120] = BLACK
        }
        return pixels
    }

    private companion object {
        const val BLACK: Byte = 0
        const val WHITE: Byte = -1
    }
}
