package com.manishsubah.freesetu.core.network.transfer

import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

private val INTERVAL = 100.milliseconds

/** Limits progress updates to about 10 per second, however fast the data arrives. */
internal class ProgressThrottle(private val clock: TimeSource = TimeSource.Monotonic) {
    private var last = clock.markNow()

    fun isDue(): Boolean = (last.elapsedNow() >= INTERVAL).also { if (it) last = clock.markNow() }
}
