package com.manishsubah.freesetu.feature.transfer.speed

import com.manishsubah.freesetu.core.domain.TransferProgress
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlin.time.TimeSource
import kotlinx.coroutines.delay

/** Short enough to notice a change soon. */
private val SPEED_WINDOW = 5.seconds

/** Longer, because Wi-Fi often slows down for a few seconds, and the time left should not jump each time. */
private val TIME_LEFT_WINDOW = 20.seconds

private val FIRST_ANSWER_AFTER = 2.seconds
private val REFRESH = 1.seconds

/** [timeLeft] is null while nothing moves. */
data class TransferSpeed(val bytesPerSecond: Long, val timeLeft: Duration?)

/** Measures one transfer, always as an average of the last seconds. */
internal class SpeedMeter(private val clock: TimeSource.WithComparableMarks) {

    private val samples = ArrayDeque<Sample>()
    private var latest: TransferSpeed? = null
    private var latestAt: ComparableTimeMark? = null

    /** Null while it is too early to tell. Changes once per second, because faster numbers cannot be read. */
    fun measure(progress: TransferProgress): TransferSpeed? {
        // A reconnect can roll progress back to the bytes that actually reached disk.
        if (progress.doneBytes < (samples.lastOrNull()?.doneBytes ?: 0L)) {
            samples.clear()
            latest = null
            latestAt = null
        }
        val now = clock.markNow()
        samples += Sample(now, progress.doneBytes)
        // Keeps one sample from before the window, so there is always something to compare with.
        while (samples.size > 2 && now - samples[1].time >= TIME_LEFT_WINDOW) samples.removeFirst()

        val isFresh = latestAt?.let { now - it < REFRESH } ?: false
        if (!isFresh && now - samples.first().time >= FIRST_ANSWER_AFTER) {
            latest = average(progress)
            latestAt = now
        }
        return latest
    }

    /**
     * Shows the speed of this [progress], and goes on measuring until nothing has moved for a while. Without that, a
     * lost connection would show its last speed until it is given up.
     */
    suspend fun follow(progress: TransferProgress, show: (TransferSpeed?) -> Unit) {
        do {
            val speed = measure(progress)
            show(speed)
            delay(REFRESH)
        } while (speed?.bytesPerSecond != 0L)
    }

    private fun average(progress: TransferProgress): TransferSpeed {
        val end = samples.last()
        val recent = samples.lastOrNull { end.time - it.time >= SPEED_WINDOW } ?: samples.first()
        val bytesPerSecond = recent.bytesPerSecondUntil(end).toLong()
        val bytesLeft = progress.totalBytes - progress.doneBytes
        return TransferSpeed(
            bytesPerSecond = bytesPerSecond,
            timeLeft = if (bytesPerSecond == 0L) null else (bytesLeft / samples.first().bytesPerSecondUntil(end)).seconds,
        )
    }

    private class Sample(val time: ComparableTimeMark, val doneBytes: Long) {
        fun bytesPerSecondUntil(end: Sample): Double =
            (end.doneBytes - doneBytes) / (end.time - time).toDouble(DurationUnit.SECONDS)
    }
}
