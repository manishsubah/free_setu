package com.manishsubah.freesetu.feature.transfer.speed

import com.manishsubah.freesetu.core.domain.TransferProgress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

private const val MB = 1_000_000L

class SpeedMeterTest {

    private val clock = TestTimeSource()
    private val meter = SpeedMeter(clock)
    private var done = 0L
    private var total = 100 * MB

    @Test
    fun aRestartFromZeroResetsTheSpeedWindow() {
        measure()
        moveFor(seconds = 3, bytesPerSecond = MB)
        done = 0
        assertNull(measure())
        assertEquals(2 * MB, moveFor(seconds = 2, bytesPerSecond = 2 * MB)?.bytesPerSecond)
    }

    @Test
    fun saysNothingBeforeItHasMeasuredForTwoSeconds() {
        assertNull(measure())
        assertNull(moveFor(seconds = 1, bytesPerSecond = 2 * MB))
        assertEquals(TransferSpeed(2 * MB, timeLeft = 48.seconds), moveFor(seconds = 1, bytesPerSecond = 2 * MB))
    }

    @Test
    fun forgetsHowFastItWasMoreThanFiveSecondsAgo() {
        measure()
        moveFor(seconds = 10, bytesPerSecond = 8 * MB)
        assertEquals(1 * MB, moveFor(seconds = 6, bytesPerSecond = 1 * MB)?.bytesPerSecond)
    }

    @Test
    fun oneSlowMomentChangesItOnlyALittle() {
        measure()
        moveFor(seconds = 10, bytesPerSecond = 5 * MB)
        assertEquals(4 * MB, moveFor(seconds = 1, bytesPerSecond = 0)?.bytesPerSecond)
    }

    /** Seen on real Wi-Fi: 5 slow seconds changed "25 seconds left" to "2 minutes left" and back. */
    @Test
    fun aShortSlowPhaseHardlyChangesTheTimeLeft() {
        total = 1000 * MB
        measure()
        moveFor(seconds = 20, bytesPerSecond = 4 * MB)
        val speed = assertNotNull(moveFor(seconds = 5, bytesPerSecond = MB))
        assertEquals(1 * MB, speed.bytesPerSecond)
        // 915 MB are left. The last 20 seconds moved 65 MB.
        assertEquals(281, speed.timeLeft?.inWholeSeconds)
    }

    /** Numbers that change 10 times per second cannot be read. */
    @Test
    fun changesOnlyOncePerSecond() {
        measure()
        val before = assertNotNull(moveFor(seconds = 3, bytesPerSecond = MB))
        clock += 900.milliseconds
        done += 10 * MB
        assertEquals(before, measure())
        clock += 100.milliseconds
        assertEquals(true, assertNotNull(measure()).bytesPerSecond > before.bytesPerSecond)
    }

    @Test
    fun knowsNoTimeLeftWhenNothingMoves() {
        measure()
        moveFor(seconds = 3, bytesPerSecond = MB)
        assertEquals(TransferSpeed(0, timeLeft = null), moveFor(seconds = 6, bytesPerSecond = 0))
    }

    @Test
    fun aLongSilenceCountsAsSlow() {
        measure()
        clock += 10.seconds
        done += 10 * MB
        assertEquals(1 * MB, measure()?.bytesPerSecond)
    }

    /** The other device decides the total size, so it can be any number. */
    @Test
    fun anEnormousSizeIsHarmless() {
        total = Long.MAX_VALUE
        measure()
        clock += 3.seconds
        done += 3
        assertEquals(1, measure()?.bytesPerSecond)
    }

    private fun moveFor(seconds: Int, bytesPerSecond: Long): TransferSpeed? {
        var speed: TransferSpeed? = null
        repeat(seconds * 10) {
            clock += 100.milliseconds
            done += bytesPerSecond / 10
            speed = measure()
        }
        return speed
    }

    private fun measure() =
        meter.measure(TransferProgress("a.txt", fileNumber = 1, fileCount = 1, doneBytes = done, totalBytes = total))
}
